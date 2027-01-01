package com.example.youtubepro

import androidx.media3.common.ParserException
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import kotlin.math.roundToInt

/** Match the selected AVC track before Media3 starts downloading any video segments. */
@androidx.annotation.OptIn(UnstableApi::class)
class AvcPlaylist(
    private val choice: Quality?,
    private val delegate: HlsPlaylistParserFactory = DefaultHlsPlaylistParserFactory()
) : HlsPlaylistParserFactory by delegate {
    override fun createPlaylistParser() = ParsingLoadable.Parser<HlsPlaylist> { uri, stream ->
        val playlist = delegate.createPlaylistParser().parse(uri, stream)
        if (playlist is HlsMultivariantPlaylist) filter(playlist) else playlist
    }

    private fun filter(playlist: HlsMultivariantPlaylist): HlsMultivariantPlaylist {
        val variants = playlist.variants
        val keep = variants.indices.filter { index ->
            val format = variants[index].format
            val codec = format.codecs?.split(',')?.any { AvcSelection.isAvc(it, -1) } == true
            codec && (choice == null || (
                format.width == choice.width && format.height == choice.height &&
                    (format.frameRate <= 0 || choice.fps == 0 || format.frameRate.roundToInt() == choice.fps)
                ))
        }
        if (keep.isEmpty()) {
            throw ParserException.createForManifestWithUnsupportedFeature("No matching AVC variant", null)
        }
        val audioGroups = keep.map { variants[it].audioGroupId }.toSet()
        val keys = buildList {
            for (index in keep) add(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_VARIANT, index))
            playlist.audios.forEachIndexed { index, audio ->
                if (audio.groupId in audioGroups) add(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_AUDIO, index))
            }
            for (index in playlist.subtitles.indices) {
                add(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_SUBTITLE, index))
            }
        }
        return playlist.copy(keys)
    }
}
