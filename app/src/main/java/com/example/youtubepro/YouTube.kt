package com.example.youtubepro

import java.net.UnknownHostException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

data class Video(
    val id: String,
    val title: String,
    val channel: String,
    val thumbnail: String?,
    val avatar: String?,
    val duration: Long,
    val live: Boolean,
    val views: Long,
    val date: String?,
    val channelUrl: String? = null
) {
    val url get() = watchUrl(id)
}

fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"

private val idPattern = Regex("[a-zA-Z0-9_-]{11}")

// Only pass a canonical YouTube URL to the extractor, even for pasted share links.
fun youtubeId(input: String): String? {
    val text = input.trim()
    val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
    val path = url.pathSegments
    val id = when (url.host.removePrefix("www.")) {
        "youtu.be" -> path.firstOrNull()
        "youtube.com", "m.youtube.com", "music.youtube.com", "youtube-nocookie.com" ->
            when (path.firstOrNull()) {
                "watch" -> url.queryParameter("v")
                "live", "shorts", "embed" -> path.getOrNull(1)
                else -> null
            }
        else -> null
    }
    return id?.takeIf { idPattern.matches(it) }
}

fun youtubeChannelUrl(input: String): String? {
    val text = input.trim()
    if (text.isEmpty() || text.any(Char::isWhitespace)) return null
    val url = when {
        text.startsWith('@') -> "https://www.youtube.com/$text"
        "://" in text -> text
        else -> "https://$text"
    }.toHttpUrlOrNull() ?: return null
    if (url.host !in setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com")) return null
    val first = url.pathSegments.first()
    val segments = when {
        first.startsWith('@') && first.length > 1 -> listOf(first)
        first in setOf("channel", "user", "c") -> listOf(first,
            url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null)
        else -> return null
    }
    val base = okhttp3.HttpUrl.Builder().scheme("https").host("www.youtube.com")
    segments.forEach { base.addPathSegment(it) }
    return base.build().toString()
}

private fun List<Image>?.bestUrl(width: Int) =
    this?.minByOrNull { if (it.width >= width) it.width - width else 10_000 - it.width }?.url

private fun List<InfoItem>.videos() = filterIsInstance<StreamInfoItem>().mapNotNull {
    Video(
        youtubeId(it.url) ?: return@mapNotNull null, it.name, it.uploaderName.orEmpty(),
        it.thumbnails.bestUrl(640), it.uploaderAvatars.bestUrl(88), it.duration,
        it.streamType == StreamType.LIVE_STREAM, it.viewCount, it.textualUploadDate,
        it.uploaderUrl?.takeIf(String::isNotBlank)
    )
}.distinctBy(Video::id)

enum class SearchKind(val label: Int, val filter: String) {
    ALL(R.string.explore, YoutubeSearchQueryHandlerFactory.ALL),
    VIDEOS(R.string.videos, YoutubeSearchQueryHandlerFactory.VIDEOS),
    CHANNELS(R.string.channels, YoutubeSearchQueryHandlerFactory.CHANNELS)
}

data class Creator(val url: String, val name: String, val avatar: String?, val subscribers: Long, val uploads: Long = -1)
data class UploadTab(val label: Int, val handler: ListLinkHandler)
data class Profile(val creator: Creator, val banner: String?, val description: String, val tabs: List<UploadTab>)
data class VideoPage(val items: List<Video>, val next: Page?, val channels: List<Creator> = emptyList())

private fun List<InfoItem>.searchPage(next: Page?) = VideoPage(
    videos(), next?.takeIf(Page::isValid),
    filterIsInstance<ChannelInfoItem>().map {
        Creator(it.url, it.name, it.thumbnails.bestUrl(160), it.subscriberCount, it.streamCount)
    }.distinctBy(Creator::url)
)

data class Details(val video: Video, val related: List<Video>, val info: StreamInfo)

internal const val WEB_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"

private class ExtractorHttp(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: Request): Response {
        val builder = okhttp3.Request.Builder().url(request.url())
            .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
            .header("User-Agent", WEB_AGENT)
        request.headers().forEach { (key, values) ->
            builder.removeHeader(key)
            values.forEach { builder.addHeader(key, it) }
        }
        return client.newCall(builder.build()).execute().use {
            if (it.code == 429) throw ReCaptchaException("Too many requests", request.url())
            Response(it.code, it.message, it.headers.toMultimap(), it.body.string(), it.request.url.toString())
        }
    }
}

