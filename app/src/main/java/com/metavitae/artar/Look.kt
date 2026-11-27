package com.metavitae.artar

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import java.util.Locale

/**
 * The calm side of ARTAR.io: menus, buttons, scores. Same colours as the game pieces, never a glow.
 * Colours and fonts follow Chat's browser prototype 0.3 (VT323 digits, Chakra Petch words).
 */
object Look {
    const val VOID = 0xFF04050D.toInt()
    const val INK = 0xFFF4F7FF.toInt()
    const val CYAN = 0xFF3FF4FF.toInt()
    const val AMBER = 0xFFFF9330.toInt()
    const val MAGENTA = 0xFFFF3FB4.toInt()
    const val DIM = 0xFF7D8DB0.toInt()
    const val LINE = 0xFF1A2B4A.toInt()
    const val PANEL = 0xE60A1022.toInt()

    val es: Boolean get() = Locale.getDefault().language == "es"
    fun say(en: String, es: String) = if (this.es) es else en

    fun dp(c: Context, v: Float): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()
    private var ui: Typeface? = null; private var dig: Typeface? = null
    fun ui(c: Context): Typeface = ui ?: (runCatching { c.resources.getFont(R.font.chakra_petch) }.getOrNull() ?: Typeface.DEFAULT_BOLD).also { ui = it }
    fun digits(c: Context): Typeface = dig ?: (runCatching { c.resources.getFont(R.font.vt323) }.getOrNull() ?: Typeface.MONOSPACE).also { dig = it }

    fun text(c: Context, s: CharSequence, sp: Float, color: Int = INK, digits: Boolean = false) = TextView(c).apply {
        text = s; textSize = sp; setTextColor(color); typeface = if (digits) digits(c) else ui(c)
    }

    fun box(c: Context, fill: Int, stroke: Int, radiusDp: Float = 3f) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(c, radiusDp).toFloat(); setStroke(dp(c, 1f).coerceAtLeast(1), stroke)
    }

    /** A flat chip button: uppercase, letter-spaced, thin border. strong = the main action (ink border). */
    fun chip(c: Context, label: String, strong: Boolean = false, onTap: () -> Unit) = TextView(c).apply {
        text = label.uppercase(Locale.ROOT); textSize = 13f; letterSpacing = 0.14f; typeface = ui(c); gravity = Gravity.CENTER
        setTextColor(if (strong) INK else DIM)
        background = box(c, 0x99040510.toInt(), if (strong) INK else LINE, 2f)
        val h = dp(c, 14f); val v = dp(c, 11f); setPadding(h, v, h, v)
        minHeight = dp(c, 48f); minWidth = dp(c, 48f)
        isClickable = true; setOnClickListener { Sfx.tick(); onTap() }
    }
}
