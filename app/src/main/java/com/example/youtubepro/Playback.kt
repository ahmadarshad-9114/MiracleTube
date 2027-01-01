package com.example.youtubepro

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.VideoStream

typealias VideoChoice = Variant<VideoStream>

data class Playable(
    val details: Details,
    val choices: List<VideoChoice>,
    val audio: AudioStream?,
    val hls: String?,
    val hardwareDecoders: Set<String>
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object Playback {
    private val avcOnly = MediaCodecSelector { mime, secure, tunneled ->
        if (MimeTypes.isVideo(mime) && mime != MimeTypes.VIDEO_H264) emptyList()
        else MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneled)
            .sortedByDescending { it.hardwareAccelerated }
    }

    fun player(context: Context, limit: Limit): ExoPlayer {
        val renderers = DefaultRenderersFactory(context.applicationContext)
            .setMediaCodecSelector(avcOnly)
            .setEnableDecoderFallback(true)
        return ExoPlayer.Builder(context.applicationContext, renderers).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredVideoMimeType(MimeTypes.VIDEO_H264)
                .setMaxVideoSize(limit.lines * 16 / 9, limit.lines)
                .setMaxVideoFrameRate(limit.fps)
                .build()
        }
    }

    suspend fun resolve(details: Details) = withContext(Dispatchers.Default) {
        val info = details.info
        val decoders = avcOnly.getDecoderInfos(MimeTypes.VIDEO_H264, false, false)
            .filter { it.hardwareAccelerated }
        val audio = info.audioStreams.filter { it.direct() }
            .maxWithOrNull(compareBy<AudioStream> {
                when (it.audioTrackType) {
                    AudioTrackType.ORIGINAL -> 2
                    null -> 1
                    else -> 0
                }
            }.thenBy { it.codec.orEmpty().startsWith("mp4a") }.thenBy { it.bitrate })
        val variants = (info.videoOnlyStreams + info.videoStreams)
            .filter { it.direct() && (!it.isVideoOnly() || audio != null) }
            .filter { AvcSelection.isAvc(it.codec, it.itag) }
            .map { stream ->
                val quality = Quality(stream.width, stream.height, stream.fps.coerceAtLeast(0))
                val hardware = decoders.any {
                    // Some decoders underreport supported frame rates. Monitor actual drops during playback.
                    it.isVideoSizeAndRateSupported(quality.width, quality.height, minOf(30, quality.fps).toDouble())
                }
                Variant(quality, hardware, stream)
            }
        Playable(
            details, AvcSelection.ranked(variants), audio,
            info.hlsUrl?.takeIf { it.startsWith("https://") },
            decoders.map { it.name }.toSet()
        )
    }

    private fun Stream.direct() = isUrl && content.startsWith("https://") &&
        deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP

    suspend fun source(playable: Playable, choice: VideoChoice?, useHls: Boolean): MediaSource =
        withContext(Dispatchers.IO) {
            if (useHls) {
                val url = requireNotNull(playable.hls)
                return@withContext HlsMediaSource.Factory(http(url))
                    .setPlaylistParserFactory(AvcPlaylist(choice?.quality))
                    .createMediaSource(MediaItem.fromUri(url))
            }
            requireNotNull(choice)
            val duration = playable.details.video.duration
            val video = track(choice.source, duration)
            if (choice.source.isVideoOnly()) {
                val audio = track(requireNotNull(playable.audio), duration)
                MergingMediaSource(true, true, video, audio)
            } else video
        }

    private fun http(url: String): OkHttpDataSource.Factory {
        val agent = if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
            YoutubeParsingHelper.getVisionOsUserAgent(NewPipe.getPreferredLocalization())
        } else WEB_AGENT
        return OkHttpDataSource.Factory(YouTube.http).setUserAgent(agent)
    }

    // Use the published segment index for bounded range requests and quick seeks.
    // A muxed MP4 or a stream without index metadata can be read progressively.
    private fun track(stream: Stream, duration: Long): MediaSource {
        val url = stream.content
        val dataSource = http(url)
        val item = MediaItem.fromUri(url)
        val itag = stream.itagItem
        if (itag != null && itag.indexEnd > 0) {
            val manifest = try {
                val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, itag, duration)
                xml.byteInputStream().use { DashManifestParser().parse(url.toUri(), it) }
            } catch (_: Exception) {
                null
            }
            if (manifest != null) return DashMediaSource.Factory(dataSource).createMediaSource(manifest, item)
        }
        return ProgressiveMediaSource.Factory(dataSource).createMediaSource(item)
    }
}
