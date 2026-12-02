package com.example.videoplayer

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.videoplayer.databinding.ItemVideoBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.TimeUnit

class VideoAdapter(
    private val scope: CoroutineScope,
    private val onVideoClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<VideoAdapter.VideoViewHolder>() {

    private var allItems: List<VideoItem> = emptyList()
    private var filteredItems: List<VideoItem> = emptyList()
    private var currentQuery: String = ""

    private val thumbnailCache = object : LruCache<Long, Bitmap>(40) {}

    fun submitList(items: List<VideoItem>) {
        allItems = items
        filter(currentQuery)
    }

    fun filter(query: String) {
        currentQuery = query
        filteredItems = if (query.isBlank()) {
            allItems
        } else {
            val lower = query.lowercase(Locale.getDefault())
            allItems.filter {
                it.title.lowercase(Locale.getDefault()).contains(lower) ||
                    it.folderName.lowercase(Locale.getDefault()).contains(lower)
            }
        }
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VideoViewHolder {
        val binding = ItemVideoBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VideoViewHolder(binding)
    }

    override fun onBindViewHolder(holder: VideoViewHolder, position: Int) {
        holder.bind(filteredItems[position])
    }

    override fun getItemCount(): Int = filteredItems.size

    inner class VideoViewHolder(
        private val binding: ItemVideoBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var thumbJob: Job? = null

        fun bind(item: VideoItem) {
            binding.tvTitle.text = item.title
            binding.tvDuration.text = formatDuration(item.durationMs)
            binding.tvMeta.text = "${item.resolution} • ${formatSize(item.sizeBytes)} • ${item.folderName}"

            binding.root.setOnClickListener { onVideoClick(item) }

            thumbJob?.cancel()
            val cached = thumbnailCache.get(item.id)
            if (cached != null) {
                binding.ivThumbnail.setImageBitmap(cached)
            } else {
                binding.ivThumbnail.setImageDrawable(null)
                thumbJob = scope.launch {
                    val bmp = loadThumbnail(binding.root.context, item.uri)
                    if (bmp != null) {
                        thumbnailCache.put(item.id, bmp)
                        binding.ivThumbnail.setImageBitmap(bmp)
                    }
                }
            }
        }

        private suspend fun loadThumbnail(context: Context, uri: Uri): Bitmap? =
            withContext(Dispatchers.IO) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        context.contentResolver.loadThumbnail(uri, Size(320, 180), null)
                    } else {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, uri)
                            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        } finally {
                            retriever.release()
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }

        private fun formatDuration(durationMs: Long): String {
            val hours = TimeUnit.MILLISECONDS.toHours(durationMs)
            val minutes = TimeUnit.MILLISECONDS.toMinutes(durationMs) % 60
            val seconds = TimeUnit.MILLISECONDS.toSeconds(durationMs) % 60
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }

        private fun formatSize(bytes: Long): String {
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            val gb = mb / 1024.0
            return when {
                gb >= 1.0 -> String.format(Locale.US, "%.1f GB", gb)
                mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
                else -> String.format(Locale.US, "%.0f KB", kb)
            }
        }
    }
}
