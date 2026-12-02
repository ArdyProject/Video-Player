package com.example.videoplayer

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.view.animation.OvershootInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnEnd
import com.example.videoplayer.databinding.ActivitySplashBinding

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private var loadingAnimator: ValueAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)

        startEntranceAndSpectrumLoading()
    }

    private fun startEntranceAndSpectrumLoading() {
        // Animate App Icon entrance
        binding.cardAppIcon.scaleX = 0.72f
        binding.cardAppIcon.scaleY = 0.72f
        binding.cardAppIcon.alpha = 0f
        binding.cardAppIcon.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(650L)
            .setInterpolator(OvershootInterpolator(1.3f))
            .start()

        // Configure live animated Spectrum Loading Effect
        binding.splashSpectrumView.setSeedKey("cineplay_splash_spectrum_2026")
        binding.splashSpectrumView.setLivePlaying(true)

        loadingAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1900L
            addUpdateListener { anim ->
                val progress = anim.animatedValue as Float
                val pct = (progress * 100).toInt()
                binding.splashSpectrumView.setProgress(progress)

                // Subtle icon beat pulse synchronized with loading progress
                val pulse = 1.0f + 0.035f * kotlin.math.sin(progress * Math.PI * 6).toFloat()
                binding.cardAppIcon.scaleX = pulse
                binding.cardAppIcon.scaleY = pulse

                binding.tvLoadingStatus.text = when {
                    pct < 35 -> "Memuat modul pemutar video... $pct%"
                    pct < 75 -> "Menginisialisasi FFT audio spektrum... $pct%"
                    pct < 100 -> "Menyiapkan pustaka media lokal... $pct%"
                    else -> "Siap diputar! 100%"
                }
            }
            doOnEnd {
                binding.splashSpectrumView.setLivePlaying(false)
                navigateToDashboard()
            }
            start()
        }
    }

    private fun navigateToDashboard() {
        if (isFinishing) return
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_SHOW_DEV_POPUP, true)
        }
        startActivity(intent)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onDestroy() {
        loadingAnimator?.cancel()
        super.onDestroy()
    }
}
