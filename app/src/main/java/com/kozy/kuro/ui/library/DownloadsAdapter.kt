package com.kozy.kuro.ui.library

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.kozy.kuro.R
import com.kozy.kuro.data.DownloadManager
import com.kozy.kuro.data.DownloadTask
import com.kozy.kuro.util.ImageLoader

/** Library › Downloads list. */
class DownloadsAdapter(
    private val onClick: (DownloadTask) -> Unit,
    private val onAction: (DownloadTask) -> Unit,
    private val onDelete: (DownloadTask) -> Unit,
) : RecyclerView.Adapter<DownloadsAdapter.VH>() {

    private var items: List<DownloadTask> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<DownloadTask>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val poster: ShapeableImageView = view.findViewById(R.id.dl_poster)
        val title: TextView = view.findViewById(R.id.dl_title)
        val meta: TextView = view.findViewById(R.id.dl_meta)
        val status: TextView = view.findViewById(R.id.dl_status)
        val progress: LinearProgressIndicator = view.findViewById(R.id.dl_progress)
        val action: ImageView = view.findViewById(R.id.dl_action)
        val delete: ImageView = view.findViewById(R.id.dl_delete)
        val gallery: TextView = view.findViewById(R.id.dl_gallery)
        val actionContainer: View = action.parent as View
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_download, parent, false)
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: VH, position: Int) {
        val task = items[position]
        val ctx = holder.itemView.context
        ImageLoader.load(holder.poster, task.poster)
        holder.title.text = task.title?.takeIf { it.isNotBlank() } ?: "Untitled"
        val server = task.server?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
        holder.meta.text = "EP ${task.episode} · ${task.audioLabel} · ${task.kind.uppercase()}$server"

        val inFlight = task.status == DownloadManager.STATUS_QUEUED ||
            task.status == DownloadManager.STATUS_DOWNLOADING
        holder.progress.visibility = if (inFlight) View.VISIBLE else View.GONE
        holder.progress.progress = task.progress

        holder.status.text = when (task.status) {
            DownloadManager.STATUS_QUEUED -> "Queued"
            DownloadManager.STATUS_DOWNLOADING -> "Downloading · ${task.progress}%"
            DownloadManager.STATUS_COMPLETED -> when {
                task.galleryUri != null -> "Completed · exported to gallery"
                task.kind == "mp4" -> "Completed · MP4 saved inside Kuro"
                else -> {
                    val subs = task.localSubtitles?.size ?: 0
                    "Completed · offline video + audio" +
                        if (subs > 0) " + $subs subtitle" + (if (subs == 1) "" else "s") else ""
                }
            }
            DownloadManager.STATUS_FAILED -> "Failed · ${task.error ?: "unknown error"}"
            else -> task.status
        }
        val failed = task.status == DownloadManager.STATUS_FAILED
        holder.status.setTextColor(
            ContextCompat.getColor(ctx, if (failed) R.color.danger else R.color.text_tertiary)
        )

        holder.action.setImageResource(
            when (task.status) {
                DownloadManager.STATUS_QUEUED, DownloadManager.STATUS_DOWNLOADING -> R.drawable.ic_pause
                DownloadManager.STATUS_FAILED -> R.drawable.ic_refresh
                DownloadManager.STATUS_COMPLETED -> R.drawable.ic_play
                else -> R.drawable.ic_download
            }
        )
        holder.actionContainer.visibility = View.VISIBLE
        holder.action.setOnClickListener { onAction(task) }
        holder.delete.setOnClickListener { onDelete(task) }

        val saved = task.status == DownloadManager.STATUS_COMPLETED && !task.galleryUri.isNullOrBlank()
        holder.gallery.visibility = if (saved) View.VISIBLE else View.GONE
        holder.gallery.text = "Saved to Gallery › Movies/Kuro" +
            (task.galleryName?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")

        holder.itemView.setOnClickListener { onClick(task) }
    }
}
