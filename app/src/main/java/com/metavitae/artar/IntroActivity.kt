package com.metavitae.artar

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * "Kithe presents ARTAR.io" (Chat's opening v2, the games chain, about 21 s), at every open of the app, before Home.
 * The picture is Chat's page (assets/intro, its drawing code unchanged) in a WebView, the way Classic Casino plays its
 * opening. The page is silent: the app plays the soundtrack, res/raw/intro_band.ogg, an original fast three-chord punk
 * tune made by CC from real recorded CC0 instruments (FreePats electric guitar and bass, Sonic Pi drums, VSCO-2-CE strings,
 * harp and stick click; list in the CC/Log). One tap skips. "Opening on / off" on Home (on by default, remembered).
 * Android "Remove animations" or the phone on silent: no opening sound / no opening.
 */
class IntroActivity : Activity() {
    private var web: WebView? = null
    private var mp: MediaPlayer? = null
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var finished = false

    companion object {
        fun isOn(a: Activity) = a.getSharedPreferences("artar", MODE_PRIVATE).getBoolean("opening", true)
        fun setOn(a: Activity, on: Boolean) = a.getSharedPreferences("artar", MODE_PRIVATE).edit().putBoolean("opening", on).apply()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val born = android.os.SystemClock.uptimeMillis()
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            // Android 12+: the start-up screen's striped A plays one full rally (6 x 120 ms) before anything else
            val content = findViewById<View>(android.R.id.content)
            content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (android.os.SystemClock.uptimeMillis() - born < 720) return false
                    content.viewTreeObserver.removeOnPreDrawListener(this); return true
                }
            })
        }
        val calm = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        if (!isOn(this) || calm) { home(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val w = WebView(this)
        w.setBackgroundColor(Color.BLACK)
        w.settings.javaScriptEnabled = true
        w.settings.allowFileAccess = true
        w.addJavascriptInterface(object {
            @JavascriptInterface fun started() { ui.post { music() } }
            @JavascriptInterface fun done() { ui.post { home() } }
            @JavascriptInterface fun skip() { ui.post { fadeHome() } }
        }, "Android")
        setContentView(w); web = w
        w.loadUrl("file:///android_asset/intro/intro.html")
        ui.postDelayed({ home() }, 26_000)   // never stuck on the opening
    }

    private fun music() {
        if (finished || mp != null) return
        val quiet = !Music.isOn(this) || getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (quiet) return
        mp = runCatching { MediaPlayer.create(this, R.raw.intro_band, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(), 0) }.getOrNull()
        mp?.setVolume(0.9f, 0.9f); runCatching { mp?.start() }
    }

    /** a tap: picture and sound fade out in 0.3 s */
    private fun fadeHome() {
        if (finished) return
        val p = mp
        if (p != null) for (i in 1..6) ui.postDelayed({ runCatching { val v = 0.9f * (1f - i / 6f); p.setVolume(v, v) } }, i * 50L)
        web?.animate()?.alpha(0f)?.setDuration(300)?.start()
        ui.postDelayed({ home() }, 320)
    }

    private fun home() {
        if (finished) return
        finished = true
        ui.removeCallbacksAndMessages(null)
        mp?.let { runCatching { it.stop() }; it.release() }; mp = null
        startActivity(Intent(this, HomeActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    @Deprecated("Back skips the opening")
    @Suppress("DEPRECATION")
    override fun onBackPressed() = fadeHome()
    override fun onPause() { super.onPause(); if (!isFinishing) mp?.pause() }
    override fun onResume() { super.onResume(); if (!finished) mp?.start() }
    override fun onDestroy() { super.onDestroy(); mp?.release(); mp = null; web?.destroy() }
}
