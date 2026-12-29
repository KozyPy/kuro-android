package com.kozy.kuro.ui.splash

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.kozy.kuro.R
import com.kozy.kuro.ui.main.MainActivity
import com.kozy.kuro.ui.widget.KuroLogoView

/** Brand intro: the Kuro mark draws itself, then hands off to MainActivity. */
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        val logo = findViewById<KuroLogoView>(R.id.splash_logo)
        val word = findViewById<TextView>(R.id.splash_word)
        val tag = findViewById<TextView>(R.id.splash_tag)
        val line = findViewById<View>(R.id.splash_line)

        word.translationY = dp(10)
        tag.translationY = dp(8)
        line.alpha = 0f

        logo.post {
            logo.playIntro(950L)
            word.animate().alpha(1f).translationY(0f).setStartDelay(220).setDuration(620).start()
            tag.animate().alpha(1f).translationY(0f).setStartDelay(520).setDuration(520).start()
            line.animate().alpha(1f).setStartDelay(650).setDuration(400).start()
        }

        Handler(Looper.getMainLooper()).postDelayed({
            if (!isFinishing) {
                startActivity(Intent(this, MainActivity::class.java))
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                finish()
            }
        }, 1550L)
    }

    private fun dp(v: Int): Float = v * resources.displayMetrics.density
}
