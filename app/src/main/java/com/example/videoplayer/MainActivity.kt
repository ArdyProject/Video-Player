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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: VideoRepository
    private lateinit var adapter: VideoAdapter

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
        uri?.let {
            openPlayer(it, it.lastPathSegment ?: "Local Video")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = VideoRepository(this)
        adapter = VideoAdapter(lifecycleScope) { video ->
            openPlayer(video.uri, video.title)
        }

        binding.rvVideos.layoutManager = LinearLayoutManager(this)
        binding.rvVideos.adapter = adapter

        binding.etSearch.doAfterTextChanged { text ->
            adapter.filter(text?.toString().orEmpty())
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

        checkPermissionAndLoad()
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
                val url = input.text.toString().trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    openPlayer(Uri.parse(url), url.substringAfterLast('/').ifBlank { "Network Stream" })
                } else {
                    Toast.makeText(this, "Masukkan URL http:// atau https:// yang valid", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openPlayer(uri: Uri, title: String) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            data = uri
            putExtra(PlayerActivity.EXTRA_VIDEO_TITLE, title)
        }
        startActivity(intent)
    }
}
