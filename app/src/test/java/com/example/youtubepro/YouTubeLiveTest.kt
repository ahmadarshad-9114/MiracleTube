package com.example.youtubepro

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

// Opt in with LUMA_NETWORK_TEST=1. Regular unit tests never need YouTube access.
class YouTubeLiveTest {
    @Test fun searchAndResolvePublicVideo() {
        assumeTrue(System.getenv("LUMA_NETWORK_TEST") == "1")
        runBlocking {
            val page = YouTube.search("1080p60 camera test outdoor")
            assertTrue(page.items.isNotEmpty())
            println("Videos: ${page.items.size}, has next: ${page.next != null}")
            val info = YouTube.details(page.items.first().id).info
            val video = info.videoOnlyStreams + info.videoStreams
            println(video.map { "${it.itag}: ${it.width}x${it.height} ${it.fps} ${it.codec} ${it.deliveryMethod}" })
            println("Audio: ${info.audioStreams.size}, HLS: ${info.hlsUrl.isNotBlank()}")
            assertTrue(video.isNotEmpty() || info.hlsUrl.isNotBlank())
            if (info.hlsUrl.isNotBlank()) {
                val request = okhttp3.Request.Builder().url(info.hlsUrl).build()
                YouTube.http.newCall(request).execute().use { response ->
                    println("Manifest response ${response.code}")
                    response.body.string().lineSequence().filter { it.startsWith("#EXT-X-STREAM-INF") }
                        .take(14).forEach { println(it.take(240)) }
                }
            }
        }
    }
}
