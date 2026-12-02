package com.example.videoplayer

import android.content.Context
import android.net.Uri
import android.util.Patterns
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

data class VideoProgress(
    val uriString: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long
) {
    val fraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val isCompleted: Boolean
        get() = durationMs > 0L && (fraction >= 0.96f || (durationMs > 10_000L && durationMs - positionMs <= 2_000L))

    val hasResumePoint: Boolean
        get() = positionMs >= 2_000L && !isCompleted
}

class PlaybackHistoryManager(context: Context) {

    private val prefs = context.getSharedPreferences("cineplay_playback_history", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_AUTO_NEXT = "pref_auto_next_enabled"
        private const val KEY_LAST_URI = "pref_last_watched_uri"
        private const val PREFIX_POS = "pos_"
        private const val PREFIX_DUR = "dur_"
        private const val PREFIX_TITLE = "title_"
        private const val PREFIX_TIME = "time_"

        /**
         * Validates whether a URI is structurally valid and readable/streamable.
         */
        fun isValidPlayableUri(context: Context, uri: Uri?): Boolean {
            if (uri == null) return false
            val scheme = uri.scheme?.lowercase(Locale.US) ?: return false

            return when (scheme) {
                "http", "https" -> {
                    val raw = uri.toString().trim()
                    !uri.host.isNullOrBlank() && Patterns.WEB_URL.matcher(raw).matches()
                }
                "file" -> {
                    val path = uri.path ?: return false
                    val file = File(path)
                    file.exists() && file.canRead() && file.length() > 0L
                }
                "content" -> {
                    try {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
                    } catch (_: Exception) {
                        false
                    }
                }
                else -> false
            }
        }

        fun formatTime(durationMs: Long): String {
            val safeMs = durationMs.coerceAtLeast(0L)
            val hours = TimeUnit.MILLISECONDS.toHours(safeMs)
            val minutes = TimeUnit.MILLISECONDS.toMinutes(safeMs) % 60
            val seconds = TimeUnit.MILLISECONDS.toSeconds(safeMs) % 60
            return if (hours > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }

    fun isAutoNextEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_NEXT, true)

    fun setAutoNextEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_NEXT, enabled).apply()
    }

    fun saveProgress(uri: Uri, title: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0L || positionMs < 0L) return
        val key = uri.toString()
        val clampedPos = positionMs.coerceIn(0L, durationMs)
        val now = System.currentTimeMillis()

        prefs.edit()
            .putLong(PREFIX_POS + key, clampedPos)
            .putLong(PREFIX_DUR + key, durationMs)
            .putString(PREFIX_TITLE + key, title)
            .putLong(PREFIX_TIME + key, now)
            .putString(KEY_LAST_URI, key)
            .apply()
    }

    fun markCompleted(uri: Uri, title: String, durationMs: Long) {
        if (durationMs <= 0L) return
        saveProgress(uri, title, durationMs, durationMs)
    }

    fun getProgress(uri: Uri): VideoProgress? {
        val key = uri.toString()
        val dur = prefs.getLong(PREFIX_DUR + key, 0L)
        if (dur <= 0L) return null
        val pos = prefs.getLong(PREFIX_POS + key, 0L).coerceIn(0L, dur)
        val title = prefs.getString(PREFIX_TITLE + key, uri.lastPathSegment ?: "Video") ?: "Video"
        val time = prefs.getLong(PREFIX_TIME + key, 0L)
        return VideoProgress(key, title, pos, dur, time)
    }

    fun getLastUnfinishedVideo(): VideoProgress? {
        val lastUriStr = prefs.getString(KEY_LAST_URI, null) ?: return null
        val progress = getProgress(Uri.parse(lastUriStr)) ?: return null
        return if (progress.hasResumePoint) progress else null
    }
}
