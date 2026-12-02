package com.example.videoplayer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Custom Spectrum Progress Bar view that supports:
 * 1. Deterministic video progress visualization on the Dashboard.
 * 2. Real-time audio FFT spectrum + beat pulse reactivity during video playback.
 * 3. Animated beat-wave loading effect on the Splash Screen.
 */
class SpectrumProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var barCount = 54
    private var baseAmplitudes = FloatArray(barCount) { 0.45f }
    private var liveAudioAmplitudes: FloatArray? = null
    private var beatIntensity = 0f

    private var progressFraction = 0f
    private var isLiveAnimating = false
    private var phase = 0f

    var onSeekListener: ((Float) -> Unit)? = null

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val beatGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#5518FFFF")
    }

    private val inactivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#2E3548")
    }

    private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#18FFFF")
    }

    private val barRect = RectF()
    private val glowRect = RectF()

    private val pulseAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 1200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { anim ->
            phase = anim.animatedValue as Float
            invalidate()
        }
    }

    init {
        generateSpectrumPattern("default_video_seed")
    }

    fun setSeedKey(seedKey: String) {
        generateSpectrumPattern(seedKey)
        invalidate()
    }

    private fun generateSpectrumPattern(seedKey: String) {
        val random = Random(seedKey.hashCode())
        baseAmplitudes = FloatArray(barCount) { idx ->
            val wave = 0.5f + 0.25f * sin(idx * 0.35f)
            val jitter = random.nextFloat() * 0.45f
            (wave * 0.55f + jitter).coerceIn(0.22f, 1.0f)
        }
    }

    /**
     * Feeds real-time FFT audio spectrum magnitudes and beat intensity from SpectrumAudioProcessor.
     */
    fun updateAudioSpectrum(bands: FloatArray, beat: Float) {
        if (bands.size == barCount) {
            liveAudioAmplitudes = bands
        } else if (bands.isNotEmpty()) {
            val resampled = FloatArray(barCount) { i ->
                val srcIdx = ((i.toFloat() / barCount) * bands.size).toInt().coerceIn(0, bands.lastIndex)
                bands[srcIdx]
            }
            liveAudioAmplitudes = resampled
        }
        beatIntensity = beat.coerceIn(0f, 1f)
        postInvalidateOnAnimation()
    }

    fun clearAudioSpectrum() {
        liveAudioAmplitudes = null
        beatIntensity = 0f
        invalidate()
    }

    fun setProgress(fraction: Float) {
        val clamped = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
        if (abs(clamped - progressFraction) >= 0.001f || clamped == 0f || clamped == 1f) {
            progressFraction = clamped
            invalidate()
        }
    }

    fun setLivePlaying(playing: Boolean) {
        if (isLiveAnimating == playing) return
        isLiveAnimating = playing
        if (playing) {
            if (!pulseAnimator.isStarted) pulseAnimator.start()
        } else {
            pulseAnimator.cancel()
            phase = 0f
            beatIntensity = 0f
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0) {
            activePaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), 0f,
                intArrayOf(
                    Color.parseColor("#7C4DFF"),
                    Color.parseColor("#B388FF"),
                    Color.parseColor("#18FFFF")
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val slotWidth = w / barCount
        val barWidth = (slotWidth * 0.58f).coerceAtLeast(2f)
        val cornerRadius = barWidth / 2f
        val activeThresholdX = w * progressFraction
        val liveBands = liveAudioAmplitudes

        for (i in 0 until barCount) {
            val left = i * slotWidth + (slotWidth - barWidth) / 2f
            val right = left + barWidth
            val centerX = (left + right) / 2f
            val isPlayedSection = progressFraction > 0f && centerX <= activeThresholdX

            val amp: Float = when {
                // Real-time audio FFT spectrum active in PlayerActivity
                liveBands != null && isLiveAnimating -> {
                    val fftVal = liveBands[i]
                    val beatBoost = if (i < 16) beatIntensity * 0.22f else beatIntensity * 0.08f
                    if (isPlayedSection) {
                        max(0.18f, (fftVal + beatBoost).coerceIn(0.18f, 1.0f))
                    } else {
                        // Subtle reactive preview on unplayed portion too
                        (0.16f + fftVal * 0.36f).coerceIn(0.16f, 0.55f)
                    }
                }
                // Fallback wave animation (e.g., Splash Loading Screen)
                isLiveAnimating && isPlayedSection -> {
                    val dynamicMod = 0.68f + 0.32f * sin(phase + i * 0.45f)
                    (baseAmplitudes[i] * dynamicMod).coerceIn(0.20f, 1.0f)
                }
                // Static progress bar on Dashboard cards
                else -> baseAmplitudes[i]
            }

            val barHeight = (h * amp).coerceAtLeast(4f)
            val top = (h - barHeight) / 2f
            val bottom = top + barHeight

            if (isPlayedSection && beatIntensity > 0.25f && liveBands != null) {
                beatGlowPaint.alpha = (beatIntensity * 110).toInt().coerceIn(20, 120)
                glowRect.set(left - 1.5f, (top - 2f).coerceAtLeast(0f), right + 1.5f, (bottom + 2f).coerceAtMost(h))
                canvas.drawRoundRect(glowRect, cornerRadius + 1f, cornerRadius + 1f, beatGlowPaint)
            }

            barRect.set(left, top, right, bottom)
            val paint = if (isPlayedSection) activePaint else inactivePaint
            canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, paint)
        }

        if (progressFraction in 0.01f..0.99f && onSeekListener != null) {
            val headX = activeThresholdX.coerceIn(3f, w - 3f)
            val pulseRadius = (h * 0.20f + beatIntensity * 3.5f).coerceAtLeast(4f)
            canvas.drawCircle(headX, h / 2f, pulseRadius, headPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val listener = onSeekListener ?: return super.onTouchEvent(event)
        if (width <= 0) return false
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val fraction = (event.x / width.toFloat()).coerceIn(0f, 1f)
                setProgress(fraction)
                listener.invoke(fraction)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pulseAnimator.cancel()
    }
}
