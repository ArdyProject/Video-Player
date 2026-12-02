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
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.videoplayer.databinding.ActivityPlayerBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_VIDEO_TITLE = "extra_video_title"
        const val EXTRA_PLAYLIST_URIS = "extra_playlist_uris"
        const val EXTRA_PLAYLIST_TITLES = "extra_playlist_titles"
        const val EXTRA_CURRENT_INDEX = "extra_current_index"
    }

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var historyManager: PlaybackHistoryManager
    private var player: ExoPlayer? = null
    private var spectrumAudioProcessor: SpectrumAudioProcessor? = null

    private var playlistUris: List<Uri> = emptyList()
    private var playlistTitles: List<String> = emptyList()
    private var currentIndex: Int = 0

    private var videoUri: Uri? = null
    private var videoTitle: String = "Video"
    private var consecutiveErrors = 0
    private var hasAppliedInitialResume = false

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
    private var progressTickerJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        historyManager = PlaybackHistoryManager(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        hideSystemBars()
        extractIntentData(intent)
        setupControls()
        setupGestures()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        saveCurrentPlaybackProgress()
        setIntent(intent)
        extractIntentData(intent)
        releasePlayer()
        initializePlayer()
    }

    private fun extractIntentData(intent: Intent?) {
        val rawUris = intent?.getStringArrayListExtra(EXTRA_PLAYLIST_URIS)
        val rawTitles = intent?.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES)

        if (!rawUris.isNullOrEmpty()) {
            playlistUris = rawUris.mapNotNull { str ->
                runCatching { Uri.parse(str) }.getOrNull()
            }
            playlistTitles = rawTitles ?: playlistUris.map { it.lastPathSegment ?: "Video" }
            val requestedIdx = intent.getIntExtra(EXTRA_CURRENT_INDEX, 0)
            currentIndex = if (requestedIdx in playlistUris.indices) requestedIdx else 0
            videoUri = playlistUris.getOrNull(currentIndex)
            videoTitle = playlistTitles.getOrNull(currentIndex)
                ?: intent.getStringExtra(EXTRA_VIDEO_TITLE)
                ?: "Video"
        } else {
            val singleUri = intent?.data
            videoUri = singleUri
            videoTitle = intent?.getStringExtra(EXTRA_VIDEO_TITLE)
                ?: singleUri?.lastPathSegment
                ?: "Video"
            playlistUris = if (singleUri != null) listOf(singleUri) else emptyList()
            playlistTitles = listOf(videoTitle)
            currentIndex = 0
        }

        consecutiveErrors = 0
        hasAppliedInitialResume = false
        updateHeaderUi()
    }

    private fun updateHeaderUi() {
        binding.tvVideoTitle.text = videoTitle
        videoUri?.let { binding.playerSpectrumProgress.setSeedKey(it.toString()) }

        val autoNext = historyManager.isAutoNextEnabled()
        val activeTint = if (autoNext) R.color.cyan_accent else R.color.text_secondary
        binding.btnAutoNext.setColorFilter(ContextCompat.getColor(this, activeTint))

        if (playlistUris.size > 1) {
            binding.tvQueueInfo.visibility = View.VISIBLE
            val status = if (autoNext) "Putar Otomatis Aktif" else "Putar Otomatis Nonaktif"
            binding.tvQueueInfo.text = "${currentIndex + 1} / ${playlistUris.size} • $status"
        } else {
            binding.tvQueueInfo.visibility = View.GONE
        }

        binding.btnPrev.alpha = if (currentIndex > 0) 1.0f else 0.4f
        binding.btnNext.alpha = if (currentIndex < playlistUris.size - 1) 1.0f else 0.4f
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener {
            saveCurrentPlaybackProgress()
            finish()
        }

        binding.btnPrev.setOnClickListener {
            playPreviousVideo()
        }

        binding.btnNext.setOnClickListener {
            playNextVideo(isAutomatic = false)
        }

        binding.btnAutoNext.setOnClickListener {
            val nextState = !historyManager.isAutoNextEnabled()
            historyManager.setAutoNextEnabled(nextState)
            updateHeaderUi()
            showHud(if (nextState) "Putar Otomatis: Aktif" else "Putar Otomatis: Nonaktif")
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

        binding.playerSpectrumProgress.onSeekListener = { fraction ->
            val exo = player
            if (exo != null && exo.duration > 0L) {
                val targetMs = (exo.duration * fraction).toLong()
                exo.seekTo(targetMs)
                showHud("Posisi: ${PlaybackHistoryManager.formatTime(targetMs)}")
            }
        }

        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                if (!isScreenLocked) {
                    binding.topBar.visibility = visibility
                    binding.bottomSpectrumContainer.visibility = visibility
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
        binding.tvGestureHud.postDelayed(hideHudRunnable, 1300L)
    }

    private fun setScreenLocked(locked: Boolean) {
        isScreenLocked = locked
        if (locked) {
            binding.playerView.useController = false
            binding.topBar.visibility = View.GONE
            binding.bottomSpectrumContainer.visibility = View.GONE
            binding.btnUnlock.visibility = View.VISIBLE
            Toast.makeText(this, R.string.screen_locked, Toast.LENGTH_SHORT).show()
        } else {
            binding.playerView.useController = true
            binding.playerView.showController()
            binding.topBar.visibility = View.VISIBLE
            binding.bottomSpectrumContainer.visibility = View.VISIBLE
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
            binding.bottomSpectrumContainer.visibility = View.GONE
            binding.playerView.useController = false
        } else if (!isScreenLocked) {
            binding.playerView.useController = true
            binding.topBar.visibility = View.VISIBLE
            binding.bottomSpectrumContainer.visibility = View.VISIBLE
        }
    }

    private fun playPreviousVideo() {
        if (currentIndex <= 0 || playlistUris.isEmpty()) {
            showHud("Ini adalah video pertama")
            return
        }
        saveCurrentPlaybackProgress()
        switchToIndex(currentIndex - 1, isAutomatic = false)
    }

    private fun playNextVideo(isAutomatic: Boolean) {
        if (currentIndex + 1 >= playlistUris.size) {
            if (isAutomatic) {
                showHud("Semua video dalam daftar telah diputar")
            } else {
                showHud("Ini adalah video terakhir")
            }
            return
        }
        if (!isAutomatic) {
            saveCurrentPlaybackProgress()
        }
        switchToIndex(currentIndex + 1, isAutomatic = isAutomatic)
    }

    private fun switchToIndex(targetIndex: Int, isAutomatic: Boolean) {
        if (targetIndex !in playlistUris.indices) return
        val nextUri = playlistUris[targetIndex]
        val nextTitle = playlistTitles.getOrElse(targetIndex) { nextUri.lastPathSegment ?: "Video" }

        if (!PlaybackHistoryManager.isValidPlayableUri(this, nextUri)) {
            consecutiveErrors++
            if (consecutiveErrors < playlistUris.size && targetIndex + 1 < playlistUris.size) {
                Toast.makeText(this, "Melewati file tidak valid: $nextTitle", Toast.LENGTH_SHORT).show()
                switchToIndex(targetIndex + 1, isAutomatic)
            } else {
                Toast.makeText(this, "Tidak ada video valid berikutnya", Toast.LENGTH_SHORT).show()
            }
            return
        }

        currentIndex = targetIndex
        videoUri = nextUri
        videoTitle = nextTitle
        hasAppliedInitialResume = false
        spectrumAudioProcessor?.resetDecay()
        updateHeaderUi()

        if (isAutomatic) {
            showHud("Putar selanjutnya: $videoTitle")
        }

        val exo = player
        if (exo != null) {
            exo.setMediaItem(MediaItem.fromUri(nextUri))
            exo.playbackParameters = PlaybackParameters(speedValues[currentSpeedIndex])
            exo.prepare()
            exo.playWhenReady = true
        } else {
            initializePlayer()
        }
    }

    private fun initializePlayer() {
        val uri = videoUri
        if (uri == null || !PlaybackHistoryManager.isValidPlayableUri(this, uri)) {
            Toast.makeText(this, "URI video tidak valid atau file tidak ditemukan", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val processor = SpectrumAudioProcessor(bandCount = 54).apply {
            onSpectrumFrameListener = { bands, beatIntensity ->
                binding.playerSpectrumProgress.updateAudioSpectrum(bands, beatIntensity)
            }
        }
        spectrumAudioProcessor = processor

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(processor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }

        player = ExoPlayer.Builder(this, renderersFactory).build().also { exo ->
            binding.playerView.player = exo
            exo.setMediaItem(MediaItem.fromUri(uri))
            exo.playbackParameters = PlaybackParameters(speedValues[currentSpeedIndex])
            exo.playWhenReady = true

            exo.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    binding.playerSpectrumProgress.setLivePlaying(isPlaying)
                    if (!isPlaying) {
                        processor.resetDecay()
                        saveCurrentPlaybackProgress()
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        consecutiveErrors = 0
                        if (!hasAppliedInitialResume) {
                            hasAppliedInitialResume = true
                            val currentUri = videoUri
                            val dur = exo.duration
                            if (currentUri != null && dur > 0L) {
                                val saved = historyManager.getProgress(currentUri)
                                if (saved != null && saved.hasResumePoint && saved.positionMs < dur) {
                                    exo.seekTo(saved.positionMs)
                                    showHud("Melanjutkan dari ${PlaybackHistoryManager.formatTime(saved.positionMs)}")
                                }
                            }
                        }
                    } else if (playbackState == Player.STATE_ENDED) {
                        val currentUri = videoUri
                        val dur = exo.duration
                        if (currentUri != null && dur > 0L) {
                            historyManager.markCompleted(currentUri, videoTitle, dur)
                        }
                        processor.resetDecay()
                        binding.playerSpectrumProgress.setProgress(1f)
                        binding.playerSpectrumProgress.setLivePlaying(false)

                        if (historyManager.isAutoNextEnabled()) {
                            playNextVideo(isAutomatic = true)
                        }
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    consecutiveErrors++
                    Toast.makeText(
                        this@PlayerActivity,
                        "Gagal memutar '$videoTitle': ${error.errorCodeName}",
                        Toast.LENGTH_SHORT
                    ).show()

                    if (historyManager.isAutoNextEnabled() &&
                        consecutiveErrors < playlistUris.size &&
                        currentIndex + 1 < playlistUris.size
                    ) {
                        playNextVideo(isAutomatic = true)
                    }
                }
            })

            exo.prepare()
        }

        startProgressTicker()
    }

    private fun startProgressTicker() {
        progressTickerJob?.cancel()
        progressTickerJob = lifecycleScope.launch {
            var tickCounter = 0
            while (isActive) {
                val exo = player
                if (exo != null && exo.duration > 0L) {
                    val pos = exo.currentPosition.coerceAtLeast(0L)
                    val dur = exo.duration
                    val fraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    binding.playerSpectrumProgress.setProgress(fraction)

                    if (exo.isPlaying) {
                        tickCounter++
                        if (tickCounter % 10 == 0) {
                            saveCurrentPlaybackProgress()
                        }
                    }
                }
                delay(200L)
            }
        }
    }

    private fun saveCurrentPlaybackProgress() {
        val exo = player ?: return
        val uri = videoUri ?: return
        val dur = exo.duration
        val pos = exo.currentPosition
        if (dur > 0L && pos >= 0L) {
            historyManager.saveProgress(uri, videoTitle, pos, dur)
        }
    }

    private fun releasePlayer() {
        progressTickerJob?.cancel()
        saveCurrentPlaybackProgress()
        spectrumAudioProcessor?.onSpectrumFrameListener = null
        spectrumAudioProcessor = null
        binding.playerSpectrumProgress.clearAudioSpectrum()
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
        saveCurrentPlaybackProgress()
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
