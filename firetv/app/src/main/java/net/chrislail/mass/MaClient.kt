package net.chrislail.mass

import kotlinx.coroutines.*
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

class MaClient(
    private val cfg: MassConfig,
    private val scope: CoroutineScope,
    val onPlayerState: (PlayerState) -> Unit,
    val onLibraryChanged: () -> Unit
) {
    private val http = okhttp3.OkHttpClient()
    private var ws: WebSocket? = null
    private val seq = AtomicLong(0)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject?>>()
    private val partialAcc = ConcurrentHashMap<String, MutableList<Any>>()

    var queueId: String? = cfg.playerId
    private var playerState = PlayerState()
    private var schemaVersion = 0
    private var reconnecting = false

    // --- connect / auth ---

    suspend fun connect() {
        openWebSocket()
    }

    private suspend fun openWebSocket() = suspendCoroutine<Unit> { cont ->
        val wsUrl = cfg.maServer.replace(Regex("^http"), "ws") + "/ws"
        var settled = false
        var firstMessage = true
        ws = http.newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch {
                    val m = try { JSONObject(text) } catch (e: Exception) { return@launch }
                    if (firstMessage) {
                        firstMessage = false
                        schemaVersion = m.optInt("schema_version", 0)
                        try {
                            if (schemaVersion >= 28 && cfg.maToken.isNotEmpty()) {
                                cmd("auth", JSONObject().put("token", cfg.maToken))
                            }
                            if (!settled) { settled = true; cont.resume(Unit) }
                        } catch (e: Exception) {
                            if (!settled) { settled = true; cont.resumeWithException(e) }
                        }
                        return@launch
                    }
                    dispatch(m)
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                for ((_, d) in pending) d.completeExceptionally(t)
                pending.clear()
                if (!settled) { settled = true; cont.resumeWithException(t) }
                else if (!reconnecting) scheduleReconnect()
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                for ((_, d) in pending) d.completeExceptionally(Exception("WebSocket closed"))
                pending.clear()
                if (!settled) { settled = true; cont.resumeWithException(Exception("WebSocket closed")) }
                else if (!reconnecting) scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        reconnecting = true
        scope.launch {
            var delay = 2000L
            while (true) {
                delay(delay)
                delay = minOf((delay * 1.6).toLong(), 15000L)
                try {
                    openWebSocket()
                    reconnecting = false
                    // restore player state
                    val q = cmdResult("player_queues/get", JSONObject().put("queue_id", queueId))
                    if (q != null) applyQueue(q)
                    return@launch
                } catch (e: Exception) { /* keep trying */ }
            }
        }
    }

    // --- command layer ---

    suspend fun cmd(command: String, args: JSONObject = JSONObject()): JSONObject? {
        return cmdResult(command, args)
    }

    private suspend fun cmdResult(command: String, args: JSONObject): JSONObject? {
        val id = "kt${seq.incrementAndGet()}"
        val deferred = CompletableDeferred<JSONObject?>()
        pending[id] = deferred
        val msg = JSONObject()
            .put("message_id", id)
            .put("command", command)
            .put("args", args)
        ws?.send(msg.toString()) ?: run {
            pending.remove(id)
            throw Exception("Not connected")
        }
        return withTimeout(30_000) { deferred.await() }
    }

    private fun dispatch(m: JSONObject) {
        if (m.has("event")) { onEvent(m); return }
        val id = m.optString("message_id"); if (id.isEmpty()) return
        val deferred = pending[id] ?: return
        if (m.has("error_code")) {
            pending.remove(id)
            deferred.completeExceptionally(Exception(m.optString("details", "Server error ${m.optString("error_code")}")))
            return
        }
        if (m.has("result")) {
            if (m.optBoolean("partial")) {
                partialAcc.getOrPut(id) { mutableListOf() }.apply {
                    val r = m.opt("result")
                    if (r is JSONArray) for (i in 0 until r.length()) add(r.get(i))
                }
                return
            }
            pending.remove(id)
            val acc = partialAcc.remove(id)
            if (acc != null) {
                val r = m.opt("result")
                if (r is JSONArray) for (i in 0 until r.length()) acc.add(r.get(i))
                val merged = JSONObject().put("_list", JSONArray(acc))
                deferred.complete(merged)
            } else {
                val result = m.opt("result")
                deferred.complete(when {
                    m.isNull("result") -> null
                    result is JSONArray -> JSONObject().put("_list", result)
                    result is JSONObject -> result
                    else -> null
                })
            }
        }
    }

    // --- library ---

    suspend fun loadLibrary(kind: String): List<Item> {
        val api = when (kind) {
            "album" -> "albums"; "playlist" -> "playlists"; "podcast" -> "podcasts"
            "audiobook" -> "audiobooks"; "radio" -> "radios"
            else -> return emptyList()
        }
        val out = mutableListOf<Item>()
        var off = 0
        while (true) {
            val args = JSONObject().put("limit", 500).put("offset", off)
            val res = cmdResult("music/$api/library_items", args)
            val list = res?.optJSONArray("_list") ?: res?.let { JSONArray().apply { put(it) } } ?: break
            for (i in 0 until list.length()) {
                val raw = list.optJSONObject(i) ?: continue
                toItem(kind, raw)?.let { out.add(it) }
            }
            if (list.length() < 500) break
            off += 500
        }
        return out
    }

    private fun toItem(kind: String, raw: JSONObject): Item? {
        val mediaType = raw.optString("media_type")
        if (mediaType == "collection") return null
        val meta = raw.optJSONObject("metadata")
        val imgs = meta?.optJSONArray("images")
        val imgObj = (if (imgs != null) {
            var thumb: JSONObject? = null
            for (i in 0 until imgs.length()) {
                val img = imgs.optJSONObject(i) ?: continue
                if (img.optString("type") == "thumb") { thumb = img; break }
                if (thumb == null) thumb = img
            }
            thumb
        } else raw.optJSONObject("image"))
        val imageUri = imgObj?.let { buildImageUrl(it, 256) }
        val itemId = raw.optString("item_id")
        val provider = raw.optString("provider")
        val uri = raw.optString("uri").ifEmpty { "$provider://$kind/$itemId" }
        val title = raw.optString("name").ifEmpty { "Untitled" }
        val artist = when (kind) {
            "album" -> raw.optJSONArray("artists")?.optJSONObject(0)?.optString("name") ?: "Various Artists"
            "audiobook" -> {
                val authors = raw.optJSONArray("authors")
                if (authors != null) (0 until authors.length()).mapNotNull { authors.optJSONObject(it)?.optString("name") }.joinToString(", ")
                else "Unknown author"
            }
            "playlist" -> raw.optString("owner")
            "podcast" -> raw.optString("publisher")
            else -> ""
        }
        val duration = raw.optLong("duration")
        val resumeMs = raw.optDouble("resume_position_ms", 0.0)
        val fullyPlayed = raw.optBoolean("fully_played")
        val resume = if (fullyPlayed) 0.0 else resumeMs / 1000.0
        return Item(uri = uri, itemId = itemId, provider = provider, kind = kind,
            title = title, artist = artist, imageUri = imageUri,
            duration = duration, resume = resume)
    }

    fun buildImageUrl(imgObj: JSONObject, size: Int): String {
        val base = cfg.maServer
        val proxyId = imgObj.optString("proxy_id")
        if (proxyId.isNotEmpty()) return "$base/imageproxy/$proxyId?size=$size"
        val path = imgObj.optString("path")
        val prov = imgObj.optString("provider")
        val enc = java.net.URLEncoder.encode(java.net.URLEncoder.encode(path, "UTF-8"), "UTF-8")
        return "$base/imageproxy?path=$enc&provider=${java.net.URLEncoder.encode(prov, "UTF-8")}&size=$size"
    }

    suspend fun loadTracks(item: Item): List<Track> {
        val id = JSONObject().put("item_id", item.itemId).put("provider_instance_id_or_domain", item.provider)
        return when (item.kind) {
            "album" -> {
                val res = cmdResult("music/albums/album_tracks", id.put("in_library_only", false))
                val list = res?.optJSONArray("_list") ?: JSONArray()
                (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                    .sortedWith(compareBy({ it.optInt("disc_number") }, { it.optInt("track_number") }))
                    .map { t -> Track(title = t.optString("name", "Track"), dur = t.optInt("duration"),
                        uri = t.optString("uri"), n = t.optInt("track_number").takeIf { it > 0 }) }
            }
            "playlist" -> {
                val all = mutableListOf<JSONObject>()
                var off = 0
                while (true) {
                    val res = cmdResult("music/playlists/playlist_tracks", id.put("limit", 500).put("offset", off))
                    val list = res?.optJSONArray("_list") ?: JSONArray()
                    for (i in 0 until list.length()) list.optJSONObject(i)?.let { all.add(it) }
                    if (list.length() < 500) break; off += 500
                }
                all.map { t ->
                    val artists = t.optJSONArray("artists")
                    val artist = artists?.optJSONObject(0)?.optString("name") ?: ""
                    Track(title = t.optString("name", "Track"), artist = artist,
                        dur = t.optInt("duration"), uri = t.optString("uri"))
                }
            }
            "audiobook" -> {
                val full = cmdResult("music/audiobooks/get", id)
                val dur = (full?.optLong("duration") ?: item.duration).toDouble()
                val chapters = full?.optJSONObject("metadata")?.optJSONArray("chapters")
                if (chapters != null && chapters.length() > 0) {
                    val sorted = (0 until chapters.length()).mapNotNull { chapters.optJSONObject(it) }
                        .sortedBy { it.optInt("position") }
                    sorted.mapIndexed { i, c ->
                        val start = c.optDouble("start", 0.0)
                        val end = c.optDouble("end", if (i + 1 < sorted.size) sorted[i + 1].optDouble("start", dur) else dur)
                        Track(title = c.optString("name", "Chapter ${c.optInt("position")}"),
                            dur = maxOf(0, (end - start).toInt()), uri = item.uri,
                            n = c.optInt("position"), start = start)
                    }
                } else listOf(Track(title = "Full book", dur = dur.toInt(), uri = item.uri, n = 1))
            }
            "podcast" -> {
                val res = cmdResult("music/podcasts/podcast_episodes", id.put("limit", 200))
                val list = res?.optJSONArray("_list") ?: JSONArray()
                (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                    .sortedByDescending { it.optInt("position") }
                    .map { e -> Track(title = e.optString("name", "Episode"), dur = e.optInt("duration"),
                        uri = e.optString("uri"), n = e.optInt("episode_number").takeIf { it > 0 },
                        played = e.optBoolean("fully_played"),
                        resume = e.optDouble("resume_position_ms", 0.0) / 1000.0) }
            }
            else -> emptyList()
        }
    }

    // --- playback ---

    suspend fun loadPlayers(): List<Pair<String, String>> {
        val res = cmdResult("player_queues/all", JSONObject())
        val list = res?.optJSONArray("_list") ?: JSONArray()
        val out = mutableListOf<Pair<String, String>>()
        for (i in 0 until list.length()) {
            val q = list.optJSONObject(i) ?: continue
            out.add(q.optString("queue_id") to (q.optString("display_name").ifEmpty { q.optString("queue_id") }))
        }
        if (queueId == null && out.isNotEmpty()) queueId = out[0].first
        return out
    }

    suspend fun playItem(item: Item, trackUri: String? = null) {
        val qid = queueId ?: return
        val media = trackUri ?: item.uri
        cmdResult("player_queues/play_media", JSONObject()
            .put("queue_id", qid).put("media", media).put("option", "replace"))
    }

    suspend fun togglePlayPause() {
        val qid = queueId ?: return
        cmdResult("player_queues/play_pause", JSONObject().put("queue_id", qid))
    }

    suspend fun next() {
        val qid = queueId ?: return
        cmdResult("player_queues/next", JSONObject().put("queue_id", qid))
    }

    suspend fun previous() {
        val qid = queueId ?: return
        cmdResult("player_queues/previous", JSONObject().put("queue_id", qid))
    }

    suspend fun seek(seconds: Double) {
        val qid = queueId ?: return
        cmdResult("player_queues/seek", JSONObject().put("queue_id", qid).put("position", seconds.toInt()))
    }

    // --- events ---

    private fun onEvent(m: JSONObject) {
        val event = m.optString("event")
        val data = m.optJSONObject("data") ?: JSONObject()
        val objectId = m.optString("object_id")
        when (event) {
            "music_sync_completed", "media_item_added", "media_item_deleted" -> onLibraryChanged()
            "queue_updated", "queue_added" -> {
                if (objectId == queueId) applyQueue(data)
            }
            "queue_time_updated" -> {
                if (objectId == queueId) {
                    playerState = playerState.copy(elapsed = data.optDouble("elapsed_time", playerState.elapsed))
                    onPlayerState(playerState)
                }
            }
            "player_updated", "player_added" -> {
                if (objectId == queueId) {
                    val avail = if (data.has("available")) data.optBoolean("available") else playerState.available
                    playerState = playerState.copy(available = avail)
                    onPlayerState(playerState)
                }
            }
        }
    }

    private fun applyQueue(q: JSONObject) {
        val state = q.optString("state")
        val playing = state == "playing"
        val available = if (q.has("available")) q.optBoolean("available") else playerState.available
        val elapsed = q.optDouble("elapsed_time", playerState.elapsed)
        val cur = q.optJSONObject("current_item")
        val mi = cur?.optJSONObject("media_item") ?: JSONObject()
        val trackTitle = mi.optString("name").ifEmpty { cur?.optString("name") ?: "" }
        val album = mi.optJSONObject("album")
        val itemTitle = album?.optString("name") ?: ""
        val itemUri = album?.optString("uri")?.ifEmpty { null } ?: mi.optString("uri")
        playerState = PlayerState(playing = playing, elapsed = elapsed,
            duration = cur?.optDouble("duration", 0.0) ?: 0.0,
            trackTitle = trackTitle, itemTitle = itemTitle, itemUri = itemUri,
            shuffled = q.optBoolean("shuffle_enabled"), available = available)
        onPlayerState(playerState)
    }

    fun close() { ws?.close(1000, null) }
}
