package com.example.videoplayer

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.videoplayer.databinding.ActivityPlayerBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_VIDEO_TITLE = "extra_video_title"
    }

    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null
    private var videoUri: Uri? = null
    private var videoTitle: String = "Video"

    private var isScreenLocked = false
    private var currentResizeIndex = 0
    private val resizeModes = listOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
        AspectRatioFrameLayout.RESIZE_MODE_FILL to "Fill",
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom"
    )

    private val speedOptions = arrayOf("0.5x", "0.75x", "1.0x (Normal)", "1.25x", "1.5x", "2.0x")
    private val speedValues = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    private var currentSpeedIndex = 2

    private lateinit var audioManager: AudioManager
    private lateinit var gestureDetector: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        hideSystemBars()
        extractIntentData(intent)
        setupControls()
        setupGestures()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIntentData(intent)
        releasePlayer()
        initializePlayer()
    }

    private fun extractIntentData(intent: Intent?) {
        videoUri = intent?.data
        videoTitle = intent?.getStringExtra(EXTRA_VIDEO_TITLE)
            ?: videoUri?.lastPathSegment
            ?: "Video"
        binding.tvVideoTitle.text = videoTitle
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnSpeed.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Kecepatan Pemutaran")
                .setSingleChoiceItems(speedOptions, currentSpeedIndex) { dialog, which ->
                    currentSpeedIndex = which
                    player?.playbackParameters = PlaybackParameters(speedValues[which])
                    dialog.dismiss()
                }
                .show()
        }

        binding.btnAspect.setOnClickListener {
            currentResizeIndex = (currentResizeIndex + 1) % resizeModes.size
            val (mode, label) = resizeModes[currentResizeIndex]
            binding.playerView.resizeMode = mode
            showHud("Aspect Ratio: $label")
        }

        binding.btnRotate.setOnClickListener {
            val currentOrientation = resources.configuration.orientation
            requestedOrientation = if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }

        binding.btnPip.setOnClickListener {
            enterPipMode()
        }

        binding.btnLock.setOnClickListener {
            setScreenLocked(true)
        }

        binding.btnUnlock.setOnClickListener {
            setScreenLocked(false)
        }

        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                if (!isScreenLocked) {
                    binding.topBar.visibility = visibility
                }
            }
        )
    }

    private fun setupGestures() {
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isScreenLocked) return true
                val exo = player ?: return false
                val halfWidth = binding.playerView.width / 2f
                if (e.x < halfWidth) {
                    val target = (exo.currentPosition - 10_000L).coerceAtLeast(0L)
                    exo.seekTo(target)
                    showHud("-10 detik")
                } else {
                    val duration = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                    val target = (exo.currentPosition + 10_000L).coerceAtMost(duration)
                    exo.seekTo(target)
                    showHud("+10 detik")
                }
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                if (isScreenLocked || e1 == null) return false
                if (abs(distanceY) <= abs(distanceX)) return false

                val viewHeight = binding.playerView.height.takeIf { it > 0 } ?: return false
                val deltaPercent = (distanceY / viewHeight) * 1.2f
                val isLeftSide = e1.x < binding.playerView.width / 2f

                if (isLeftSide) {
                    adjustBrightness(deltaPercent)
                } else {
                    adjustVolume(deltaPercent)
                }
                return true
            }
        })

        binding.playerView.setOnTouchListener { _, event ->
            if (isScreenLocked) {
                if (event.action == MotionEvent.ACTION_UP) {
                    binding.btnUnlock.visibility = View.VISIBLE
                }
                true
            } else {
                gestureDetector.onTouchEvent(event)
                false
            }
        }
    }

    private fun adjustBrightness(delta: Float) {
        val lp = window.attributes
        val current = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
        val updated = (current + delta).coerceIn(0.05f, 1.0f)
        lp.screenBrightness = updated
        window.attributes = lp
        showHud("Kecerahan: ${(updated * 100).toInt()}%")
    }

    private var volumeAccumulator = 0f

    private fun adjustVolume(delta: Float) {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeAccumulator += delta * maxVol
        if (abs(volumeAccumulator) >= 1f) {
            val step = volumeAccumulator.toInt()
            volumeAccumulator -= step
            val newVol = (curVol + step).coerceIn(0, maxVol)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
            val pct = ((newVol.toFloat() / maxVol) * 100).toInt()
            showHud("Volume: $pct%")
        }
    }

    private val hideHudRunnable = Runnable {
        binding.tvGestureHud.visibility = View.GONE
    }

    private fun showHud(text: String) {
        binding.tvGestureHud.text = text
        binding.tvGestureHud.visibility = View.VISIBLE
        binding.tvGestureHud.removeCallbacks(hideHudRunnable)
        binding.tvGestureHud.postDelayed(hideHudRunnable, 900L)
    }

    private fun setScreenLocked(locked: Boolean) {
        isScreenLocked = locked
        if (locked) {
            binding.playerView.useController = false
            binding.topBar.visibility = View.GONE
            binding.btnUnlock.visibility = View.VISIBLE
            Toast.makeText(this, R.string.screen_locked, Toast.LENGTH_SHORT).show()
        } else {
            binding.playerView.useController = true
            binding.playerView.showController()
            binding.topBar.visibility = View.VISIBLE
            binding.btnUnlock.visibility = View.GONE
        }
    }

    private fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        } else {
            Toast.makeText(this, "Picture-in-Picture membutuhkan Android 8.0+", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            binding.topBar.visibility = View.GONE
            binding.playerView.useController = false
        } else if (!isScreenLocked) {
            binding.playerView.useController = true
            binding.topBar.visibility = View.VISIBLE
        }
    }

    private fun initializePlayer() {
        val uri = videoUri
        if (uri == null) {
            Toast.makeText(this, "URI video tidak ditemukan", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        player = ExoPlayer.Builder(this).build().also { exo ->
            binding.playerView.player = exo
            val mediaItem = MediaItem.fromUri(uri)
            exo.setMediaItem(mediaItem)
            exo.playWhenReady = true
            exo.addListener(object : Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Toast.makeText(
                        this@PlayerActivity,
                        "Gagal memutar video: ${error.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            })
            exo.prepare()
        }
    }

    private fun releasePlayer() {
        player?.release()
        player = null
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, binding.root).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT > 23) {
            initializePlayer()
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (Build.VERSION.SDK_INT <= 23 || player == null) {
            initializePlayer()
        }
    }

    override fun onPause() {
        super.onPause()
        if (Build.VERSION.SDK_INT <= 23) {
            releasePlayer()
        }
    }

    override fun onStop() {
        super.onStop()
        if (Build.VERSION.SDK_INT > 23) {
            releasePlayer()
        }
    }
}
