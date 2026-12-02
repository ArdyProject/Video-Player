package com.example.videoplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.videoplayer.databinding.ActivityMainBinding
import com.example.videoplayer.databinding.DialogDeveloperInfoBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SHOW_DEV_POPUP = "extra_show_dev_popup"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: VideoRepository
    private lateinit var historyManager: PlaybackHistoryManager
    private lateinit var adapter: VideoAdapter
    private var pendingDevPopup = false

    private val requiredPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            loadVideos()
        } else {
            showPermissionState()
        }
    }

    private val pickVideoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        if (!PlaybackHistoryManager.isValidPlayableUri(this, uri)) {
            Toast.makeText(this, "File video tidak valid atau tidak dapat dibaca", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        openSinglePlayer(uri, uri.lastPathSegment ?: "Local Video")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = VideoRepository(this)
        historyManager = PlaybackHistoryManager(this)
        adapter = VideoAdapter(lifecycleScope, historyManager) { playlist, position ->
            openPlaylistPlayer(playlist, position)
        }

        binding.rvVideos.layoutManager = LinearLayoutManager(this)
        binding.rvVideos.adapter = adapter

        binding.etSearch.doAfterTextChanged { text ->
            adapter.filter(text?.toString().orEmpty())
        }

        binding.btnDevInfo.setOnClickListener {
            showDeveloperInfoPopup()
        }

        binding.btnOpenFile.setOnClickListener {
            pickVideoLauncher.launch("video/*")
        }

        binding.btnStreamUrl.setOnClickListener {
            showStreamUrlDialog()
        }

        binding.btnGrantPermission.setOnClickListener {
            permissionLauncher.launch(requiredPermission)
        }

        binding.swipeRefresh.setOnRefreshListener {
            checkPermissionAndLoad()
        }

        // Trigger Developer Info Popup right after Splash Loading Screen finishes
        if (intent.getBooleanExtra(EXTRA_SHOW_DEV_POPUP, false)) {
            intent.removeExtra(EXTRA_SHOW_DEV_POPUP)
            pendingDevPopup = true
        }

        if (pendingDevPopup) {
            pendingDevPopup = false
            showDeveloperInfoPopup {
                checkPermissionAndLoad()
            }
        } else {
            checkPermissionAndLoad()
        }
    }

    private fun showDeveloperInfoPopup(onDismissed: (() -> Unit)? = null) {
        val dialogBinding = DialogDeveloperInfoBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(dialogBinding.root)
            .setCancelable(true)
            .create()

        dialogBinding.btnCloseDevDialog.setOnClickListener {
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            onDismissed?.invoke()
        }

        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        adapter.refreshProgress()
        updateQuickResumeCard()
    }

    private fun updateQuickResumeCard() {
        val lastProgress = historyManager.getLastUnfinishedVideo()
        val parsedUri = lastProgress?.let { Uri.parse(it.uriString) }

        if (lastProgress != null && parsedUri != null && PlaybackHistoryManager.isValidPlayableUri(this, parsedUri)) {
            binding.cardQuickResume.visibility = View.VISIBLE
            binding.tvQuickResumeTitle.text = lastProgress.title
            val posStr = PlaybackHistoryManager.formatTime(lastProgress.positionMs)
            val durStr = PlaybackHistoryManager.formatTime(lastProgress.durationMs)
            binding.tvQuickResumeTime.text = "Terakhir: $posStr / $durStr"

            binding.spectrumQuickResume.setSeedKey(lastProgress.uriString)
            binding.spectrumQuickResume.setProgress(lastProgress.fraction)

            val launchResume = View.OnClickListener {
                val currentItems = adapter.getCurrentItems()
                val idx = currentItems.indexOfFirst { it.uri == parsedUri }
                if (idx >= 0) {
                    openPlaylistPlayer(currentItems, idx)
                } else {
                    openSinglePlayer(parsedUri, lastProgress.title)
                }
            }
            binding.cardQuickResume.setOnClickListener(launchResume)
            binding.btnQuickResumePlay.setOnClickListener(launchResume)
        } else {
            binding.cardQuickResume.visibility = View.GONE
        }
    }

    private fun checkPermissionAndLoad() {
        if (ContextCompat.checkSelfPermission(this, requiredPermission) == PackageManager.PERMISSION_GRANTED) {
            loadVideos()
        } else {
            binding.swipeRefresh.isRefreshing = false
            showPermissionState()
            permissionLauncher.launch(requiredPermission)
        }
    }

    private fun loadVideos() {
        binding.swipeRefresh.isRefreshing = true
        lifecycleScope.launch {
            val videos = repository.loadLocalVideos()
            binding.swipeRefresh.isRefreshing = false
            adapter.submitList(videos)
            updateQuickResumeCard()

            if (videos.isEmpty()) {
                binding.layoutState.visibility = View.VISIBLE
                binding.tvStateMessage.text = getString(R.string.empty_videos)
                binding.btnGrantPermission.visibility = View.GONE
            } else {
                binding.layoutState.visibility = View.GONE
            }
        }
    }

    private fun showPermissionState() {
        binding.layoutState.visibility = View.VISIBLE
        binding.tvStateMessage.text = getString(R.string.permission_rationale)
        binding.btnGrantPermission.visibility = View.VISIBLE
    }

    private fun showStreamUrlDialog() {
        val container = FrameLayout(this).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
        }
        val input = EditText(this).apply {
            hint = "https://example.com/video.mp4"
            setSingleLine()
        }
        container.addView(input)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.enter_stream_url)
            .setView(container)
            .setPositiveButton(R.string.play) { _, _ ->
                val rawUrl = input.text.toString().trim()
                if (rawUrl.isEmpty()) {
                    Toast.makeText(this, "URL tidak boleh kosong", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val parsedUri = Uri.parse(rawUrl)
                if (!PlaybackHistoryManager.isValidPlayableUri(this, parsedUri)) {
                    Toast.makeText(this, "Format URL tidak valid. Gunakan http:// atau https:// yang benar", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val title = parsedUri.lastPathSegment?.takeIf { it.isNotBlank() } ?: "Network Stream"
                openSinglePlayer(parsedUri, title)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openPlaylistPlayer(playlist: List<VideoItem>, startIndex: Int) {
        if (playlist.isEmpty() || startIndex !in playlist.indices) {
            Toast.makeText(this, "Daftar video tidak valid", Toast.LENGTH_SHORT).show()
            return
        }
        val selected = playlist[startIndex]
        if (!PlaybackHistoryManager.isValidPlayableUri(this, selected.uri)) {
            Toast.makeText(this, "File video sudah tidak tersedia atau rusak", Toast.LENGTH_SHORT).show()
            return
        }

        val uris = ArrayList(playlist.map { it.uri.toString() })
        val titles = ArrayList(playlist.map { it.title })

        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = selected.uri
            putExtra(PlayerActivity.EXTRA_VIDEO_TITLE, selected.title)
            putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_URIS, uris)
            putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_TITLES, titles)
            putExtra(PlayerActivity.EXTRA_CURRENT_INDEX, startIndex)
        }
        startActivity(intent)
    }

    private fun openSinglePlayer(uri: Uri, title: String) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = uri
            putExtra(PlayerActivity.EXTRA_VIDEO_TITLE, title)
            putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_URIS, arrayListOf(uri.toString()))
            putStringArrayListExtra(PlayerActivity.EXTRA_PLAYLIST_TITLES, arrayListOf(title))
            putExtra(PlayerActivity.EXTRA_CURRENT_INDEX, 0)
        }
        startActivity(intent)
    }
}
