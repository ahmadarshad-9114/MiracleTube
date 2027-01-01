package com.example.youtubepro

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val PREFS = "playback"
fun Context.preferredLimit() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    .getString("limit", null)?.let { name -> Limit.entries.find { it.name == name } } ?: Limit.FULL_HD

fun Context.setPreferredLimit(limit: Limit) {
    getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("limit", limit.name) }
}

data class WatchState(
    val media: Playable? = null,
    val choice: VideoChoice? = null,
    val error: Int? = null,
    val useHls: Boolean = media?.hls != null
)

class WatchModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    val id: String = checkNotNull(state["videoId"])
    val limit = app.preferredLimit()
    private val library = Library(app)
    private val watch = MutableStateFlow(WatchState())
    val current = watch.asStateFlow()
    private val bookmarked = MutableStateFlow(emptyList<Video>())
    val saved = bookmarked.asStateFlow()
    private var request: Job? = null
    private var recorded = false
    val automatic get() = !state.contains("itag")

    var position: Long
        get() = state["position"] ?: 0L
        set(value) { state["position"] = value }
    var playWhenReady: Boolean
        get() = state["playing"] ?: true
        set(value) { state["playing"] = value }

    init {
        reload()
    }

    fun refreshSaved() {
        viewModelScope.launch { bookmarked.value = library.saved() }
    }

    fun reload() {
        request?.cancel()
        watch.value = WatchState()
        request = viewModelScope.launch {
            try {
                val media = Playback.resolve(YouTube.details(id))
                val manual = media.choices.find { it.source.itag == state.get<Int>("itag") }
                val choice = manual ?: AvcSelection.preferred(media.choices, limit)
                val error = if (choice == null && media.hls == null) R.string.no_avc else null
                watch.value = WatchState(media, choice, error)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w("MiracleTube", "Video lookup failed (${e.javaClass.simpleName})")
                watch.value = WatchState(error = e.displayError())
            }
        }
    }

    fun choose(choice: VideoChoice?) {
        val media = watch.value.media ?: return
        if (choice == null) state.remove<Int>("itag") else state["itag"] = choice.source.itag
        watch.value = WatchState(media, choice ?: AvcSelection.preferred(media.choices, limit))
    }

    fun stepDown(): Boolean {
        val previous = watch.value
        val media = previous.media ?: return false
        val current = previous.choice ?: return false
        val next = media.choices.drop(media.choices.indexOf(current) + 1)
            .firstOrNull { it.quality.fps <= current.quality.fps } ?: return false
        watch.value = WatchState(media, next, useHls = previous.useHls)
        return true
    }

    fun switchSource(): Boolean {
        val current = watch.value
        if (!current.useHls || current.choice == null) return false
        watch.value = current.copy(useHls = false)
        return true
    }

    fun toggle(video: Video) {
        viewModelScope.launch {
            bookmarked.value = library.toggle(video)
        }
    }

    fun onFirstFrame() {
        if (recorded) return
        val video = watch.value.media?.details?.video ?: return
        recorded = true
        viewModelScope.launch { library.record(video) }
    }
}
