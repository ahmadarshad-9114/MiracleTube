package com.example.youtubepro

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

data class ChannelState(
    val profile: Profile? = null,
    val tab: UploadTab? = null,
    val videos: List<Video> = emptyList(),
    val saved: List<Video> = emptyList(),
    val loading: Boolean = true,
    val error: Int? = null,
    val hasMore: Boolean = false
)

class ChannelModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val library = Library(app)
    private val screen = MutableStateFlow(ChannelState())
    val current = screen.asStateFlow()
    private var job: Job? = null
    private var next: Page? = null

    init { load() }

    fun refreshSaved() {
        viewModelScope.launch {
            val saved = library.saved()
            screen.update { it.copy(saved = saved) }
        }
    }

    fun toggle(video: Video) {
        viewModelScope.launch {
            val saved = library.toggle(video)
            screen.update { it.copy(saved = saved) }
        }
    }

    fun select(tab: UploadTab) {
        if (tab == screen.value.tab) return
        next = null
        state["selectedTab"] = tab.handler.contentFilters.first()
        screen.update { it.copy(tab = tab, videos = emptyList(), hasMore = false) }
        load()
    }

    fun more() {
        val page = screen.value
        if (page.hasMore && !page.loading && page.error == null) load()
    }

    fun load() {
        job?.cancel()
        screen.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val profile = screen.value.profile ?: resolveProfile()
                val tab = screen.value.tab ?: profile.tabs.firstOrNull {
                    it.handler.contentFilters.firstOrNull() == state.get<String>("selectedTab")
                } ?: profile.tabs.firstOrNull()
                screen.update { it.copy(profile = profile, tab = tab) }
                if (tab == null) {
                    screen.update { it.copy(loading = false) }
                    return@launch
                }
                val page = YouTube.uploads(profile, tab, next)
                val videos = (screen.value.videos + page.items).distinctBy(Video::id)
                next = page.next.takeIf { videos.size > screen.value.videos.size }
                screen.update { it.copy(videos = videos, loading = false, hasMore = next != null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MiracleTube", "Channel request failed (${e.javaClass.simpleName})")
                val error = e.displayError().takeUnless { it == R.string.youtube_unavailable }
                screen.update { it.copy(loading = false, error = error ?: R.string.channel_error) }
            }
        }
    }

    private suspend fun resolveProfile(): Profile {
        // Library entries saved before 1.1 only have the video ID.
        val url = state.get<String>("channelUrl") ?: YouTube.details(checkNotNull(state["videoId"])).video.channelUrl
        return YouTube.channel(requireNotNull(url))
    }
}
