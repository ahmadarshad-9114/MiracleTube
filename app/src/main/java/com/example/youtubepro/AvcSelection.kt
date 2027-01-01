package com.example.youtubepro

import kotlin.math.min

enum class Limit(val lines: Int, val fps: Int) {
    FULL_HD(1080, 60), FULL_HD_30(1080, 30), HD(720, 60), SD(480, 30);

    val label get() = "${lines}p · $fps fps"
}

data class Quality(val width: Int, val height: Int, val fps: Int) {
    // Use the short edge for portrait uploads.
    val lines = min(width, height)
    val label get() = if (fps > 0) "${lines}p · $fps fps" else "${lines}p"
}

data class Variant<T>(val quality: Quality, val hardware: Boolean, val source: T)

object AvcSelection {
    // MP4 is a container and can also hold AV1. Only trust a declared AVC codec,
    // or an unambiguous YouTube AVC itag if the codec field is missing.
    fun isAvc(codec: String?, itag: Int): Boolean {
        val video = codec.orEmpty().substringBefore(',').trim().lowercase()
        return when (video.substringBefore('.')) {
            "avc1", "avc3", "h264", "video/avc" -> true
            "" -> itag in setOf(18, 22, 133, 134, 135, 136, 137, 160, 212, 264, 298, 299)
            else -> false
        }
    }

    fun <T> ranked(variants: List<Variant<T>>): List<Variant<T>> = variants
        .filter {
            val q = it.quality
            q.lines in 1..1080 && maxOf(q.width, q.height) <= 1920 && q.fps in 0..60
        }
        .sortedWith(compareByDescending<Variant<T>> { it.quality.lines }.thenByDescending { it.quality.fps })
        .distinctBy { it.quality.lines to it.quality.fps }

    fun <T> preferred(ranked: List<Variant<T>>, limit: Limit): Variant<T>? {
        val within = ranked.filter { it.quality.lines <= limit.lines && it.quality.fps <= limit.fps }
        return within.firstOrNull { it.hardware } ?: within.firstOrNull() ?: ranked.lastOrNull()
    }
}
