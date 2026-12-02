package com.example.videoplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real-time Media3 AudioProcessor that taps into decoded 16-bit PCM audio samples
 * directly from ExoPlayer's audio pipeline (no RECORD_AUDIO permission required).
 * Performs a 128-point Radix-2 FFT + Bass Beat Transient Detection to drive live
 * beat-reactive spectrum bars.
 */
@OptIn(UnstableApi::class)
class SpectrumAudioProcessor(
    private val bandCount: Int = 54
) : BaseAudioProcessor() {

    companion object {
        private const val FFT_SIZE = 128
    }

    private val real = FloatArray(FFT_SIZE)
    private val imag = FloatArray(FFT_SIZE)
    private val hannWindow = FloatArray(FFT_SIZE) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (FFT_SIZE - 1)))).toFloat()
    }

    @Volatile
    private var smoothedBands = FloatArray(bandCount) { 0.14f }

    @Volatile
    private var smoothedBeat = 0f

    private var movingBassEnergy = 0.05f

    /**
     * Thread-safe listener invoked on audio thread whenever new FFT spectrum + beat energy is ready.
     */
    @Volatile
    var onSpectrumFrameListener: ((bands: FloatArray, beatIntensity: Float) -> Unit)? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        // Read-only slice so ExoPlayer's audio output remains completely unaltered
        val analysisSlice = inputBuffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
        processPcm16Samples(analysisSlice, inputAudioFormat.channelCount)

        val outBuffer = replaceOutputBuffer(remaining)
        outBuffer.put(inputBuffer)
        outBuffer.flip()
    }

    override fun onFlush() {
        resetDecay()
    }

    override fun onReset() {
        resetDecay()
    }

    fun resetDecay() {
        smoothedBands = FloatArray(bandCount) { 0.14f }
        smoothedBeat = 0f
        movingBassEnergy = 0.05f
    }

    private fun processPcm16Samples(buffer: ByteBuffer, channelCount: Int) {
        val channels = max(1, channelCount)
        val totalShorts = buffer.remaining() / 2
        val totalFrames = totalShorts / channels
        if (totalFrames < FFT_SIZE) return

        // Stride across buffer so we sample representative frames cleanly
        val step = max(1, totalFrames / FFT_SIZE)
        var bassSumSq = 0f

        for (i in 0 until FFT_SIZE) {
            val frameIdx = min(totalFrames - 1, i * step)
            val byteOffset = frameIdx * channels * 2
            if (byteOffset + 1 >= buffer.limit()) {
                real[i] = 0f
                imag[i] = 0f
                continue
            }

            // Average channels to mono normalized [-1.0, 1.0]
            var monoSample = 0f
            for (ch in 0 until channels) {
                val pos = byteOffset + ch * 2
                if (pos + 1 < buffer.limit()) {
                    monoSample += buffer.getShort(pos) / 32768f
                }
            }
            monoSample /= channels
            bassSumSq += monoSample * monoSample
            real[i] = monoSample * hannWindow[i]
            imag[i] = 0f
        }

        // Compute 128-point Radix-2 FFT
        computeFft(real, imag)

        // Extract 64 positive-frequency magnitudes and map onto 54 visual spectrum bars
        val halfFft = FFT_SIZE / 2
        val currentBands = smoothedBands.copyOf()
        var lowBandEnergy = 0f

        for (b in 0 until bandCount) {
            // Slight logarithmic curve emphasizing bass & mid-range musical beats
            val normPos = b.toFloat() / (bandCount - 1).coerceAtLeast(1)
            val binFloat = (normPos * normPos * 0.65f + normPos * 0.35f) * (halfFft - 2) + 1f
            val binIdx = binFloat.toInt().coerceIn(1, halfFft - 1)

            val re = real[binIdx]
            val im = imag[binIdx]
            val mag = sqrt(re * re + im * im) / (FFT_SIZE / 4f)

            // Convert magnitude to perceptual dB-like normalized height [0.14, 1.0]
            val scaled = (log10(1f + mag * 18f) * 0.92f).coerceIn(0.14f, 1.0f)

            if (b < 10) {
                lowBandEnergy += scaled
            }

            // Fast attack (0.68), smooth decay (0.80) for snappy beat response
            val prev = currentBands[b]
            currentBands[b] = if (scaled > prev) {
                prev + (scaled - prev) * 0.68f
            } else {
                prev * 0.80f + scaled * 0.20f
            }.coerceIn(0.14f, 1.0f)
        }

        // Beat transient detection on low-frequency bass bins
        val avgLow = lowBandEnergy / 10f
        val rms = sqrt(bassSumSq / FFT_SIZE)
        val combinedBass = avgLow * 0.7f + rms * 1.4f
        movingBassEnergy = movingBassEnergy * 0.88f + combinedBass * 0.12f

        val rawBeat = if (combinedBass > movingBassEnergy * 1.12f && combinedBass > 0.22f) {
            ((combinedBass - movingBassEnergy) * 3.5f).coerceIn(0f, 1f)
        } else {
            0f
        }
        smoothedBeat = max(rawBeat, smoothedBeat * 0.78f)
        smoothedBands = currentBands

        onSpectrumFrameListener?.invoke(currentBands, smoothedBeat)
    }

    private fun computeFft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 0 until n) {
            if (i < j) {
                val tempRe = re[i]
                val tempIm = im[i]
                re[i] = re[j]
                im[i] = im[j]
                re[j] = tempRe
                im[j] = tempIm
            }
            var m = n shr 1
            while (m >= 1 && j >= m) {
                j -= m
                m = m shr 1
            }
            j += m
        }

        var step = 1
        while (step < n) {
            val jump = step shl 1
            val deltaAngle = -PI / step
            val wStepRe = cos(deltaAngle).toFloat()
            val wStepIm = sin(deltaAngle).toFloat()
            var wRe = 1f
            var wIm = 0f

            for (group in 0 until step) {
                var pair = group
                while (pair < n) {
                    val match = pair + step
                    val tRe = wRe * re[match] - wIm * im[match]
                    val tIm = wRe * im[match] + wIm * re[match]
                    re[match] = re[pair] - tRe
                    im[match] = im[pair] - tIm
                    re[pair] += tRe
                    im[pair] += tIm
                    pair += jump
                }
                val nextWRe = wRe * wStepRe - wIm * wStepIm
                wIm = wRe * wStepIm + wIm * wStepRe
                wRe = nextWRe
            }
            step = jump
        }
    }
}
