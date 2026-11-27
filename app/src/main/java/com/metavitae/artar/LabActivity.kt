package com.metavitae.artar

import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import com.google.ar.core.ArCoreApk
import com.metavitae.artar.engine.Checks

/** The Lab: the same rules checks the computer runs before every build, on this phone; the phone's camera mode; the diary. */
class LabActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val dp = { v: Float -> Look.dp(this, v) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20f), dp(36f), dp(20f), dp(28f)) }
        col.addView(Look.text(this, "LAB", 40f, Look.INK, digits = true))
        col.addView(Look.text(this, "ARTAR.io ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${Build.MODEL}", 12f, Look.DIM))
        val ar = runCatching { ArCoreApk.getInstance().checkAvailability(this) }.getOrNull()
        col.addView(Look.text(this, "Google AR: $ar → " + if (ar == ArCoreApk.Availability.SUPPORTED_INSTALLED) "the field is pinned to the real table" else "tap-to-place over the camera", 13f, Look.CYAN).apply { setPadding(0, dp(8f), 0, dp(18f)) })

        val res = Checks.all()
        col.addView(Look.text(this, "RULES, ALL FOUR GAMES · ${res.count { it.ok }}/${res.size} PASS", 13f, Look.DIM).apply { letterSpacing = 0.16f; setPadding(0, 0, 0, dp(8f)) })
        for (r in res) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(8f)) }
            row.addView(Look.text(this, if (r.ok) "PASS" else "FAIL", 20f, if (r.ok) Look.CYAN else Look.MAGENTA, digits = true), LinearLayout.LayoutParams(dp(54f), -2))
            val w = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            w.addView(Look.text(this, r.name, 15f)); w.addView(Look.text(this, r.detail, 12f, Look.DIM))
            row.addView(w, LinearLayout.LayoutParams(0, -2, 1f))
            col.addView(row)
        }
        for (id in TableGame.ALL) {
            col.addView(Look.text(this, "DIARY · ${TableGame.name(id)} (newest last)", 13f, Look.DIM).apply { letterSpacing = 0.16f; setPadding(0, dp(18f), 0, dp(8f)) })
            val lines = Diary.tail(this, id, 25)
            col.addView(Look.text(this, if (lines.isEmpty()) "Nothing yet." else lines.joinToString("\n"), 11f, Look.INK).apply { typeface = android.graphics.Typeface.MONOSPACE })
        }
        col.addView(Look.chip(this, "Back") { finish() }.apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(20f) })
        setContentView(ScrollView(this).apply { setBackgroundColor(Look.VOID); addView(col) })
    }
}
