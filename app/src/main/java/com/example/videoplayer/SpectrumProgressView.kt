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
import kotlin.math.sin
import kotlin.random.Random

/**
 * Custom Spectrum Progress Bar view that visualizes playback progress
 * as vertical audio/video spectrum bars with gradient active fill and optional live pulse.
 */
class SpectrumProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var barCount = 54
    private var baseAmplitudes = FloatArray(barCount) { 0.45f }
    private var progressFraction = 0f
    private var isLiveAnimating = false
    private var phase = 0f

    var onSeekListener: ((Float) -> Unit)? = null

    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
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

    private val pulseAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 1400L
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

    /**
     * Generates a deterministic spectrum silhouette for a specific video URI/title
     * so each video card on the dashboard has a unique, consistent spectrum bar pattern.
     */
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
     * Updates playback progress in range [0f, 1f].
     */
    fun setProgress(fraction: Float) {
        val clamped = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
        if (abs(clamped - progressFraction) >= 0.001f || clamped == 0f || clamped == 1f) {
            progressFraction = clamped
            invalidate()
        }
    }

    /**
     * Enables subtle live spectrum wave animation during active playback in PlayerActivity.
     */
    fun setLivePlaying(playing: Boolean) {
        if (isLiveAnimating == playing) return
        isLiveAnimating = playing
        if (playing) {
            if (!pulseAnimator.isStarted) pulseAnimator.start()
        } else {
            pulseAnimator.cancel()
            phase = 0f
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

        for (i in 0 until barCount) {
            val left = i * slotWidth + (slotWidth - barWidth) / 2f
            val right = left + barWidth
            val centerX = (left + right) / 2f

            var amp = baseAmplitudes[i]
            if (isLiveAnimating && centerX <= activeThresholdX) {
                val dynamicMod = 0.82f + 0.18f * sin(phase + i * 0.45f)
                amp = (amp * dynamicMod).coerceIn(0.22f, 1.0f)
            }

            val barHeight = (h * amp).coerceAtLeast(4f)
            val top = (h - barHeight) / 2f
            val bottom = top + barHeight

            barRect.set(left, top, right, bottom)
            val paint = if (progressFraction > 0f && centerX <= activeThresholdX) {
                activePaint
            } else {
                inactivePaint
            }
            canvas.drawRoundRect(barRect, cornerRadius, cornerRadius, paint)
        }

        // Draw subtle playhead indicator if partially watched
        if (progressFraction in 0.01f..0.99f && onSeekListener != null) {
            val headX = activeThresholdX.coerceIn(3f, w - 3f)
            canvas.drawCircle(headX, h / 2f, (h * 0.24f).coerceAtLeast(4f), headPaint)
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