object YouTube {
    val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS).build()
    }

    private val service by lazy {
        val country = Locale.getDefault().country.ifBlank { "US" }
        NewPipe.init(ExtractorHttp(http), Localization("en", country))
        ServiceList.YouTube
    }

    suspend fun search(query: String, page: Page? = null, kind: SearchKind = SearchKind.VIDEOS) =
        runInterruptible(Dispatchers.IO) {
            val handler = service.searchQHFactory.fromQuery(query, listOf(kind.filter), "")
            if (page == null) {
                val result = SearchInfo.getInfo(service, handler)
                result.relatedItems.searchPage(result.nextPage)
            } else {
                val result = SearchInfo.getMoreItems(service, handler, page)
                result.items.searchPage(result.nextPage)
            }
        }

    suspend fun channel(url: String) = runInterruptible(Dispatchers.IO) {
        val info = ChannelInfo.getInfo(service, requireNotNull(youtubeChannelUrl(url)))
        val creator = Creator(info.url, info.name, info.avatars.bestUrl(180), info.subscriberCount)
        val tabs = listOf(
            ChannelTabs.VIDEOS to R.string.videos,
            ChannelTabs.SHORTS to R.string.shorts,
            ChannelTabs.LIVESTREAMS to R.string.streams
        ).mapNotNull { (key, label) ->
            info.tabs.firstOrNull { key in it.contentFilters }?.let { UploadTab(label, it) }
        }
        Profile(creator, info.banners.bestUrl(1100), info.description.orEmpty().trim(), tabs)
    }

    suspend fun uploads(profile: Profile, tab: UploadTab, page: Page? = null) = runInterruptible(Dispatchers.IO) {
        val (items, next) = if (page == null) {
            val first = ChannelTabInfo.getInfo(service, tab.handler)
            first.relatedItems to first.nextPage
        } else {
            val more = ChannelTabInfo.getMoreItems(service, tab.handler, page)
            more.items to more.nextPage
        }
        VideoPage(items.videos().map {
            it.copy(channelUrl = profile.creator.url, channel = profile.creator.name, avatar = profile.creator.avatar)
        }, next?.takeIf(Page::isValid))
    }

    suspend fun details(id: String) = runInterruptible(Dispatchers.IO) {
        require(idPattern.matches(id))
        val info = StreamInfo.getInfo(service, watchUrl(id))
        val video = Video(
            id, info.name, info.uploaderName.orEmpty(), info.thumbnails.bestUrl(640),
            info.uploaderAvatars.bestUrl(88), info.duration, info.streamType == StreamType.LIVE_STREAM,
            info.viewCount, info.textualUploadDate?.let(::displayDate), info.uploaderUrl?.takeIf(String::isNotBlank)
        )
        Details(video, info.relatedItems.videos().filter { it.id != id }, info)
    }
}

private fun displayDate(raw: String) = runCatching {
    LocalDate.parse(raw.take(10)).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}.getOrDefault(raw)

fun Exception.displayError(): Int {
    val causes = generateSequence<Throwable>(this) { it.cause }.take(8)
    return when {
        causes.any { it is UnknownHostException || it is java.net.ConnectException } -> R.string.offline
        causes.any { it is ReCaptchaException } -> R.string.rate_limited
        else -> R.string.youtube_unavailable
    }
}
