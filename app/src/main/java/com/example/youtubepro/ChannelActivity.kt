package com.example.youtubepro

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import com.example.youtubepro.databinding.ActivityChannelBinding
import com.example.youtubepro.databinding.ChannelHeaderBinding
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.launch

class ChannelActivity : AppCompatActivity() {
    companion object {
        fun open(context: Context, url: String?, videoId: String? = null) {
            context.startActivity(Intent(context, ChannelActivity::class.java)
                .putExtra("channelUrl", url).putExtra("videoId", videoId))
        }
    }

    private val model: ChannelModel by viewModels()
    private lateinit var ui: ActivityChannelBinding
    private lateinit var header: ChannelHeaderBinding
    private lateinit var items: VideoAdapter
    private var displayed: Profile? = null
    private var expanded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        darkBars()
        ui = ActivityChannelBinding.inflate(layoutInflater)
        setContentView(ui.root)
        expanded = savedInstanceState?.getBoolean("expanded") == true
        ViewCompat.setOnApplyWindowInsetsListener(ui.root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        ui.back.glass(inset = 4)
        ui.share.glass(inset = 4)
        ui.retry.glass(Glass.SHEET)
        ui.back.setOnClickListener { finish() }
        ui.retry.setOnClickListener { model.load() }
        ui.share.setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, displayed?.creator?.url)
            startActivity(Intent.createChooser(send, getString(R.string.share)))
        }

        val grid = GridLayoutManager(this, (resources.configuration.screenWidthDp / 350).coerceAtLeast(1))
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (position == 0) grid.spanCount else 1
        }
        ui.uploads.layoutManager = grid
        header = ChannelHeaderBinding.inflate(layoutInflater, ui.uploads, false)
        items = VideoAdapter({ video ->
            startActivity(WatchActivity.intent(this, video.id))
        }, model::toggle, VideoStyle.UPLOAD)
        ui.uploads.adapter = ConcatAdapter(HeaderAdapter(header.root), items)
        ui.uploads.itemAnimator = null
        ui.uploads.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && grid.findLastVisibleItemPosition() >= grid.itemCount - 5) model.more()
                ui.heading.text = if (grid.findFirstVisibleItemPosition() > 0) displayed?.creator?.name else getString(R.string.channel)
            }
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.current.collect(::render) }
        }
    }

    override fun onStart() {
        super.onStart()
        model.refreshSaved()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("expanded", expanded)
        super.onSaveInstanceState(outState)
    }

    private fun render(state: ChannelState) {
        val profile = state.profile
        if (profile != null && profile !== displayed) {
            displayed = profile
            ui.share.isVisible = true
            bindProfile(profile, state.tab)
        }
        items.display(state.videos, state.saved)
        ui.loading.isVisible = state.loading
        if (state.loading) ui.loading.updateLayoutParams<FrameLayout.LayoutParams> {
            gravity = if (profile == null) Gravity.CENTER else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(20)
        }
        ui.retry.isVisible = state.error != null
        header.message.isVisible = state.videos.isEmpty() && !state.loading
        header.message.setText(state.error ?: R.string.no_uploads)
    }

    private fun bindProfile(profile: Profile, selected: UploadTab?) = with(header) {
        this.profile.isVisible = true
        val creator = profile.creator
        portrait.clipToOutline = true
        avatar.load(creator.avatar)
        initial.text = creator.name.take(1)
        name.text = creator.name
        subscribers.isVisible = creator.subscribers >= 0
        subscribers.text = getString(R.string.subscribers, creator.subscribers.compactCount())
        banner.clipToOutline = true
        banner.isVisible = profile.banner != null
        banner.load(profile.banner)
        bio.isVisible = profile.description.isNotBlank()
        bio.text = profile.description
        bio.setOnClickListener { expanded = !expanded; updateBio() }
        updateBio()
        tabs.isVisible = profile.tabs.size > 1
        section.isVisible = profile.tabs.size == 1
        profile.tabs.singleOrNull()?.let { section.setText(it.label) }
        if (!tabs.isVisible) return@with
        tabs.glass(touch = false)
        profile.tabs.forEach { tabs.addTab(tabs.newTab().setText(it.label), it == selected) }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                model.select(profile.tabs[tab.position])
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    private fun updateBio() = with(header.bio) {
        maxLines = if (expanded) Int.MAX_VALUE else 2
        setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (expanded) R.drawable.ic_up else R.drawable.ic_down, 0)
        contentDescription = "$text. ${getString(if (expanded) R.string.show_less else R.string.show_more)}"
    }
}
