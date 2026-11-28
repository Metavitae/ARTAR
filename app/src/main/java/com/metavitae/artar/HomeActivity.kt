package com.metavitae.artar

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.metavitae.artar.Look.say

/** Home: the four games as calm tiles (step 1: only PONGAR plays, the rest say "Soon"), the Lab below. */
class HomeActivity : ComponentActivity() {
    private fun dp(v: Float) = Look.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Sfx.init()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.background = ShapeDrawable(RectShape()).apply {
            shaderFactory = object : ShapeDrawable.ShaderFactory() {
                override fun resize(w: Int, h: Int): Shader = RadialGradient(w / 2f, h * 0.35f, maxOf(w, h) * 0.8f, intArrayOf(0xFF0B1330.toInt(), Look.VOID), null, Shader.TileMode.CLAMP)
            }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20f), dp(48f), dp(20f), dp(28f)) }
        col.addView(Look.text(this, "KITHE · NL SERIES · " + BuildConfig.VERSION_NAME, 11f, Look.DIM).apply { letterSpacing = 0.24f; gravity = Gravity.CENTER })
        // founder, Nov 28: ART + AR: the last AR in cyan, so the name reads "art in AR" (.io quiet)
        val title = SpannableString("ARTAR.io").apply { setSpan(ForegroundColorSpan(Look.CYAN), 3, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); setSpan(ForegroundColorSpan(Look.DIM), 5, 8, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        col.addView(Look.text(this, title, 52f).apply { gravity = Gravity.CENTER; letterSpacing = 0.04f; setPadding(0, dp(6f), 0, dp(22f)) })

        val tiles = listOf(
            tile(Glyph.PADDLE, "PONGAR", Look.INK, say("1970s. Two paddles, one square ball. First to 11.", "Años 70. Dos paletas, una pelota cuadrada. Gana quien llega a 11."), true) { choose("pongar") },
            tile(Glyph.BRICKS, "BLOCK BREAKAR", Look.MAGENTA, say("1980s. Break the wall, keep the ball alive.", "Años 80. Rompe el muro, no dejes caer la pelota."), true) { choose("breakar") },
            tile(Glyph.STACK, "TETRAR", Look.CYAN, say("Falling shapes. Fill a row to clear it.", "Figuras que caen. Llena una fila para borrarla."), true) { choose("tetrar") },
            tile(Glyph.PIN, "PINGBAR", Look.AMBER, say("Pinball with two floors on the bar table.", "Pinball de dos pisos sobre la mesa del bar."), true) { choose("pingbar") })
        tiles.forEach { col.addView(it) }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(14f), 0, 0) }
        row.addView(Look.chip(this, "Lab") { startActivity(Intent(this, LabActivity::class.java)) })
        row.addView(View(this), LinearLayout.LayoutParams(dp(10f), 1))
        lateinit var mus: TextView
        fun musWord() = if (Music.isOn(this)) say("Music on", "Música sí") else say("Music off", "Música no")
        mus = Look.chip(this, musWord()) {
            Music.setOn(this, !Music.isOn(this)); mus.text = musWord().uppercase(java.util.Locale.ROOT)
            if (Music.isOn(this)) Music.play(this, R.raw.music_home, true, 0.55f)
        }
        row.addView(mus)
        lateinit var opn: TextView
        fun opnWord() = if (IntroActivity.isOn(this)) say("Opening on", "Intro sí") else say("Opening off", "Intro no")
        opn = Look.chip(this, opnWord()) { IntroActivity.setOn(this, !IntroActivity.isOn(this)); opn.text = opnWord().uppercase(java.util.Locale.ROOT) }
        col.addView(row)
        // the opening's switch on its own line (three chips side by side do not fit a narrow phone)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(10f), 0, 0) }
        row2.addView(opn)
        col.addView(row2)
        col.addView(Look.text(this, say("Fun points only. Nothing to buy, nothing to win.", "Solo puntos por diversión. Nada que comprar, nada que ganar."), 12f, Look.DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(18f), 0, 0) })
        scroll.addView(col, FrameLayout.LayoutParams(-1, -2))
        val root = FrameLayout(this); root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        // the screen blows in: the title, then each game in turn
        val gust = Gust.on(root)
        homeRoot = root; homeGust = gust
        gust.reveal(col.getChildAt(1), intArrayOf(Look.INK, Look.CYAN), 80)
        tiles.forEachIndexed { i, t -> gust.reveal(t, intArrayOf(intArrayOf(Look.INK, Look.MAGENTA, Look.CYAN, Look.AMBER)[i], Look.INK), 300L + i * 160L) }
        gust.reveal(row, intArrayOf(Look.DIM, Look.INK), 1000)
    }

    override fun onResume() { super.onResume(); Music.play(this, R.raw.music_home, true, 0.55f) }
    override fun onPause() { super.onPause(); Music.stop() }

    /** PONGAR: against the machine, or two phones (founder: "two phones plus playing the machine alone") */
    private var card: View? = null
    private lateinit var homeRoot: FrameLayout
    private lateinit var homeGust: Gust
    private fun choose(id: String) {
        val root = homeRoot
        val dim = FrameLayout(this).apply { setBackgroundColor(0xCC04050D.toInt()); isClickable = true; setOnClickListener { close() } }
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Look.box(this@HomeActivity, Look.PANEL, Look.LINE, 3f); isClickable = true
            setPadding(dp(22f), dp(20f), dp(22f), dp(20f))
        }
        p.addView(Look.text(this, TableGame.name(id), 34f, Look.INK, digits = true))
        p.addView(Look.text(this, say("Who do you play?", "¿Contra quién juegas?"), 13f, Look.DIM).apply { setPadding(0, 0, 0, dp(14f)) })
        fun opt(label: String, strong: Boolean, go: () -> Unit) = p.addView(Look.chip(this, label, strong) { close(); go() }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })
        opt(if (id == "pongar") say("Against the machine", "Contra la máquina") else say("Play alone", "Jugar solo"), true) { play(id) }
        opt(say("Host: play a friend", "Anfitrión: juega con un amigo"), false) { startActivity(Intent(this, ArenaActivity::class.java).putExtra("game", id).putExtra("host", true)) }
        opt(say("Join a friend (scan their code)", "Unirse a un amigo (escanea su código)"), false) { startActivity(Intent(this, ScanActivity::class.java)) }
        p.addView(Look.text(this, when (id) { "pongar" -> say("Two phones: same Wi-Fi, close by. Each lays its field on the same table, at opposite ends.", "Dos teléfonos: misma Wi-Fi, cerca. Cada uno pone su campo en la misma mesa, en lados opuestos.")
            "pingbar" -> say("Two phones: same Wi-Fi, close by. Taking turns, one ball each; the other phone watches the table.", "Dos teléfonos: misma Wi-Fi, cerca. Por turnos, una pelota cada uno; el otro teléfono mira la mesa.")
            else -> say("Two phones: same Wi-Fi, close by. A race: you see your friend's field beside yours.", "Dos teléfonos: misma Wi-Fi, cerca. Una carrera: ves el campo de tu amigo junto al tuyo.") }, 12f, Look.DIM).apply { setLineSpacing(0f, 1.2f) })
        dim.addView(p, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(24f); rightMargin = dp(24f) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        card = dim
        homeGust.bringToFront(); homeGust.reveal(p, intArrayOf(Look.INK, Look.CYAN), 0)
    }
    private fun close() { card?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }; card = null }
    @Deprecated("Back closes the card first")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (card != null) close() else super.onBackPressed() }

    private fun play(id: String) = startActivity(Intent(this, ArenaActivity::class.java).putExtra("game", id))

    private fun tile(g: Glyph, name: String, color: Int, about: String, live: Boolean, onTap: () -> Unit): View {
        val t = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = Look.box(this@HomeActivity, 0xBF0A1022.toInt(), (color and 0x00FFFFFF) or (if (live) 0x8C000000.toInt() else 0x40000000), 3f)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f)); isClickable = true
            setOnClickListener { Sfx.tick(); onTap() }
            alpha = if (live) 1f else 0.6f
        }
        t.addView(GlyphView(this, g, color), LinearLayout.LayoutParams(dp(56f), dp(56f)))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, 0, 0) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Look.text(this, name, 30f, color, digits = true).apply { includeFontPadding = false })
        if (!live) head.addView(Look.text(this, say("SOON", "PRONTO"), 10f, Look.DIM).apply {
            letterSpacing = 0.2f; background = Look.box(this@HomeActivity, 0, Look.LINE, 2f); setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10f) })
        words.addView(head)
        words.addView(Look.text(this, about, 13f, Look.DIM).apply { setLineSpacing(0f, 1.2f) })
        t.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        return FrameLayout(this).apply { addView(t); setPadding(0, 0, 0, dp(12f)) }.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { width = -1 } }
    }

    enum class Glyph { PADDLE, BRICKS, STACK, PIN }

    /** A small flat drawing of each game's pieces (calm: no glow on the menu). */
    class GlyphView(c: Context, private val g: Glyph, private val color: Int) : View(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(cv: Canvas) {
            val u = width / 14f
            p.color = color; p.style = Paint.Style.FILL
            fun r(x: Float, y: Float, w: Float, h: Float) = cv.drawRect(x * u, y * u, (x + w) * u, (y + h) * u, p)
            when (g) {
                Glyph.PADDLE -> { r(3f, 1.5f, 5f, 1f); r(6f, 11.5f, 5f, 1f); r(7f, 6.5f, 1.2f, 1.2f); p.alpha = 90; for (i in 0..6) r(i * 2f + 0.3f, 7f, 1f, 0.3f); p.alpha = 255 }
                Glyph.BRICKS -> { for (row in 0..2) for (k in 0..3) { p.alpha = 255 - row * 60; r(0.5f + k * 3.3f, 1.5f + row * 1.8f, 2.8f, 1.2f) }; p.alpha = 255; r(5f, 11.5f, 4f, 1f); r(8f, 8f, 1.1f, 1.1f) }
                Glyph.STACK -> { r(5f, 1.5f, 2f, 2f); r(7f, 1.5f, 2f, 2f); r(7f, 3.5f, 2f, 2f); p.alpha = 150; r(1f, 10.5f, 2f, 2f); r(3f, 10.5f, 2f, 2f); r(5f, 10.5f, 2f, 2f); r(9f, 10.5f, 2f, 2f); r(11f, 10.5f, 2f, 2f); r(11f, 8.5f, 2f, 2f); p.alpha = 255 }
                Glyph.PIN -> {
                    p.style = Paint.Style.STROKE; p.strokeWidth = u * 0.7f; cv.drawRect(1.5f * u, 1f * u, 12.5f * u, 13f * u, p)
                    p.style = Paint.Style.FILL; cv.drawCircle(5f * u, 4.5f * u, 1.1f * u, p); cv.drawCircle(9f * u, 4.5f * u, 1.1f * u, p); cv.drawCircle(7f * u, 7f * u, 1.1f * u, p)
                    p.strokeWidth = u * 0.9f; p.style = Paint.Style.STROKE; cv.drawLine(3.5f * u, 10.5f * u, 6f * u, 11.5f * u, p); cv.drawLine(10.5f * u, 10.5f * u, 8f * u, 11.5f * u, p)
                }
            }
        }
    }
}
