package net.chrislail.mass

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object MassSettings {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun fetch(massUrl: String): MassConfig {
        val req = Request.Builder().url("$massUrl/api/settings").build()
        val body = http.newCall(req).execute().use { it.body!!.string() }
        val j = JSONObject(body)
        val ma = j.optJSONObject("ma") ?: JSONObject()
        val server = ma.optString("server").trimEnd('/')
        val token = ma.optString("token")
        val players = j.optJSONObject("players")
        val playerId = j.optString("player").takeIf { it.isNotEmpty() }
            ?: players?.optString("thisDevice").takeIf { !it.isNullOrEmpty() }
        return MassConfig(maServer = server, maToken = token, playerId = playerId)
    }
}
