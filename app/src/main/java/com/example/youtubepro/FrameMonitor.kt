package com.example.youtubepro

/** Require two consecutive bad samples. A seek, pause or one slow burst should not lower quality. */
class FrameMonitor {
    private var total = 0
    private var drops = 0
    private var badSamples = 0

    fun sample(rendered: Int, dropped: Int): Boolean {
        val frames = rendered + dropped - total
        val lost = dropped - drops
        total = rendered + dropped
        drops = dropped
        badSamples = if (frames >= 60 && lost * 100 > frames * 8) badSamples + 1 else 0
        return badSamples >= 2
    }
}
