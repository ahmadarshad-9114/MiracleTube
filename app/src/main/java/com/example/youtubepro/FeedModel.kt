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

enum class Tab { HOME, SEARCH, HISTORY, SAVED }

enum class Topic(val label: Int, val search: String) {
    EXPLORE(R.string.explore, "cinematic travel adventures 4K 60fps"),
    GAMING(R.string.gaming, "gaming gameplay 1080p60"),
    TECH(R.string.tech, "latest tech reviews"),
    SPORTS(R.string.sports, "sports highlights"),
    NATURE(R.string.nature, "wildlife nature documentary"),
    SCIENCE(R.string.science, "science explained"),
    FOOD(R.string.food, "street food tour")
}


data class Results(
    val videos: List<Video> = emptyList(),
    val channels: List<Creator> = emptyList(),
    val next: Page? = null,
    val loading: Boolean = false,
    val error: Int? = null,
) {
    val empty get() = videos.isEmpty() && channels.isEmpty()
}

data class Feed(
    val tab: Tab,
    val topic: Topic,
    val query: String,
    val kind: SearchKind,
    val home: Results = Results(),
    val search: Results = Results(),
    val saved: List<Video> = emptyList(),
    val history: List<Video> = emptyList(),
) {
    val visible get() = when (tab) {
        Tab.HOME -> home
        Tab.SEARCH -> search
        Tab.HISTORY -> Results(videos = history)
        Tab.SAVED -> Results(videos = saved)
    }
}

class FeedModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val library = Library(app)
    private val feed = MutableStateFlow(
        Feed(state["tab"] ?: Tab.HOME, state["topic"] ?: Topic.EXPLORE,
            state["query"] ?: "", state["kind"] ?: SearchKind.ALL)
    )
    val current = feed.asStateFlow()
    private val requests = mutableMapOf<Tab, Job>()

    init { select(feed.value.tab) }

    fun refreshLibrary() {
        viewModelScope.launch {
            val saved = library.saved()
            val recent = library.recent()
            feed.update { it.copy(saved = saved, history = recent) }
        }
    }

    fun toggle(video: Video) {
        viewModelScope.launch {
            val saved = library.toggle(video)
            feed.update { it.copy(saved = saved) }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            library.clearRecent()
            feed.update { it.copy(history = emptyList()) }
        }
    }

    fun select(tab: Tab) {
        state["tab"] = tab
        feed.update { it.copy(tab = tab) }
        if (tab !in requests) load()
    }

    fun topic(topic: Topic) {
        state["topic"] = topic
        feed.update { it.copy(topic = topic, home = Results()) }
        load()
    }

    fun search(query: String, kind: SearchKind = SearchKind.ALL) {
        requests.remove(Tab.SEARCH)?.cancel()
        state["query"] = query
        state["kind"] = kind
        feed.update { it.copy(query = query, kind = kind, search = Results()) }
        select(Tab.SEARCH)
    }

    fun more() {
        val page = feed.value.visible
        if (page.next != null && !page.loading && page.error == null) load()
    }

    private fun update(tab: Tab, results: Results) = feed.update {
        if (tab == Tab.HOME) it.copy(home = results) else it.copy(search = results)
    }

    fun load() {
        val snapshot = feed.value
        val tab = snapshot.tab
        val query = when (tab) {
            Tab.HOME -> snapshot.topic.search
            Tab.SEARCH -> snapshot.query.ifBlank { return }
            else -> return
        }
        val old = snapshot.visible
        requests[tab]?.cancel()
        update(tab, old.copy(loading = true, error = null))
        requests[tab] = viewModelScope.launch {
            try {
                val kind = if (tab == Tab.HOME) SearchKind.VIDEOS else snapshot.kind
                val page = YouTube.search(query, old.next, kind)
                val videos = (old.videos + page.items).distinctBy(Video::id)
                val channels = (old.channels + page.channels).distinctBy(Creator::url)
                val next = page.next.takeIf { videos.size > old.videos.size || channels.size > old.channels.size }
                update(tab, Results(videos, channels, next))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MiracleTube", "Search failed (${e.javaClass.simpleName})")
                update(tab, old.copy(loading = false, error = e.displayError()))
            }
        }
    }
}
