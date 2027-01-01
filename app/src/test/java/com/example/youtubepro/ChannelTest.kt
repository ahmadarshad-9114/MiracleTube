package com.example.youtubepro

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class ChannelTest {
    @Test fun routesCreatorsSeparatelyFromWatchLinksAndSearchText() {
        assertEquals("https://www.youtube.com/@AndroidDevelopers", youtubeChannelUrl("@AndroidDevelopers"))
        assertEquals("https://www.youtube.com/@AndroidDevelopers",
            youtubeChannelUrl("https://m.youtube.com/@AndroidDevelopers/videos?si=abc"))
        assertEquals("https://www.youtube.com/channel/UCtest", youtubeChannelUrl("youtube.com/channel/UCtest/shorts"))
        assertNull(youtubeChannelUrl("youtube.com/watch?v=12345678901"))
        assertNull(youtubeChannelUrl("youtube.com.evil.example/@test"))
        assertNull(youtubeChannelUrl("youtube.com/channel/"))
        assertNull(youtubeChannelUrl("Android Developers"))
    }

    @Test fun channelSearchToSecondPageOfUploads() {
        assumeTrue(System.getenv("LUMA_NETWORK_TEST") == "1")
        runBlocking {
            val mixed = YouTube.search("Android Developers", kind = SearchKind.ALL)
            assertTrue(mixed.items.isNotEmpty())
            println("Mixed search: ${mixed.channels.size} channels, ${mixed.items.size} videos")
            val page = YouTube.search("Android Developers", kind = SearchKind.CHANNELS)
            assertTrue(page.channels.isNotEmpty())
            assertTrue(page.items.isEmpty())
            val profile = YouTube.channel(page.channels.first().url)
            println("${profile.creator.name} tabs: ${profile.tabs.map { it.handler.contentFilters }}")
            val videos = profile.tabs.first { it.label == R.string.videos }
            val uploads = YouTube.uploads(profile, videos)
            assertTrue(uploads.items.isNotEmpty())
            assertTrue(uploads.items.all { it.channelUrl == profile.creator.url })
            val next = YouTube.uploads(profile, videos, requireNotNull(uploads.next))
            assertTrue(next.items.any { candidate -> uploads.items.none { it.id == candidate.id } })
            println("Uploads: ${uploads.items.size} + ${next.items.size}")
        }
    }
}
