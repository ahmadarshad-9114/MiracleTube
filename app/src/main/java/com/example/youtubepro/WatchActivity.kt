package com.example.youtubepro

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.TooltipCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import coil3.load
import com.example.youtubepro.databinding.ActivityWatchBinding
import com.example.youtubepro.databinding.WatchHeaderBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@androidx.annotation.OptIn(UnstableApi::class)
class WatchActivity : AppCompatActivity() {
    companion object {
        fun intent(context: Context, videoId: String) =
            Intent(context, WatchActivity::class.java).putExtra("videoId", videoId)
    }

    private val model: WatchModel by viewModels()
    private lateinit var ui: ActivityWatchBinding
    private lateinit var header: WatchHeaderBinding
    private lateinit var related: VideoAdapter
    private var player: ExoPlayer? = null
    private var decoder: String? = null
    private var format: Format? = null
    private var full = false
    private var landscape = false
    private val exitFullscreen by lazy { onBackPressedDispatcher.addCallback(this) { leaveFullscreen() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        darkBars()
        ui = ActivityWatchBinding.inflate(layoutInflater)
        setContentView(ui.root)
        setupDetails()
        ui.back.glass(Glass.OVERLAY, inset = 4)
        ui.playerActions.glass(Glass.OVERLAY, touch = false, inset = 4)
        ViewCompat.setOnApplyWindowInsetsListener(ui.root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (full) view.setPadding(0, 0, 0, 0)
            else view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val inset = dp(6)
            ui.top.setPadding(
                inset + if (full) cutout.left else 0,
                inset + if (full) cutout.top else 0,
                inset + if (full) cutout.right else 0, inset
            )
            insets
        }
        ui.back.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        ui.rotate.setOnClickListener { rotatePlayer() }
        ui.share.setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, watchUrl(model.id))
            }
            startActivity(Intent.createChooser(send, getString(R.string.share)))
        }
        ui.retry.glass(Glass.ACTIVE)
        ui.retry.setOnClickListener { model.reload() }
        ui.open.glass()
        ui.open.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, watchUrl(model.id).toUri()))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.open_failed, Toast.LENGTH_SHORT).show()
            }
        }
        ui.player.setFullscreenButtonClickListener { enabled ->
            if (enabled) fullscreen(true) else leaveFullscreen()
        }
        ui.player.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            ui.top.isVisible = visibility == View.VISIBLE || ui.status.isVisible
        })
        landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        fullscreen(savedInstanceState?.getBoolean("fullscreen", landscape) ?: landscape)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.saved.collect(::bookmarks) }
                model.current.collectLatest(::play)
            }
        }
    }

    private fun setupDetails() {
        related = VideoAdapter({ video ->
            startActivity(intent(this, video.id))
            finish()
        }, model::toggle, VideoStyle.RELATED)
        val grid = GridLayoutManager(this, (resources.configuration.screenWidthDp / 320).coerceAtLeast(1))
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (position == 0) grid.spanCount else 1
        }
        ui.details.layoutManager = grid
        header = WatchHeaderBinding.inflate(layoutInflater, ui.details, false)
        ui.details.adapter = ConcatAdapter(HeaderAdapter(header.root), related)
        ui.details.itemAnimator = null
        header.root.isVisible = false
        header.portrait.clipToOutline = true
        header.quality.glass(inset = 2)
        header.stats.glass(inset = 2)
        header.bookmark.glass(inset = 2)
        header.quality.setOnClickListener { showQuality() }
        header.stats.setOnClickListener { showStats() }
        header.bookmark.setOnClickListener {
            model.current.value.media?.details?.video?.let(model::toggle)
        }
    }

    private fun bookmarks(saved: List<Video>) {
        val marked = saved.any { it.id == model.id }
        header.bookmark.setImageResource(if (marked) R.drawable.ic_saved else R.drawable.ic_bookmark)
        header.bookmark.setColorFilter(getColor(if (marked) R.color.accent else R.color.white))
        header.bookmark.contentDescription = getString(if (marked) R.string.unsave else R.string.save)
        related.display(model.current.value.media?.details?.related.orEmpty(), saved)
    }

    private fun rotatePlayer() {
        if (landscape) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            fullscreen(false)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            fullscreen(true)
        }
    }

    private fun leaveFullscreen() {
        if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        fullscreen(false)
    }

    // Resize the existing SurfaceView without releasing the decoder or re-fetching the stream.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val wide = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        val rotated = wide != landscape
        landscape = wide
        (ui.details.layoutManager as GridLayoutManager).spanCount = (newConfig.screenWidthDp / 320).coerceAtLeast(1)
        fullscreen(if (rotated) wide else full)
        if (rotated) ui.player.showController()
    }

    private fun fullscreen(enabled: Boolean) {
        full = enabled
        exitFullscreen.isEnabled = full
        ui.top.isVisible = ui.player.isControllerFullyVisible || ui.status.isVisible
        ui.rotate.rotation = if (landscape) 90f else 0f
        ui.rotate.contentDescription = getString(if (landscape) R.string.to_portrait else R.string.to_landscape)
        TooltipCompat.setTooltipText(ui.rotate, ui.rotate.contentDescription)
        ui.details.isVisible = !full
        ui.player.setFullscreenButtonState(full)
        ui.screen.updateLayoutParams<ConstraintLayout.LayoutParams> {
            dimensionRatio = if (full) null else "H,16:9"
            bottomToBottom = if (full) ConstraintLayout.LayoutParams.PARENT_ID else ConstraintLayout.LayoutParams.UNSET
            matchConstraintMaxHeight = if (full) 0 else dp(resources.configuration.screenHeightDp * 55 / 100)
        }
        val controller = WindowInsetsControllerCompat(window, ui.root)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (enabled) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
        ViewCompat.requestApplyInsets(ui.root)
    }

    private suspend fun play(state: WatchState) {
        releasePlayer()
        header.root.isVisible = state.media != null
        val media = state.media
        if (media != null) {
            val video = media.details.video
            header.title.text = video.title
            header.metadata.text = video.metadata(this, includeChannel = false)
            header.metadata.isVisible = header.metadata.text.isNotEmpty()
            header.channel.text = video.channel
            header.creator.contentDescription = getString(R.string.view_channel, video.channel)
            header.creator.setOnClickListener {
                ChannelActivity.open(this, video.channelUrl, video.id)
            }
            header.initial.text = video.channel.take(1).uppercase()
            header.avatar.load(video.avatar)
            header.related.isVisible = media.details.related.isNotEmpty()
            header.quality.text = state.choice?.let { "AVC1  ·  ${it.quality.label}" } ?: getString(R.string.adaptive)
            header.quality.isEnabled = media.choices.isNotEmpty()
            header.stats.isEnabled = state.error == null
            bookmarks(model.saved.value)
        }
        if (state.error != null || media == null) {
            status(state.error)
            return
        }
        try {
            val source = Playback.source(media, state.choice, state.useHls)
            val exo = Playback.player(this, if (state.choice == null) model.limit else Limit.FULL_HD)
            player = exo
            ui.player.player = exo
            exo.addListener(events)
            exo.addAnalyticsListener(analytics)
            exo.setMediaSource(source)
            if (!media.details.video.live && model.position > 0) exo.seekTo(model.position)
            exo.playWhenReady = model.playWhenReady
            exo.prepare()
            ui.status.isVisible = false
            ui.top.isVisible = ui.player.isControllerFullyVisible
            if (state.choice != null) monitorPlayback(exo)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MiracleTube", "Player initialization failed (${e.javaClass.simpleName})")
            status(R.string.stream_failed)
        }
    }

    private suspend fun monitorPlayback(exo: ExoPlayer) {
        var monitor = FrameMonitor()
        while (exo === player) {
            delay(4_000)
            if (!model.automatic || !exo.isPlaying) {
                monitor = FrameMonitor()
                continue
            }
            val counters = exo.videoDecoderCounters ?: continue
            counters.ensureUpdated()
            if (monitor.sample(counters.renderedOutputBufferCount, counters.droppedBufferCount) &&
                model.stepDown()) {
                Toast.makeText(this, R.string.fallback_notice, Toast.LENGTH_SHORT).show()
                return
            }
        }
    }

    private fun status(error: Int?) {
        if (error != null && full) leaveFullscreen()
        ui.status.isVisible = true
        ui.top.isVisible = true
        ui.message.setText(error ?: R.string.loading_video)
        ui.loading.isVisible = error == null
        ui.recovery.isVisible = error != null
    }

    private val events = object : Player.Listener {
        override fun onRenderedFirstFrame() { model.onFirstFrame() }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ui.player.keepScreenOn = isPlaying
        }
        override fun onTracksChanged(tracks: Tracks) {
            // A manifest with no usable AVC rendition must not silently play only audio.
            if (!tracks.isEmpty && !tracks.isTypeSelected(androidx.media3.common.C.TRACK_TYPE_VIDEO)) {
                player?.pause()
                status(R.string.no_avc)
            }
        }
        override fun onPlayerError(error: PlaybackException) {
            Log.w("MiracleTube", "Playback failed (${error.errorCodeName})")
            val decoderFailure = error.errorCode in 4000..4999
            when {
                !decoderFailure && model.switchSource() -> {
                    Toast.makeText(this@WatchActivity, R.string.switching, Toast.LENGTH_SHORT).show()
                }
                decoderFailure && model.stepDown() -> {
                    Toast.makeText(this@WatchActivity, R.string.fallback_notice, Toast.LENGTH_SHORT).show()
                }
                else -> status(R.string.stream_failed)
            }
        }
    }

    private val analytics = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long
        ) {
            decoder = decoderName
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?
        ) {
            this@WatchActivity.format = format
            header.quality.text = formatLabel()
        }
    }

    private fun formatLabel(): String {
        val video = format ?: return getString(R.string.loading_format)
        val codec = if (video.sampleMimeType == MimeTypes.VIDEO_H264) "AVC1" else video.sampleMimeType.orEmpty()
        val fps = if (video.frameRate > 0) video.frameRate.roundToInt() else model.current.value.choice?.quality?.fps ?: 0
        return "$codec  ·  ${Quality(video.width, video.height, fps).label}"
    }

    private fun showQuality() {
        val state = model.current.value
        val media = state.media ?: return
        val sheet = Options(this, R.string.quality)
        sheet.note(getString(R.string.quality_note))
        sheet.option(getString(R.string.quality_auto, model.limit.label), model.automatic) {
            model.choose(null)
        }
        media.choices.forEach { choice ->
            sheet.option("AVC1   ·   ${choice.quality.label}", !model.automatic && state.choice == choice) {
                if (state.choice == choice && ui.status.isVisible) model.reload() else model.choose(choice)
            }
        }
        sheet.show()
    }

    private fun showStats() {
        val sheet = Options(this, R.string.stats)
        sheet.note("${getString(R.string.format)}\n${formatLabel()}  ${format?.codecs.orEmpty()}")
        decoder?.let { name ->
            val hardware = model.current.value.media?.hardwareDecoders?.contains(name) == true
            val mode = getString(if (hardware) R.string.hardware else R.string.software)
            sheet.note("${getString(R.string.decoder)}\n$mode · $name")
        }
        player?.videoDecoderCounters?.let {
            it.ensureUpdated()
            val dropped = it.droppedBufferCount
            val count = getString(R.string.dropped_count, dropped, dropped + it.renderedOutputBufferCount)
            sheet.note("${getString(R.string.dropped)}\n$count")
        }
        val buffer = getString(R.string.duration_seconds, (player?.totalBufferedDuration ?: 0L) / 1000)
        sheet.note("${getString(R.string.buffer)}\n$buffer")
        sheet.option(getString(R.string.done)) {}
        sheet.show()
    }

    private fun capture() {
        player?.let {
            model.position = it.currentPosition
            model.playWhenReady = it.playWhenReady
        }
    }

    private fun releasePlayer() {
        capture()
        ui.player.player = null
        ui.player.keepScreenOn = false
        player?.removeListener(events)
        player?.removeAnalyticsListener(analytics)
        player?.release()
        player = null
        decoder = null
        format = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        capture()
        outState.putBoolean("fullscreen", full)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        model.refreshSaved()
    }

    override fun onStop() {
        super.onStop()
        releasePlayer()
    }
}
