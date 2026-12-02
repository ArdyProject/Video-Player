package com.example.videoplayer

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.videoplayer.databinding.ItemVideoBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class VideoAdapter(
    private val scope: CoroutineScope,
    private val historyManager: PlaybackHistoryManager,
    private val onVideoClick: (playlist: List<VideoItem>, position: Int) -> Unit
) : RecyclerView.Adapter<VideoAdapter.VideoViewHolder>() {

    private var allItems: List<VideoItem> = emptyList()
    private var filteredItems: List<VideoItem> = emptyList()
    private var currentQuery: String = ""

    private val thumbnailCache = object : LruCache<Long, Bitmap>(40) {}

    fun submitList(items: List<VideoItem>) {
        allItems = items
        filter(currentQuery)
    }

    fun refreshProgress() {
        notifyDataSetChanged()
    }

    fun getCurrentItems(): List<VideoItem> = filteredItems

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
        holder.bind(filteredItems[position], position)
    }

    override fun getItemCount(): Int = filteredItems.size

    inner class VideoViewHolder(
        private val binding: ItemVideoBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var thumbJob: Job? = null

        fun bind(item: VideoItem, position: Int) {
            val ctx = binding.root.context
            binding.tvTitle.text = item.title
            binding.tvDuration.text = PlaybackHistoryManager.formatTime(item.durationMs)
            binding.tvMeta.text = "${item.resolution} • ${formatSize(item.sizeBytes)} • ${item.folderName}"

            // Bind Spectrum Progress & Last Played Minute on Dashboard
            binding.spectrumProgress.setSeedKey(item.uri.toString())
            val saved = historyManager.getProgress(item.uri)
            if (saved != null && saved.positionMs > 0L) {
                val effectiveDuration = if (saved.durationMs > 0L) saved.durationMs else item.durationMs
                val fraction = (saved.positionMs.toFloat() / effectiveDuration.toFloat()).coerceIn(0f, 1f)
                binding.spectrumProgress.setProgress(fraction)

                if (saved.isCompleted) {
                    binding.tvLastWatched.text = "Selesai ditonton • ${PlaybackHistoryManager.formatTime(effectiveDuration)}"
                    binding.tvLastWatched.setTextColor(ContextCompat.getColor(ctx, R.color.success_green))
                    binding.tvResumeBadge.visibility = View.GONE
                } else if (saved.hasResumePoint) {
                    val lastTime = PlaybackHistoryManager.formatTime(saved.positionMs)
                    val totalTime = PlaybackHistoryManager.formatTime(effectiveDuration)
                    binding.tvLastWatched.text = "Terakhir: $lastTime / $totalTime"
                    binding.tvLastWatched.setTextColor(ContextCompat.getColor(ctx, R.color.cyan_accent))
                    binding.tvResumeBadge.visibility = View.VISIBLE
                } else {
                    binding.tvLastWatched.text = "Belum diputar"
                    binding.tvLastWatched.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                    binding.tvResumeBadge.visibility = View.GONE
                }
            } else {
                binding.spectrumProgress.setProgress(0f)
                binding.tvLastWatched.text = "Belum diputar"
                binding.tvLastWatched.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
                binding.tvResumeBadge.visibility = View.GONE
            }

            binding.root.setOnClickListener {
                onVideoClick(filteredItems, position)
            }

            thumbJob?.cancel()
            val cached = thumbnailCache.get(item.id)
            if (cached != null) {
                binding.ivThumbnail.setImageBitmap(cached)
            } else {
                binding.ivThumbnail.setImageDrawable(null)
                thumbJob = scope.launch {
                    val bmp = loadThumbnail(ctx, item.uri)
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
