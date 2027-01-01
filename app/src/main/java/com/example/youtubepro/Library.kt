package com.example.youtubepro

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Stores public video metadata only. Playback URLs expire and are resolved on every open. */
class Library(context: Context) {
    private val app = context.applicationContext
    private val preferences by lazy { app.getSharedPreferences("library", Context.MODE_PRIVATE) }

    suspend fun saved() = withContext(io) { read(SAVED) }
    suspend fun recent() = withContext(io) { read(HISTORY) }
    suspend fun clearRecent() = withContext(io) { preferences.edit { remove(HISTORY) } }

    suspend fun record(video: Video) = withContext(io) {
        write(HISTORY, (listOf(video) + read(HISTORY).filterNot { it.id == video.id }).take(60))
    }

    suspend fun toggle(video: Video): List<Video> = withContext(io) {
        val saved = read(SAVED)
        val newList = if (saved.any { it.id == video.id }) saved.filterNot { it.id == video.id }
                      else listOf(video) + saved
        write(SAVED, newList)
        newList
    }

    private fun read(key: String): List<Video> {
        val entries = JSONArray(preferences.getString(key, "[]"))
        return List(entries.length()) { index ->
            val item = entries.getJSONObject(index)
            Video(
                item.getString("id"), item.getString("title"), item.optString("channel"),
                item.optString("image").ifEmpty { null }, item.optString("avatar").ifEmpty { null },
                item.optLong("length", -1), item.optBoolean("live"), item.optLong("views", -1),
                item.optString("date").ifEmpty { null }, item.optString("channelUrl").ifEmpty { null }
            )
        }
    }

    private fun write(key: String, list: List<Video>) {
        val entries = JSONArray()
        for (video in list) entries.put(JSONObject().apply {
            put("id", video.id)
            put("title", video.title)
            put("channel", video.channel)
            put("channelUrl", video.channelUrl)
            put("image", video.thumbnail)
            put("avatar", video.avatar)
            put("length", video.duration)
            put("live", video.live)
            put("views", video.views)
            put("date", video.date)
        })
        preferences.edit { putString(key, entries.toString()) }
    }

    private companion object {
        const val SAVED = "saved"
        const val HISTORY = "history"
        val io = Dispatchers.IO.limitedParallelism(1)
    }
}
