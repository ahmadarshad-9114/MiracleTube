package com.example.youtubepro

import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.youtubepro.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

fun AppCompatActivity.darkBars() {
    enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
    window.setBackgroundDrawableResource(R.drawable.glass_backdrop)
}

class MainActivity : AppCompatActivity() {
    private lateinit var ui: ActivityMainBinding
    private val model: FeedModel by viewModels()
    private val videos by lazy { VideoAdapter({ watch(it.id) }, model::toggle, artworkChanged = ui.dock::refresh) }
    private val creators = CreatorAdapter()
    private var previous: Feed? = null
    private var returnTab = Tab.HOME
    private val back by lazy {
        onBackPressedDispatcher.addCallback(this, false) {
            dismissKeyboard()
            model.select(if (model.current.value.tab == Tab.SEARCH) returnTab else Tab.HOME)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setOnExitAnimationListener { screen ->
            screen.view.animate().alpha(0f).setDuration(240L).withEndAction { screen.remove() }.start()
        }
        darkBars()
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        returnTab = Tab.entries.getOrElse(savedInstanceState?.getInt("returnTab") ?: 0) { Tab.HOME }
        ViewCompat.setOnApplyWindowInsetsListener(ui.root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        setupSearch()
        setupList()
        ui.actions.glass(touch = false, inset = 3)
        ui.searchField.glass(touch = false)
        ui.retry.glass(Glass.SHEET)
        ui.dock.feed = ui.videos
        if (resources.configuration.screenWidthDp >= 480) {
            ui.dock.updateLayoutParams<FrameLayout.LayoutParams> { width = dp(410) }
        }
        ui.preferences.setOnClickListener { preferences() }
        ui.home.setOnClickListener {
            if (model.current.value.tab == Tab.HOME) ui.videos.scrollToPosition(0)
            else model.select(Tab.HOME)
        }
        ui.history.setOnClickListener { model.select(Tab.HISTORY) }
        ui.saved.setOnClickListener { model.select(Tab.SAVED) }
        ui.retry.setOnClickListener { model.load() }
        ui.clearHistory.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.clear_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.clear_history) { _, _ -> model.clearHistory() }.show()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.current.collect(::render) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("returnTab", returnTab.ordinal)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        model.refreshLibrary()
    }

    private fun setupSearch() = with(ui) {
        search.setOnClickListener {
            returnTab = model.current.value.tab
            model.select(Tab.SEARCH)
            query.post { focusSearch() }
        }
        ui.back.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        query.setText(model.current.value.query)
        clear.isVisible = query.text.isNotEmpty()
        query.doAfterTextChanged { clear.isVisible = !it.isNullOrEmpty() }
        query.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_SEARCH ||
                event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN) {
                submitSearch()
                true
            } else false
        }
        submit.setOnClickListener { submitSearch() }
        clear.setOnClickListener {
            query.text.clear()
            model.search("")
            focusSearch()
        }
    }

    private fun focusSearch() {
        ui.query.requestFocus()
        ui.query.selectAll()
        WindowInsetsControllerCompat(window, ui.query).show(WindowInsetsCompat.Type.ime())
    }

    private fun submitSearch() {
        val input = ui.query.text.toString().trim()
        if (input.isBlank()) return focusSearch()
        dismissKeyboard()
        youtubeId(input)?.let { return watch(it) }
        youtubeChannelUrl(input)?.let { return ChannelActivity.open(this, it) }
        model.search(input)
    }

    private fun setupList() {
        val grid = GridLayoutManager(this, (resources.configuration.screenWidthDp / 320).coerceAtLeast(1))
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (position < creators.itemCount) grid.spanCount else 1
        }
        ui.videos.layoutManager = grid
        ui.videos.adapter = ConcatAdapter(creators, videos)
        ui.videos.itemAnimator = null
        ui.videos.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (ui.dock.isVisible) ui.dock.refresh()
                if (dy > 0 && grid.findLastVisibleItemPosition() >= grid.itemCount - 5) model.more()
            }
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && ui.query.hasFocus()) dismissKeyboard()
            }
        })
    }

    private fun dismissKeyboard() {
        WindowInsetsControllerCompat(window, ui.query).hide(WindowInsetsCompat.Type.ime())
        ui.query.clearFocus()
    }

    private fun watch(id: String) { startActivity(WatchActivity.intent(this, id)) }

    private fun preferences() {
        val sheet = Options(this, R.string.playback_preferences, ui.videos)
        sheet.note(getString(R.string.quality_hint))
        val current = preferredLimit()
        Limit.entries.forEach { limit ->
            sheet.option(getString(R.string.target, limit.label), limit == current) { setPreferredLimit(limit) }
        }
        sheet.show()
    }

    private fun updateFilters(feed: Feed) {
        val searching = feed.tab == Tab.SEARCH
        ui.topicScroll.isVisible = feed.tab == Tab.HOME || searching && feed.query.isNotEmpty()
        if (!ui.topicScroll.isVisible) {
            ui.topics.removeAllViews()
            return
        }
        if (previous?.tab != feed.tab || ui.topics.isEmpty()) {
            ui.topics.removeAllViews()
            ui.topicScroll.scrollTo(0, 0)
            val labels = if (searching) SearchKind.entries.map { it.label } else Topic.entries.map { it.label }
            labels.forEachIndexed { index, label ->
                val chip = TextView(this).apply {
                    setTextAppearance(R.style.GlassText_Action)
                    setText(label)
                    textSize = 14f
                    minHeight = dp(34)
                    setPadding(dp(14), dp(7), dp(14), dp(7))
                    setOnClickListener {
                        if (searching) {
                            dismissKeyboard()
                            model.search(model.current.value.query, SearchKind.entries[index])
                        } else model.topic(Topic.entries[index])
                    }
                }
                ui.topics.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            }
        }
        val selected = if (searching) feed.kind.ordinal else feed.topic.ordinal
        for (index in 0 until ui.topics.childCount) {
            val chip = ui.topics.getChildAt(index) as TextView
            chip.isSelected = index == selected
            chip.glass(if (chip.isSelected) Glass.LIGHT else Glass.CLEAR)
            chip.setTextColor(getColor(if (chip.isSelected) R.color.ink else R.color.white))
        }
    }

    private fun render(feed: Feed) {
        val page = feed.visible
        val searching = feed.tab == Tab.SEARCH
        back.isEnabled = feed.tab != Tab.HOME
        ui.brand.isVisible = !searching
        ui.dock.isVisible = !searching
        ui.dockShade.isVisible = !searching
        ui.mark.isVisible = feed.tab == Tab.HOME
        ui.preferences.isVisible = feed.tab == Tab.HOME
        ui.searchBox.isVisible = searching
        ui.clearHistory.isVisible = feed.tab == Tab.HISTORY && feed.history.isNotEmpty()
        ui.heading.setText(when (feed.tab) {
            Tab.HISTORY -> R.string.history
            Tab.SAVED -> R.string.saved
            else -> R.string.app_name
        })
        if (previous?.tab != feed.tab) {
            val space = if (searching) 0 else dp(84)
            ui.videos.updatePadding(bottom = space)
            ui.retry.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = dp(12) + space }
            ui.dock.refresh()
            styleTab(ui.home, if (feed.tab == Tab.HOME) R.drawable.ic_home_active else R.drawable.ic_home, feed.tab == Tab.HOME)
            styleTab(ui.history, R.drawable.ic_history, feed.tab == Tab.HISTORY)
            styleTab(ui.saved, if (feed.tab == Tab.SAVED) R.drawable.ic_saved else R.drawable.ic_bookmark, feed.tab == Tab.SAVED)
        }
        val reset = previous?.let {
            it.tab != feed.tab || it.topic != feed.topic || it.query != feed.query || it.kind != feed.kind
        } == true
        if (previous == null || reset) updateFilters(feed)
        previous = feed
        creators.submitList(page.channels)
        videos.display(page.videos, feed.saved) { if (reset) ui.videos.scrollToPosition(0) }
        ui.loading.isVisible = page.loading
        if (page.loading) {
            val lp = ui.loading.layoutParams as FrameLayout.LayoutParams
            lp.gravity = if (page.empty) Gravity.CENTER else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            lp.bottomMargin = dp(12) + if (page.empty || searching) 0 else dp(84)
            ui.loading.layoutParams = lp
        }
        ui.retry.isVisible = page.error != null
        ui.empty.isVisible = !page.loading && page.empty
        if (ui.empty.isVisible) {
            val (title, message, icon) = when {
                page.error != null -> Triple(R.string.load_error, page.error, R.drawable.ic_search)
                feed.tab == Tab.SAVED -> Triple(R.string.saved_empty, R.string.saved_hint, R.drawable.ic_bookmark)
                feed.tab == Tab.HISTORY -> Triple(R.string.history_empty, R.string.history_hint, R.drawable.ic_history)
                searching && feed.query.isEmpty() -> Triple(R.string.search_intro, R.string.search_help, R.drawable.ic_search)
                else -> Triple(R.string.no_matches, R.string.try_search, R.drawable.ic_search)
            }
            ui.emptyTitle.setText(title)
            ui.emptyTitle.icon(icon, top = true, color = getColor(R.color.secondary), size = 34)
            ui.hint.setText(message)
        }
    }

    private fun styleTab(view: TextView, icon: Int, active: Boolean) {
        view.isSelected = active
        if (active) ui.dock.select(view)
        view.setTextColor(if (active) android.graphics.Color.WHITE else 0xE0F1F3FF.toInt())
        view.icon(icon, top = true, size = 23)
    }
}
