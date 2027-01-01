package com.example.youtubepro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AvcSelectionTest {
    private val full = Variant(Quality(1920, 1080, 60), true, "1080p60")
    private val thirty = Variant(Quality(1920, 1080, 30), true, "1080p")
    private val hd = Variant(Quality(1280, 720, 60), true, "720p60")
    private val sd = Variant(Quality(640, 360, 30), true, "360p")

    @Test fun prefersFullHd60EvenWhenStreamsAreUnordered() {
        val ranked = AvcSelection.ranked(listOf(sd, hd, thirty, full, hd))
        assertEquals(listOf(full, thirty, hd, sd), ranked)
        assertEquals(full, AvcSelection.preferred(ranked, Limit.FULL_HD))
    }

    @Test fun usesCodecMetadataOverContainerAndItag() {
        assertTrue(AvcSelection.isAvc("AVC1.64002A, mp4a.40.2", -1))
        assertTrue(AvcSelection.isAvc(null, 299))
        assertFalse(AvcSelection.isAvc("vp9", 299))
        assertFalse(AvcSelection.isAvc("av01.0.08M.08", 137))
        assertFalse(AvcSelection.isAvc("video/mp4", 18))
        assertFalse(AvcSelection.isAvc(null, 999))
    }

    @Test fun prefersHardwareAndHonorsLowerQualityChoices() {
        val ranked = listOf(full.copy(hardware = false), thirty, hd, sd)
        assertEquals(thirty, AvcSelection.preferred(ranked, Limit.FULL_HD))
        assertEquals(hd, AvcSelection.preferred(ranked, Limit.HD))
        assertEquals(sd, AvcSelection.preferred(ranked, Limit.SD))
        assertEquals(thirty, AvcSelection.preferred(listOf(full, thirty), Limit.FULL_HD_30))
    }

    @Test fun keepsPortraitAndRejectsOutOfRangeTracks() {
        val portrait = full.copy(quality = Quality(1080, 1920, 60))
        val tracks = listOf(portrait, full.copy(quality = Quality(3840, 2160, 60)),
            full.copy(quality = Quality(1920, 1080, 120)), full.copy(quality = Quality(0, 0, 0)))
        assertEquals(listOf(portrait), AvcSelection.ranked(tracks))
        assertNull(AvcSelection.preferred(emptyList<Variant<String>>(), Limit.FULL_HD))
    }

    @Test fun handlesSoftwareOnlyAndLowerResolutionVideos() {
        val software = hd.copy(hardware = false)
        assertEquals(software, AvcSelection.preferred(listOf(software), Limit.FULL_HD))
        assertEquals(sd, AvcSelection.preferred(listOf(sd), Limit.FULL_HD))
    }

    @Test fun requiresSustainedFrameLossBeforeSwitching() {
        val monitor = FrameMonitor()
        assertFalse(monitor.sample(194, 46))
        assertFalse(monitor.sample(434, 46))
        assertFalse(monitor.sample(625, 95))
        assertTrue(monitor.sample(815, 145))
    }

    @Test fun ignoresShortSamplesAndCounterReset() {
        val monitor = FrameMonitor()
        assertFalse(monitor.sample(0, 15))
        assertFalse(monitor.sample(30, 35))
        assertFalse(monitor.sample(202, 38))
        assertFalse(monitor.sample(50, 15))
    }

    @Test fun onlyAcceptsCanonicalVideoIdsOnYouTubeHosts() {
        val id = "AYZ-b_C1234"
        assertEquals(id, youtubeId("https://www.youtube.com/watch?v=$id&t=20"))
        assertEquals(id, youtubeId("youtu.be/$id?si=abc"))
        assertEquals(id, youtubeId("https://m.youtube.com/shorts/$id"))
        assertEquals(id, youtubeId("https://youtube.com/live/$id"))
        assertNull(youtubeId("https://youtube.com.example.org/watch?v=$id"))
        assertNull(youtubeId("https://youtu.be/short"))
        assertNull(youtubeId("android video"))
    }
}
