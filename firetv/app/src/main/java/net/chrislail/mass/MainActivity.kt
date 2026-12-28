package net.chrislail.mass

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*

class MainActivity : Activity() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private lateinit var root: View
    private lateinit var splash: View
    private lateinit var splashStatus: TextView
    private lateinit var errorView: TextView
    private lateinit var tabRow: View
    private lateinit var tabs: List<TextView>
    private lateinit var shelf: RecyclerView
    private lateinit var detailPanel: FrameLayout
    private lateinit var detailTitle: TextView
    private lateinit var detailArtist: TextView
    private lateinit var trackList: RecyclerView
    private lateinit var playerBar: View
    private lateinit var playerTrack: TextView
    private lateinit var playerItem: TextView
    private lateinit var playerProgress: ProgressBar
    private lateinit var btnPrev: View
    private lateinit var btnPlayPause: TextView
    private lateinit var btnNext: View

    private lateinit var shelfAdapter: ShelfAdapter
    private lateinit var trackAdapter: TrackAdapter

    private var client: MaClient? = null
    private val MASS_URL = "http://192.168.1.229:8000"
    private val KINDS = listOf("album", "audiobook", "playlist", "podcast", "radio")
    private val TAB_LABELS = listOf("Albums", "Audiobooks", "Playlists", "Podcasts", "Radio")
    private val library = mutableMapOf<String, List<Item>>()
    private var currentTab = 0
    private var selectedItem: Item? = null
    private var currentTracks: List<Track> = emptyList()
    private var currentState = PlayerState()
    private var detailVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        buildUI()
        startApp()
    }

    private fun startApp() {
        scope.launch(Dispatchers.IO) {
            try {
                updateSplash("Connecting…")
                val cfg = MassSettings.fetch(MASS_URL)
                val c = MaClient(cfg, scope,
                    onPlayerState = { state -> runOnUiThread { applyPlayerState(state) } },
                    onLibraryChanged = { scope.launch { reloadLibrary() } })
                client = c
                withContext(Dispatchers.IO) { c.connect() }
                c.loadPlayers()
                withContext(Dispatchers.Main) { showShell() }
                reloadLibrary()
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { showError("Could not connect:\n${e.message}") }
            }
        }
    }

    private suspend fun reloadLibrary() {
        val c = client ?: return
        for (kind in KINDS) {
            try {
                val items = withContext(Dispatchers.IO) { c.loadLibrary(kind) }
                library[kind] = items
                withContext(Dispatchers.Main) { if (KINDS[currentTab] == kind) shelfAdapter.items = items }
            } catch (_: Exception) {}
        }
    }

    private fun showShell() {
        splash.visibility = View.GONE
        root.visibility = View.VISIBLE
        shelfAdapter.items = library[KINDS[currentTab]] ?: emptyList()
    }

    private fun showError(msg: String) {
        splashStatus.visibility = View.GONE
        errorView.text = msg
        errorView.visibility = View.VISIBLE
    }

    private fun updateSplash(msg: String) = runOnUiThread { splashStatus.text = msg }

    private fun selectTab(idx: Int) {
        currentTab = idx
        tabs.forEachIndexed { i, t -> t.alpha = if (i == idx) 1f else 0.4f }
        shelfAdapter.items = library[KINDS[idx]] ?: emptyList()
        hideDetail()
    }

    private fun openItem(item: Item) {
        selectedItem = item
        detailTitle.text = item.title
        detailArtist.text = item.artist
        currentTracks = emptyList()
        trackAdapter.tracks = emptyList()
        detailPanel.visibility = View.VISIBLE
        detailVisible = true
        scope.launch {
            try {
                val tracks = withContext(Dispatchers.IO) { client?.loadTracks(item) ?: emptyList() }
                currentTracks = tracks
                trackAdapter.tracks = tracks
            } catch (_: Exception) {}
        }
    }

    private fun hideDetail() {
        detailPanel.visibility = View.GONE
        detailVisible = false
    }

    private fun playTrack(track: Track) {
        val item = selectedItem ?: return
        scope.launch(Dispatchers.IO) {
            try { client?.playItem(item, track.uri) } catch (_: Exception) {}
        }
    }

    private fun applyPlayerState(state: PlayerState) {
        currentState = state
        playerTrack.text = state.trackTitle
        playerItem.text = state.itemTitle
        btnPlayPause.text = if (state.playing) "⏸" else "▶"
        if (state.duration > 0) {
            playerProgress.max = state.duration.toInt()
            playerProgress.progress = state.elapsed.toInt()
        }
        playerBar.visibility = if (state.trackTitle.isNotEmpty()) View.VISIBLE else View.GONE
    }

    // --- UI construction (programmatic, no XML for the main layout) ---

    private fun buildUI() {
        // Splash
        val splashFrame = android.widget.FrameLayout(this)
        splashFrame.setBackgroundColor(0xFF0a0a0a.toInt())
        val appName = TextView(this)
        appName.text = "APP NAME"
        appName.setTextColor(0xFFFFFFFF.toInt())
        appName.textSize = 56f
        appName.alpha = 0.25f
        appName.letterSpacing = 0.25f
        val lp = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
        )
        lp.gravity = android.view.Gravity.CENTER
        splashFrame.addView(appName, lp)
        splashStatus = TextView(this).also {
            it.setTextColor(0xFFAAAAAA.toInt()); it.textSize = 20f
            val lp2 = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
            )
            lp2.gravity = android.view.Gravity.CENTER or android.view.Gravity.BOTTOM
            lp2.bottomMargin = 80
            splashFrame.addView(it, lp2)
        }
        errorView = TextView(this).also {
            it.setTextColor(0xFFFF6666.toInt()); it.textSize = 22f; it.visibility = View.GONE
            it.gravity = android.view.Gravity.CENTER
            val lp3 = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
            )
            lp3.gravity = android.view.Gravity.CENTER
            splashFrame.addView(it, lp3)
        }
        splash = splashFrame

        // Main shell (hidden until loaded)
        root = buildMainShell()
        root.visibility = View.GONE

        val outerFrame = android.widget.FrameLayout(this)
        outerFrame.addView(root, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        outerFrame.addView(splash, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(outerFrame)
    }

    private fun buildMainShell(): View {
        val ctx = this
        val container = android.widget.LinearLayout(ctx).also { it.orientation = android.widget.LinearLayout.VERTICAL }
        container.setBackgroundColor(0xFF0a0a0a.toInt())

        // Tab row
        val tabLayout = android.widget.LinearLayout(ctx).also {
            it.orientation = android.widget.LinearLayout.HORIZONTAL
            it.setPadding(40, 24, 40, 0)
        }
        tabs = TAB_LABELS.mapIndexed { i, label ->
            TextView(ctx).also { t ->
                t.text = label; t.textSize = 20f
                t.setTextColor(0xFFFFFFFF.toInt())
                t.alpha = if (i == 0) 1f else 0.4f
                t.setPadding(0, 0, 60, 16)
                t.isFocusable = true; t.isFocusableInTouchMode = true
                t.setOnClickListener { selectTab(i) }
                tabLayout.addView(t)
            }
        }
        tabRow = tabLayout
        container.addView(tabLayout)

        // Shelf
        shelf = RecyclerView(ctx).also { rv ->
            rv.layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
            shelfAdapter = ShelfAdapter { item -> openItem(item) }
            rv.adapter = shelfAdapter
            val lp = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            container.addView(rv, lp)
        }

        // Detail panel (overlays shelf bottom half)
        detailPanel = android.widget.FrameLayout(ctx).also { fp ->
            fp.visibility = View.GONE
            fp.setBackgroundColor(0xEE111111.toInt())
            val inner = android.widget.LinearLayout(ctx).also { ll ->
                ll.orientation = android.widget.LinearLayout.VERTICAL; ll.setPadding(60, 40, 60, 40)
            }
            detailTitle = TextView(ctx).also { it.textSize = 28f; it.setTextColor(0xFFFFFFFF.toInt()); inner.addView(it) }
            detailArtist = TextView(ctx).also { it.textSize = 20f; it.setTextColor(0xFFAAAAAA.toInt()); inner.addView(it) }
            trackList = RecyclerView(ctx).also { rv ->
                rv.layoutManager = LinearLayoutManager(ctx)
                trackAdapter = TrackAdapter { track -> playTrack(track) }
                rv.adapter = trackAdapter
                inner.addView(rv, android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            }
            fp.addView(inner, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
            container.addView(fp, android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 500))
        }

        // Player bar
        playerBar = android.widget.LinearLayout(ctx).also { bar ->
            bar.orientation = android.widget.LinearLayout.HORIZONTAL
            bar.setBackgroundColor(0xFF181818.toInt())
            bar.setPadding(40, 20, 40, 20)
            bar.visibility = View.GONE

            val info = android.widget.LinearLayout(ctx).also { ll ->
                ll.orientation = android.widget.LinearLayout.VERTICAL
                ll.layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            playerTrack = TextView(ctx).also { it.textSize = 18f; it.setTextColor(0xFFFFFFFF.toInt()); info.addView(it) }
            playerItem = TextView(ctx).also { it.textSize = 14f; it.setTextColor(0xFFAAAAAA.toInt()); info.addView(it) }
            playerProgress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).also {
                it.layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 8)
                info.addView(it)
            }
            bar.addView(info)

            btnPrev = TextView(ctx).also { it.text = "⏮"; it.textSize = 28f; it.setTextColor(0xFFFFFFFF.toInt())
                it.setPadding(32, 0, 32, 0); it.isFocusable = true
                it.setOnClickListener { scope.launch(Dispatchers.IO) { try { client?.previous() } catch (_: Exception) {} } }
                bar.addView(it) }
            btnPlayPause = TextView(ctx).also { it.text = "▶"; it.textSize = 36f; it.setTextColor(0xFFFFBB00.toInt())
                it.setPadding(32, 0, 32, 0); it.isFocusable = true
                it.setOnClickListener { scope.launch(Dispatchers.IO) { try { client?.togglePlayPause() } catch (_: Exception) {} } }
                bar.addView(it) }
            btnNext = TextView(ctx).also { it.text = "⏭"; it.textSize = 28f; it.setTextColor(0xFFFFFFFF.toInt())
                it.setPadding(32, 0, 32, 0); it.isFocusable = true
                it.setOnClickListener { scope.launch(Dispatchers.IO) { try { client?.next() } catch (_: Exception) {} } }
                bar.addView(it) }

            container.addView(bar)
        }

        return container
    }

    // --- key handling ---

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    scope.launch(Dispatchers.IO) { try { client?.togglePlayPause() } catch (_: Exception) {} }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    scope.launch(Dispatchers.IO) { try { client?.next() } catch (_: Exception) {} }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    scope.launch(Dispatchers.IO) { try { client?.previous() } catch (_: Exception) {} }
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (detailVisible) { hideDetail(); return true }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    override fun onDestroy() {
        super.onDestroy()
        client?.close()
        scope.cancel()
    }
}
