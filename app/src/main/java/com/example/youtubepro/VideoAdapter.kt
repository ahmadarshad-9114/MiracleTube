package com.example.youtubepro

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.allowHardware
import com.example.youtubepro.databinding.CreatorItemBinding
import java.util.Locale

fun Long.compactCount(): String {
    fun compact(scale: Int, unit: String) =
        String.format(Locale.US, "%.1f", this.toDouble() / scale).removeSuffix(".0") + unit
    return when {
        this >= 1_000_000_000 -> compact(1_000_000_000, "B")
        this >= 1_000_000 -> compact(1_000_000, "M")
        this >= 1_000 -> compact(1_000, "K")
        else -> toString()
    }
}

fun Video.metadata(context: Context, includeChannel: Boolean = true): String =
    listOfNotNull(channel.takeIf { includeChannel && it.isNotBlank() },
        views.takeIf { it >= 0 }?.let { context.getString(R.string.views, it.compactCount()) },
        date?.takeIf { it.isNotBlank() }).joinToString(" · ")

private fun Video.time(context: Context): String = when {
    live -> context.getString(R.string.live)
    duration <= 0 -> ""
    duration >= 3600 -> String.format(Locale.US, "%d:%02d:%02d", duration / 3600, duration / 60 % 60, duration % 60)
    else -> String.format(Locale.US, "%d:%02d", duration / 60, duration % 60)
}

data class Row(val video: Video, val saved: Boolean)

enum class VideoStyle { FEED, RELATED, UPLOAD }

class VideoAdapter(
    private val open: (Video) -> Unit,
    private val toggle: (Video) -> Unit,
    private val style: VideoStyle = VideoStyle.FEED,
    private val artworkChanged: (() -> Unit)? = null
) : ListAdapter<Row, VideoAdapter.Holder>(object : DiffUtil.ItemCallback<Row>() {
    override fun areItemsTheSame(oldItem: Row, newItem: Row) = oldItem.video.id == newItem.video.id
    override fun areContentsTheSame(oldItem: Row, newItem: Row) = oldItem == newItem
}) {
    init { stateRestorationPolicy = StateRestorationPolicy.PREVENT_WHEN_EMPTY }

    fun display(videos: List<Video>, saved: List<Video>, after: () -> Unit = {}) {
        val ids = saved.mapTo(hashSetOf(), Video::id)
        submitList(videos.map { Row(it, it.id in ids) }, after)
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.title)
        val metadata: TextView = view.findViewById(R.id.metadata)
        val duration: TextView = view.findViewById(R.id.duration)
        val thumbnail: ImageView = view.findViewById(R.id.thumbnail)
        val bookmark: ImageButton = view.findViewById(R.id.bookmark)
        val avatar: ImageView? = view.findViewById(R.id.avatar)
        val initial: TextView? = view.findViewById(R.id.initial)
        val portrait: View? = view.findViewById<View>(R.id.portrait)?.apply { clipToOutline = true }
        init { view.findViewById<View>(R.id.preview).clipToOutline = true }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val layout = if (style == VideoStyle.FEED) R.layout.video_item else R.layout.compact_video
        return Holder(LayoutInflater.from(parent.context).inflate(layout, parent, false))
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder) {
        val (video, saved) = getItem(position)
        val context = itemView.context
        title.text = video.title
        metadata.text = video.metadata(context, includeChannel = style != VideoStyle.UPLOAD)
        if (style != VideoStyle.UPLOAD) {
            val visit = View.OnClickListener { ChannelActivity.open(context, video.channelUrl, video.id) }
            portrait?.contentDescription = context.getString(R.string.view_channel, video.channel)
            portrait?.setOnClickListener(visit)
            metadata.setOnClickListener(visit)
        }
        if (style == VideoStyle.FEED) {
            metadata.doOnLayout {
                if (metadata.layout?.getEllipsisCount(0) != 0 ||
                    metadata.paint.measureText(metadata.text.toString()) > metadata.width) {
                    metadata.text = video.copy(date = null).metadata(context)
                }
            }
        }
        duration.text = video.time(context)
        duration.isVisible = duration.text.isNotEmpty()
        initial?.text = video.channel.take(1).uppercase()
        avatar?.load(video.avatar)
        thumbnail.load(video.thumbnail) {
            if (artworkChanged != null) {
                // The dock samples feed thumbnails on a tiny software canvas.
                allowHardware(false)
                listener(onSuccess = { _, _ -> artworkChanged.invoke() })
            }
        }
        bookmark.setImageResource(if (saved) R.drawable.ic_saved else R.drawable.ic_bookmark)
        bookmark.setColorFilter(context.getColor(if (saved) R.color.accent else R.color.secondary))
        bookmark.contentDescription = context.getString(if (saved) R.string.unsave else R.string.save)
        bookmark.setOnClickListener { toggle(video) }
        itemView.setOnClickListener { open(video) }
    }
}

class CreatorAdapter : ListAdapter<Creator, CreatorAdapter.Holder>(object : DiffUtil.ItemCallback<Creator>() {
    override fun areItemsTheSame(oldItem: Creator, newItem: Creator) = oldItem.url == newItem.url
    override fun areContentsTheSame(oldItem: Creator, newItem: Creator) = oldItem == newItem
}) {
    class Holder(val ui: CreatorItemBinding) : RecyclerView.ViewHolder(ui.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(CreatorItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = with(holder.ui) {
        val creator = getItem(position)
        val context = root.context
        name.text = creator.name
        portrait.clipToOutline = true
        avatar.load(creator.avatar)
        initial.text = creator.name.take(1)
        meta.text = listOfNotNull(
            creator.subscribers.takeIf { it >= 0 }?.let { context.getString(R.string.subscribers, it.compactCount()) },
            creator.uploads.takeIf { it > 0 }?.let { context.getString(R.string.uploads, it.compactCount()) }
        ).joinToString(" · ").ifBlank { context.getString(R.string.channel) }
        root.setOnClickListener { ChannelActivity.open(context, creator.url) }
    }
}

class HeaderAdapter(private val header: View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    override fun getItemCount() = 1
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(header) {}
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
}
