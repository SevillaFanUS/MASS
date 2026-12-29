package net.chrislail.mass

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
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
    private lateinit var coverView: ImageView
    private lateinit var trackList: RecyclerView
    private lateinit var playerBar: View
    private lateinit var playerTrack: TextView
    private lateinit var playerItem: TextView
    private lateinit var playerThumb: ImageView
    private lateinit var btnPrev: View
    private lateinit var btnPlayPause: TextView
    private lateinit var btnNext: View
    private var eqBars: List<View> = emptyList()
    private var eqAnimators: List<ObjectAnimator> = emptyList()

    private lateinit var shelfAdapter: ShelfAdapter
    private lateinit var trackAdapter: TrackAdapter

    private var client: MaClient? = null
    private val MASS_URL = "http://192.168.1.229:8000"
    private val KINDS = listOf("album", "audiobook", "playlist", "podcast", "radio")
    private val TAB_LABELS = listOf("Albums", "Audiobooks", "Playlists", "Podcasts", "Radio")
    private val library = mutableMapOf<String, List<Item>>()
    private var currentTab = 1 // default to Audiobooks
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
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        tabs.forEachIndexed { i, t ->
            if (i == idx) {
                t.setTextColor(0xFFf2ede5.toInt())
                t.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(0xFF2a241d.toInt())
                }
            } else {
                t.setTextColor(0xFF8f867a.toInt())
                t.background = null
            }
        }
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
        if (item.imageUri != null) {
            Glide.with(this).load(item.imageUri).centerCrop().into(coverView)
        } else {
            coverView.setImageDrawable(null)
        }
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
        (btnPlayPause as TextView).text = if (state.playing) "⏸" else "▶"
        playerBar.visibility = if (state.trackTitle.isNotEmpty()) View.VISIBLE else View.GONE
        shelfAdapter.playingUri = state.itemUri

        // Update now-playing thumb from selected item or search library
        val imgUri = selectedItem?.imageUri
            ?: library.values.flatten().find { it.uri == state.itemUri }?.imageUri
        if (imgUri != null) {
            Glide.with(this).load(imgUri).centerCrop().circleCrop().into(playerThumb)
        }

        // EQ bar animation
        if (state.playing) {
            if (eqAnimators.isEmpty()) {
                eqAnimators = eqBars.mapIndexed { i, bar ->
                    ObjectAnimator.ofFloat(bar, "scaleY", 0.25f, 1f).apply {
                        duration = 900
                        startDelay = (i * 300).toLong()
                        repeatMode = ValueAnimator.REVERSE
                        repeatCount = ValueAnimator.INFINITE
                        interpolator = AccelerateDecelerateInterpolator()
                        start()
                    }
                }
            }
        } else {
            eqAnimators.forEach { it.cancel() }
            eqAnimators = emptyList()
            eqBars.forEach { it.scaleY = 1f }
        }
    }

    // --- UI construction ---

    private fun buildUI() {
        val splashFrame = FrameLayout(this)
        splashFrame.setBackgroundColor(0xFF0d0c0b.toInt())
        val appName = TextView(this).apply {
            text = "APP NAME"
            setTextColor(0xFFf2ede5.toInt())
            textSize = 56f
            alpha = 0.25f
            letterSpacing = 0.25f
        }
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.CENTER
        splashFrame.addView(appName, lp)
        splashStatus = TextView(this).also {
            it.setTextColor(0xFF8f867a.toInt()); it.textSize = 18f
            it.typeface = Typeface.MONOSPACE; it.letterSpacing = 0.1f
            val lp2 = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            lp2.gravity = Gravity.CENTER or Gravity.BOTTOM
            lp2.bottomMargin = 80
            splashFrame.addView(it, lp2)
        }
        errorView = TextView(this).also {
            it.setTextColor(0xFFFF6666.toInt()); it.textSize = 22f; it.visibility = View.GONE
            it.gravity = Gravity.CENTER
            val lp3 = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
            lp3.gravity = Gravity.CENTER
            splashFrame.addView(it, lp3)
        }
        splash = splashFrame

        root = buildMainShell()
        root.visibility = View.GONE

        val outerFrame = FrameLayout(this)
        outerFrame.addView(root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        outerFrame.addView(splash, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(outerFrame)
    }

    private fun buildMainShell(): View {
        val ctx = this
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0d0c0b.toInt())
        }

        // --- Tab row ---
        val tabLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(48), dp(16), dp(48), dp(8))
        }
        tabs = TAB_LABELS.mapIndexed { i, label ->
            TextView(ctx).also { t ->
                t.text = label.uppercase()
                t.textSize = 15f
                t.typeface = Typeface.MONOSPACE
                t.letterSpacing = 0.1f
                t.setPadding(dp(16), dp(8), dp(16), dp(8))
                t.isFocusable = true
                t.isFocusableInTouchMode = true
                if (i == currentTab) {
                    t.setTextColor(0xFFf2ede5.toInt())
                    t.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(18).toFloat()
                        setColor(0xFF2a241d.toInt())
                    }
                } else {
                    t.setTextColor(0xFF8f867a.toInt())
                    t.background = null
                }
                t.setOnClickListener { selectTab(i) }
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.marginEnd = dp(4)
                tabLayout.addView(t, lp)
            }
        }
        tabRow = tabLayout
        container.addView(tabLayout)

        // --- Content area: shelf + board + detail overlay ---
        val contentArea = FrameLayout(ctx)
        container.addView(contentArea, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Shelf RecyclerView
        shelf = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
            shelfAdapter = ShelfAdapter { item -> openItem(item) }
            adapter = shelfAdapter
            setPadding(dp(48), dp(16), dp(48), 0)
            clipToPadding = false
        }
        contentArea.addView(shelf, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Shelf board (wood bar at bottom of content area)
        val board = View(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                orientation = GradientDrawable.Orientation.TOP_BOTTOM
                colors = intArrayOf(0xFF41382f.toInt(), 0xFF241e19.toInt())
            }
            elevation = dp(4).toFloat()
        }
        val boardLp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(14))
        boardLp.gravity = Gravity.BOTTOM
        contentArea.addView(board, boardLp)

        // Detail panel (overlays content area)
        detailPanel = FrameLayout(ctx).apply {
            visibility = View.GONE
            setBackgroundColor(0xF00d0c0b.toInt())
        }
        val detailInner = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }

        coverView = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        detailInner.addView(coverView, LinearLayout.LayoutParams(dp(400), LinearLayout.LayoutParams.MATCH_PARENT))

        val infoPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(40), dp(48), dp(40))
        }
        detailInner.addView(infoPanel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

        detailTitle = TextView(ctx).apply {
            textSize = 42f
            typeface = Typeface.SERIF
            setTextColor(0xFFf2ede5.toInt())
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        infoPanel.addView(detailTitle)

        detailArtist = TextView(ctx).apply {
            textSize = 24f
            setTextColor(0xFFf0a93e.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, 0)
        }
        infoPanel.addView(detailArtist)

        trackList = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            trackAdapter = TrackAdapter { track -> playTrack(track) }
            adapter = trackAdapter
            val lp2 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            lp2.topMargin = dp(24)
            infoPanel.addView(this, lp2)
        }

        val playBtn = TextView(ctx).apply {
            text = "▶  PLAY"
            textSize = 18f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFF0d0c0b.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(50).toFloat()
                setColor(0xFFf0a93e.toInt())
            }
            setPadding(dp(32), dp(16), dp(32), dp(16))
            isFocusable = true
            setOnClickListener {
                selectedItem?.let { item ->
                    scope.launch(Dispatchers.IO) { try { client?.playItem(item) } catch (_: Exception) {} }
                }
            }
            val lpBtn = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lpBtn.topMargin = dp(24)
            infoPanel.addView(this, lpBtn)
        }

        detailPanel.addView(detailInner, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        contentArea.addView(detailPanel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // --- Now-playing pill ---
        playerBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(0xFF14110e.toInt())
                setStroke(dp(1), 0xFF2d2823.toInt())
            }
            elevation = dp(4).toFloat()
            visibility = View.GONE
        }

        // Thumbnail (circular)
        playerThumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF222222.toInt())
            }
        }
        (playerBar as LinearLayout).addView(playerThumb, LinearLayout.LayoutParams(dp(36), dp(36)))

        // EQ bars
        val eqContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(10), 0, dp(10), 0)
        }
        eqBars = (0 until 3).map {
            View(ctx).apply {
                setBackgroundColor(0xFFf0a93e.toInt())
                val lp = LinearLayout.LayoutParams(dp(4), dp(16))
                lp.marginEnd = dp(2)
                eqContainer.addView(this, lp)
            }
        }
        (playerBar as LinearLayout).addView(eqContainer)

        // Track info text
        val textCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        playerTrack = TextView(ctx).apply {
            textSize = 16f
            setTextColor(0xFFf2ede5.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        playerItem = TextView(ctx).apply {
            textSize = 13f
            setTextColor(0xFF8f867a.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        textCol.addView(playerTrack)
        textCol.addView(playerItem)
        val textLp = LinearLayout.LayoutParams(dp(280), LinearLayout.LayoutParams.WRAP_CONTENT)
        textLp.marginEnd = dp(16)
        (playerBar as LinearLayout).addView(textCol, textLp)

        // Controls
        btnPrev = TextView(ctx).apply {
            text = "⏮"; textSize = 24f; setTextColor(0xFF8f867a.toInt())
            setPadding(dp(12), 0, dp(12), 0); isFocusable = true
            setOnClickListener { scope.launch(Dispatchers.IO) { try { client?.previous() } catch (_: Exception) {} } }
            (playerBar as LinearLayout).addView(this)
        }
        btnPlayPause = TextView(ctx).apply {
            text = "▶"; textSize = 32f; setTextColor(0xFFf0a93e.toInt())
            setPadding(dp(12), 0, dp(12), 0); isFocusable = true
            setOnClickListener { scope.launch(Dispatchers.IO) { try { client?.togglePlayPause() } catch (_: Exception) {} } }
            (playerBar as LinearLayout).addView(this)
        }
        btnNext = TextView(ctx).apply {
            text = "⏭"; textSize = 24f; setTextColor(0xFF8f867a.toInt())
            setPadding(dp(12), 0, dp(12), 0); isFocusable = true
            setOnClickListener { scope.launch(Dispatchers.IO) { try { client?.next() } catch (_: Exception) {} } }
            (playerBar as LinearLayout).addView(this)
        }

        val barLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        barLp.setMargins(dp(48), dp(8), dp(48), dp(12))
        container.addView(playerBar, barLp)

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
        eqAnimators.forEach { it.cancel() }
        client?.close()
        scope.cancel()
    }
}
