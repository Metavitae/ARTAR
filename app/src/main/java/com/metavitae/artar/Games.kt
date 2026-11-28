package com.metavitae.artar

import android.graphics.Color
import com.metavitae.artar.Look.say
import com.metavitae.artar.engine.Breakar
import com.metavitae.artar.engine.Pingbar
import com.metavitae.artar.engine.Pongar
import com.metavitae.artar.engine.Tetrar
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Bright piece colours (founder, Nov 27: brighter). The calm screen parts keep Look's quieter set. */
object Neon {
    const val CYAN = 0x00F6FF; const val MAGENTA = 0xFF2BD6; const val AMBER = 0xFFB020; const val LIME = 0x7DFF4A
    const val WHITE = 0xFFFFFF; const val SILVER = 0xE8F0FF; const val EDGE = 0x3A5A90; const val DARK = 0x04050D
    fun hsv(h: Float, s: Float = 1f, v: Float = 1f) = Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s, v)) and 0xFFFFFF
}

/** What the Stage needs from the table, for a game's controls. */
interface Screen {
    val w: Int; val h: Int; val density: Float
    /** field point -> pixels, null when behind the phone */
    fun project(x: Float, h: Float, y: Float): FloatArray?
}

/**
 * One game on the table: its rules (engine/), its 3D look, its controls, its score screen of pixel cubes.
 * All four lie on the same 360 x 640 field footprint; "field size" = that 640 side in metres.
 */
abstract class TableGame(val id: String) {
    companion object {
        const val DOWN = 0; const val MOVE = 1; const val UP = 2
        fun make(id: String, best: Int): TableGame = when (id) {
            "breakar" -> BreakarGame(best); "tetrar" -> TetrarGame(best); "pingbar" -> PingbarGame(best); else -> PongarGame()
        }
        val ALL = listOf("pongar", "breakar", "tetrar", "pingbar")
        fun name(id: String) = when (id) { "breakar" -> "BLOCK BREAKAR"; "tetrar" -> "TETRAR"; "pingbar" -> "PINGBAR"; else -> "PONGAR" }
        fun defaultSize(id: String) = when (id) { "tetrar" -> 0.5f; "pingbar" -> 0.7f; else -> 0.6f }
    }
    lateinit var screen: Screen
    var board = Voxels(6)
    /** footprint of the dark plate (and the preview while placing): centre and half sizes */
    open val plate = floatArrayOf(180f, 320f, 192f, 332f)
    /** the far end raised by this many degrees (pinball) */
    open val tilt = 0f
    abstract val over: Boolean
    abstract val won: Boolean
    /** the number kept as the best, or -1 when the game has no single score */
    open val score: Int get() = -1
    /** two fingers may resize now (pinball: only while the ball waits in the lane, both thumbs are flippers) */
    open val pinchOk: Boolean get() = true
    /** two phones: the card's subtitle (null = the solo one) */
    open val duoSub: String? get() = null
    /** what the POCO's view must show: the plate, or (races) both fields */
    open val fitPlate: FloatArray get() = plate
    /** races: draws [block] on the friend's field, at half size beside this one */
    protected fun besideHalf(block: () -> Unit) {
        val saved = Gfx.base.copyOf()
        android.opengl.Matrix.translateM(Gfx.base, 0, 380f, 0f, 160f); android.opengl.Matrix.scaleM(Gfx.base, 0, 0.5f, 0.5f, 0.5f)
        try { block() } finally { System.arraycopy(saved, 0, Gfx.base, 0, 16) }
    }
    protected fun waitPrompt(d: DuoLink, linked: Boolean): String? = when {
        d.host && !linked -> say("Waiting for your friend.\nTap 👥 and let them scan the code.", "Esperando a tu amigo.\nToca 👥 y deja que escanee el código.")
        !d.host && !linked -> say("Looking for your friend's table…\nSame Wi-Fi, close by.", "Buscando la mesa de tu amigo…\nMisma Wi-Fi, cerca.")
        !d.heard() -> say("Your friend's phone is not heard.\nStay on the same Wi-Fi.", "No se oye el teléfono de tu amigo.\nQuédense en la misma Wi-Fi.")
        else -> null
    }
    /** how tall the game stands (field units), so the POCO's view can fit all of it on the screen */
    open val tall: Float get() = 130f
    /** two phones: the host's game wants a new match (the friend asked) */
    open val wantsNew: Boolean get() = false
    /** "Play again" was tapped on this phone */
    open fun again() {}
    /** a short hint for the calm hint line, or null */
    open fun prompt(): String? = null
    abstract fun step(dt: Float, now: Long)
    /** f = the touch on the table in field units (x, y), or null */
    abstract fun touch(kind: Int, pid: Int, f: FloatArray?, sx: Float, sy: Float, now: Long)
    abstract fun draw(now: Long)
    abstract fun sounds(): List<String>
    abstract fun overTitle(): String
    abstract fun overSub(): String
    abstract fun diaryLine(): String
    abstract val helpSub: String
    abstract val helpSteps: List<String>

    protected fun dp(v: Float) = v * screen.density

    /** The calm plate and a low 3D rail around the field. */
    protected fun field(rail: Int = Neon.EDGE) {
        Gfx.modeFlat()
        Gfx.plate(plate[0], plate[1], plate[2], plate[3], Neon.DARK, 0.84f)
    }
    protected fun rails(x0: Float, y0: Float, x1: Float, y1: Float, rgb: Int, e: Float = 0.12f) {
        Gfx.bar(x0, y0, x1, y0, 4f, 0f, 5f, rgb, e); Gfx.bar(x0, y1, x1, y1, 4f, 0f, 5f, rgb, e)
        Gfx.bar(x0, y0, x0, y1, 4f, 0f, 5f, rgb, e); Gfx.bar(x1, y0, x1, y1, 4f, 0f, 5f, rgb, e)
    }
    /** A calm dark screen standing at field row y, behind a score. */
    protected fun screenBack(cx: Float, ch: Float, y: Float, hx: Float, hh: Float, frame: Int) {
        Gfx.modeLight()
        Gfx.wallPlate(cx, ch, y - 3f, hx, hh, Neon.DARK, 0.78f)
        Gfx.modeSolid()
        Gfx.bar(cx - hx, y - 3f, cx + hx, y - 3f, 4f, ch - hh - 3f, 3f, frame, 0.5f)
        Gfx.bar(cx - hx, y - 3f, cx + hx, y - 3f, 4f, ch + hh - 3f, 3f, frame, 0.5f)
        Gfx.box(cx - hx, ch, y - 3f, 2.5f, hh + 3f, 2.5f, frame, 0.5f)
        Gfx.box(cx + hx, ch, y - 3f, 2.5f, hh + 3f, 2.5f, frame, 0.5f)
    }
    protected fun pad(n: Int, d: Int) = n.toString().padStart(d, '0')

    // ------------------------------------------------ sparks (0.3.0 "more brilliance"): a flash and flying light cubes where something is hit
    private class Burst(val x: Float, val y: Float, val h: Float, val rgb: Int, val t0: Long, val big: Boolean)
    private val bursts = ArrayList<Burst>()
    protected var lastNow = 0L
    protected fun burst(x: Float, y: Float, rgb: Int, big: Boolean = false, h: Float = 6f) {
        if (bursts.size > 24) bursts.removeAt(0)
        bursts.add(Burst(x, y, h, rgb, lastNow, big))
    }
    fun drawFx(now: Long) {
        if (bursts.isEmpty()) return
        Gfx.modeLight()
        val it = bursts.iterator()
        while (it.hasNext()) {
            val b = it.next(); val dur = if (b.big) 700f else 380f
            val k = (now - b.t0) / dur
            if (k >= 1f || k < 0f) { it.remove(); continue }
            val fade = (1f - k) * (1f - k); val reach = (if (b.big) 70f else 30f) * (1f - (1f - k) * (1f - k))
            Gfx.glow(b.x, b.y, 3f + reach * 0.15f, 3f + reach * 0.15f, 10f + reach, b.rgb, 0.9f * fade, 0.6f)
            val n = if (b.big) 10 else 6
            for (i in 0 until n) {
                val a = (i * 6.2832f / n) + b.t0 % 7
                Gfx.box(b.x + kotlin.math.cos(a) * reach, b.h + reach * 0.25f * (1f - k), b.y + kotlin.math.sin(a) * reach, 2.6f, 2.6f, 2.6f, b.rgb, 1f, fade)
            }
        }
    }
}

// ======================================================================== PONGAR
class PongarGame : TableGame("pongar") {
    private val g = Pongar()
    private val ballT = FloatArray(24); private var ballN = 0; private var head = 0; private var lastT = 0L
    private val padT = FloatArray(6); private var padN = 0
    private var started = false
    private var aimX = Float.NaN
    /** two phones (null = against the machine); host = this phone runs the match */
    private val duo = Duo.now
    private var lastSend = 0L
    private var pushed = 0
    init { duo?.againAsked = false }
    override val over get() = g.over
    override val won get() = g.youWon
    override val tall = 120f
    override val wantsNew get() = duo != null && duo.host && duo.againAsked && g.over
    override val duoSub get() = say("1970s · you against your friend · first to 11", "Años 70 · tú contra tu amigo · gana quien llega a 11")
    override val helpSub get() = if (duo == null) say("1970s · you against the machine · first to 11", "Años 70 · tú contra la máquina · gana quien llega a 11")
        else say("1970s · you against your friend · first to 11", "Años 70 · tú contra tu amigo · gana quien llega a 11")
    override val helpSteps get() = listOfNotNull(say("Drag one finger left and right: your paddle is the near one (cyan).", "Arrastra un dedo a los lados: tu paleta es la cercana (cian)."),
        if (duo != null) say("Two phones: each lays the field on the same table, at opposite ends. The friend's paddle is the far one (magenta).", "Dos teléfonos: cada uno pone el campo en la misma mesa, en lados opuestos. La paleta del amigo es la lejana (magenta).") else null)
    override fun prompt(): String? {
        val d = duo ?: return null
        return when {
            d.host && !d.everHeard() -> say("Waiting for your friend.\nTap 👥 and let them scan the code.", "Esperando a tu amigo.\nToca 👥 y deja que escanee el código.")
            !d.host && !d.everHeard() -> say("Looking for your friend's table…\nSame Wi-Fi, close by.", "Buscando la mesa de tu amigo…\nMisma Wi-Fi, cerca.")
            !d.heard() && !g.over -> say("Your friend's phone is not heard.\nStay on the same Wi-Fi.", "No se oye el teléfono de tu amigo.\nQuédense en la misma Wi-Fi.")
            else -> null
        }
    }
    override fun step(dt: Float, now: Long) {
        if (!started) { started = true; board.gust(0, now); board.gust(1, now); board.gust(2, now) }
        lastNow = now
        // the paddle glides to the finger (hand shake no longer makes it jitter)
        if (!aimX.isNaN()) g.setYou(g.youX + (aimX - g.youX) * (dt * 28f).coerceAtMost(1f))
        val d = duo
        when {
            d == null -> g.step(dt)
            d.host -> {
                // both paddles from the same moment: the friend's newest place, then one step of rules
                if (d.heard()) { g.setCpu(g.cpuX + (d.friendX - g.cpuX) * (dt * 28f).coerceAtMost(1f)); g.step(dt, machine = false) }
                while (pushed < g.events.size) d.hostEvent(g.events[pushed++])
                if (now - lastSend >= 33) { lastSend = now; d.sendState(g.bx, g.by, g.vx, g.vy, g.youX, g.cpuX, g.you, g.cpu, g.wait, g.over, g.rally) }
            }
            else -> {
                val s = d.state; d.state = null
                val mine = g.youX
                if (s != null) {
                    // the host's match, turned round: its far end is my near end
                    g.show(360f - s[0], 640f - s[1], -s[2], -s[3], mine, 360f - s[4], s[7].toInt(), s[6].toInt(), s[8], s[9] > 0.5f, s[10].toInt())
                } else g.coast(dt)
                g.setYou(mine)
                while (true) {
                    val e = d.events.poll() ?: break
                    g.events.add(when (e) { Pongar.HIT_YOU -> Pongar.HIT_CPU; Pongar.HIT_CPU -> Pongar.HIT_YOU; Pongar.POINT_YOU -> Pongar.POINT_CPU
                        Pongar.POINT_CPU -> Pongar.POINT_YOU; Pongar.WON -> Pongar.LOST; Pongar.LOST -> Pongar.WON; else -> e })
                }
                if (now - lastSend >= 33) { lastSend = now; d.sendPaddle(360f - g.youX) }
            }
        }
        if (now - lastT >= 15) {
            lastT = now
            if (g.wait <= 0f) { ballT[head * 2] = g.bx; ballT[head * 2 + 1] = g.by; head = (head + 1) % 12; ballN = (ballN + 1).coerceAtMost(12) } else ballN = 0
            padT[4] = padT[2]; padT[2] = padT[0]; padT[0] = g.youX; padN = (padN + 1).coerceAtMost(3)
        }
        board.set(0, "${g.you}", now); board.set(1, ":", now); board.set(2, "${g.cpu}", now)
    }
    /** the friend's phone: "Play again" asks the host */
    override fun again() { duo?.let { if (!it.host) it.sendAgain() } }
    override fun touch(kind: Int, pid: Int, f: FloatArray?, sx: Float, sy: Float, now: Long) { if (kind != UP && f != null) aimX = f[0] }
    override fun sounds(): List<String> = g.events.map {
        when (it) { Pongar.HIT_YOU -> burst(g.bx, g.by, Neon.CYAN); Pongar.HIT_CPU -> burst(g.bx, g.by, Neon.MAGENTA); Pongar.WALL -> burst(g.bx, g.by, Neon.WHITE)
            Pongar.POINT_YOU -> burst(180f, 40f, Neon.CYAN, true); Pongar.POINT_CPU -> burst(180f, 600f, Neon.MAGENTA, true) }
        when (it) { Pongar.WALL -> "wall"; Pongar.HIT_YOU -> "you"; Pongar.HIT_CPU -> "cpu"; Pongar.POINT_YOU -> "point"; Pongar.POINT_CPU -> "miss"; Pongar.WON -> "win"; else -> "lose" }
    }.also { g.events.clear(); pushed = 0 }
    override fun overTitle() = if (g.youWon) say("YOU WIN", "GANASTE") else if (duo != null) say("FRIEND WINS", "GANA TU AMIGO") else say("MACHINE WINS", "GANA LA MÁQUINA")
    override fun overSub() = "${g.you} – ${g.cpu} · " + say("longest rally ", "peloteo más largo ") + g.longest +
        if (duo != null && !duo.host) say("\nThe host's \"Play again\" starts the next match.", "\nEl \"Otra vez\" del anfitrión empieza la siguiente.") else ""
    override fun diaryLine(): String {
        val who = if (duo == null) "machine" else "friend"
        return (if (duo == null) "match" else "two-phone match (" + (if (duo.host) "host" else "friend's phone") + ")") +
            ": you ${g.you}, $who ${g.cpu} (" + (if (g.youWon) "you win" else "$who wins") + "), longest rally ${g.longest}"
    }

    override fun draw(now: Long) {
        field()
        // light on the table under the pieces
        Gfx.glow(g.youX, Pongar.YOU_Y, 32f, 5f, 22f, Neon.CYAN, 0.55f)
        Gfx.glow(g.cpuX, Pongar.CPU_Y, 32f, 5f, 22f, Neon.MAGENTA, 0.55f)
        for (x in 4 until 360 step 20) Gfx.glow(x + 5f, 320f, 5f, 2f, 8f, Neon.WHITE, 0.45f)
        for (i in 1 until ballN) {
            val idx = ((head - 1 - i) % 12 + 12) % 12; val k = 1f - i / 12f
            Gfx.glow(ballT[idx * 2], ballT[idx * 2 + 1], 4f * k + 1f, 4f * k + 1f, 10f, Neon.WHITE, 0.5f * k * k)
        }
        val blink = g.wait > 0f && ((g.wait * 6f).toInt() % 2 == 0)
        if (!blink && !g.over) Gfx.glow(g.bx, g.by, 5f, 5f, 20f, Neon.WHITE, 0.6f)
        Gfx.modeSolid()
        rails(0f, 0f, 360f, 640f, Neon.EDGE)
        for (x in 4 until 360 step 20) Gfx.box(x + 5f, 2f, 320f, 5f, 2f, 2f, Neon.WHITE, 0.45f)
        Gfx.box(g.youX, 7f, Pongar.YOU_Y, 32f, 7f, 5f, Neon.CYAN, 0.6f)
        Gfx.box(g.cpuX, 7f, Pongar.CPU_Y, 32f, 7f, 5f, Neon.MAGENTA, 0.6f)
        if (!blink && !g.over) Gfx.box(g.bx, 9f, g.by, 5f, 5f, 5f, Neon.WHITE, 0.9f)
        // the score screen stands behind the far end
        screenBack(180f, 70f, -34f, 120f, 42f, Neon.EDGE)
        Gfx.modeSolid()
        board.draw(0, now, 150f, 70f, -32f, 7f, Neon.CYAN, align = 1)
        board.draw(1, now, 180f, 70f, -32f, 7f, Neon.WHITE)
        board.draw(2, now, 210f, 70f, -32f, 7f, Neon.MAGENTA, align = -1)
        // afterglow: older ball cubes fade out
        Gfx.modeLight()
        for (i in 1 until ballN) {
            val idx = ((head - 1 - i) % 12 + 12) % 12; val k = 1f - i / 12f
            Gfx.box(ballT[idx * 2], 9f, ballT[idx * 2 + 1], 5f * k, 5f * k, 5f * k, Neon.WHITE, 0.8f, 0.45f * k * k)
        }
        for (i in 1 until padN) Gfx.box(padT[i * 2], 7f, Pongar.YOU_Y, 32f, 7f, 5f, Neon.CYAN, 0.5f, 0.18f / i)
    }
}

// ======================================================================== two phones: races and turns
/**
 * BLOCK BREAKAR and TETRAR as side-by-side RACES on one table (founder approved, Nov 27): both phones get the same wall /
 * the same pieces in the same order (one seed from the host); each sees the friend's field at half size beside its own.
 * Rule (CC's, logged): first to the goal wins (BLOCK BREAKAR: clear the wall; TETRAR: 10 lines); losing the last ball or
 * stacking out loses. The host decides and tells the friend's phone, so both always show the same winner.
 * Messages: G|seed (host), T|playing|score|done|field (both, 15 a second), W|h or f (host: who won), R (friend: again).
 */
class Race(val duo: DuoLink) {
    var seed = if (duo.host) (java.security.SecureRandom().nextLong() and 0x7FFFFFFFFFFFL) or 1L else 0L
    var playing = false; private set
    var friendPlaying = false; private set
    var friendState: String? = null; private set
    var friendScore = 0; private set
    private var friendDone = 0
    /** 0 still racing, 1 I won, 2 my friend won */
    var result = 0; private set
    private var lastSend = 0L
    init { duo.againAsked = false }
    /** reads the friend's lines and talks back; true when this (friend's) phone just got a new seed: start a new field */
    fun pump(now: Long, myScore: Int, myDone: Int, mine: () -> String): Boolean {
        var fresh = false
        while (true) {
            val m = duo.inbox.poll() ?: break
            val p = m.split('|', limit = 5)
            when (p[0]) {
                "G" -> if (!duo.host) { val s = p.getOrNull(1)?.toLongOrNull() ?: 0L; if (s != 0L && s != seed) { seed = s; result = 0; playing = true; fresh = true } }
                "T" -> if (p.size == 5) { friendPlaying = p[1] == "1"; friendScore = p[2].toIntOrNull() ?: 0; friendDone = p[3].toIntOrNull() ?: 0; friendState = p[4] }
                "W" -> if (!duo.host) result = when (p.getOrNull(1)) { "h" -> 2; "f" -> 1; else -> 0 }
                "R" -> if (duo.host) duo.againAsked = true
            }
        }
        if (duo.host && !playing && friendPlaying) playing = true   // the host starts once the friend's phone has the seed
        if (duo.host && playing && friendPlaying && result == 0) result = when {
            myDone == 1 -> 1; friendDone == 1 -> 2
            myDone == 2 && friendDone == 2 -> if (myScore >= friendScore) 1 else 2
            myDone == 2 -> 2; friendDone == 2 -> 1; else -> 0 }
        if (now - lastSend >= 66) {
            lastSend = now
            if (duo.host) duo.send("G|$seed")
            duo.send("T|" + (if (playing) 1 else 0) + "|$myScore|$myDone|" + mine())
            if (duo.host && result != 0) duo.send("W|" + if (result == 1) "h" else "f")
        }
        return fresh
    }
    fun live() = playing && result == 0
}

/**
 * PINGBAR taking TURNS on one table (founder approved, Nov 27): ball by ball, the host first, 3 balls each (6 turns).
 * The player's phone runs the ball (no delay on the flippers) and sends the table 30 times a second; the watcher's phone
 * shows that live table and its score. Turn number k only grows and both phones keep the larger one, so a lost message
 * never stalls the match. The host decides the winner (higher score) after the 6th ball.
 * Messages: T|k|score|table (both), W|h, f or d (host), R (friend: again).
 */
class Turns(val duo: DuoLink) {
    var k = 0; private set
    var friendLinked = false; private set
    var friendState: String? = null; private set
    var friendScore = 0; private set
    /** 0 playing, 1 I won, 2 my friend won, 3 a draw */
    var result = 0; private set
    private var lastSend = 0L
    init { duo.againAsked = false }
    fun mine() = (k % 2 == 0) == duo.host
    fun next() { k++ }
    fun pump(now: Long, myScore: Int, mine: () -> String) {
        while (true) {
            val m = duo.inbox.poll() ?: break
            val p = m.split('|', limit = 4)
            when (p[0]) {
                "T" -> if (p.size == 4) { friendLinked = true; k = maxOf(k, p[1].toIntOrNull() ?: 0); friendScore = p[2].toIntOrNull() ?: 0; friendState = p[3] }
                "W" -> if (!duo.host) result = when (p.getOrNull(1)) { "h" -> 2; "f" -> 1; "d" -> 3; else -> 0 }
                "R" -> if (duo.host) duo.againAsked = true
            }
        }
        if (duo.host && result == 0 && k >= 6) result = if (myScore > friendScore) 1 else if (myScore < friendScore) 2 else 3
        if (now - lastSend >= 33) {
            lastSend = now
            duo.send("T|$k|$myScore|" + mine())
            if (duo.host && result != 0) duo.send("W|" + when (result) { 1 -> "h"; 2 -> "f"; else -> "d" })
        }
    }
}

private fun raceTitle(result: Int) = when (result) { 1 -> say("YOU WIN", "GANASTE"); 2 -> say("FRIEND WINS", "GANA TU AMIGO"); else -> say("A DRAW", "EMPATE") }
private fun winnerWord(result: Int) = when (result) { 1 -> "you"; 2 -> "friend"; else -> "draw" }

// ======================================================================== BLOCK BREAKAR
class BreakarGame(private val best: Int) : TableGame("breakar") {
    private val duo = Duo.now
    private val race = duo?.let { Race(it) }
    private var g = race?.let { Breakar(it.seed) } ?: Breakar()
    private val fg = Breakar(); private val fboard = Voxels(6); private var fState: String? = null
    private var started = false
    override val over get() = race?.let { it.result != 0 } ?: g.over
    override val won get() = race?.result == 1
    override val wantsNew get() = race != null && duo!!.host && duo.againAsked && over
    override fun again() { duo?.let { if (!it.host) it.sendAgain() } }
    override val duoSub get() = say("1980s · race your friend · first to clear the wall wins", "Años 80 · carrera con tu amigo · gana quien rompe todo el muro")
    override val fitPlate get() = if (race != null) floatArrayOf(280f, 320f, 292f, 332f) else plate
    private fun done() = if (g.over) 2 else if (g.level >= 2) 1 else 0
    override val score get() = g.score
    override val helpSub get() = say("1980s · break the wall · three lives", "Años 80 · rompe el muro · tres vidas")
    override val helpSteps get() = listOf(
        say("Drag one finger left and right to move your paddle. Tap to launch the ball.", "Arrastra un dedo a los lados para mover tu paleta. Toca para lanzar la pelota."),
        say("Catch the capsules: W = wider paddle, M = one more ball.", "Atrapa las cápsulas: W = paleta más ancha, M = una pelota más."))
    override fun prompt(): String? {
        val r = race
        if (r != null) waitPrompt(r.duo, r.playing)?.let { return it }
        return if (g.stuck && !g.over && (r == null || r.live())) say("Tap to launch", "Toca para lanzar") else null
    }
    private fun rowColor(r: Int) = Neon.hsv(320f - r * 28f)
    private var aimX = Float.NaN
    override fun step(dt: Float, now: Long) {
        if (!started) { started = true; for (i in 0..3) board.gust(i, now) }
        lastNow = now
        val r = race
        if (r != null) {
            if (r.pump(now, g.score, done()) { g.save() }) { g = Breakar(r.seed); g.events.clear() }
            val fs = r.friendState
            if (fs != null && fs !== fState) { fState = fs; fg.load(fs) }
            fboard.set(0, pad(fg.score, 6), now); fboard.set(1, "LV${fg.level}", now); fboard.set(2, "*".repeat(fg.lives.coerceAtLeast(0)), now); fboard.set(3, say("FRIEND", "AMIGO"), now)
        }
        if (r == null || r.live()) {
            if (!aimX.isNaN()) g.setPad(g.padX + (aimX - g.padX) * (dt * 28f).coerceAtMost(1f))
            g.step(dt)
        }
        board.set(0, pad(g.score, 6), now); board.set(1, "LV${g.level}", now)
        board.set(2, "*".repeat(g.lives.coerceAtLeast(0)), now); board.set(3, if (r != null) say("YOU", "TÚ") else "HI" + pad(maxOf(best, g.score), 6), now)
    }
    override fun touch(kind: Int, pid: Int, f: FloatArray?, sx: Float, sy: Float, now: Long) {
        if (race != null && !race.live()) return
        if (f != null && kind != UP) aimX = f[0]
        if (kind == DOWN) g.launch()
    }
    override fun sounds(): List<String> = g.events.map {
        val b = g.balls.firstOrNull()
        if (b != null) when (it) { "brick" -> burst(b.x, b.y, Neon.MAGENTA); "hard" -> burst(b.x, b.y, Neon.WHITE); "pad" -> burst(b.x, b.y, Neon.CYAN); "cap" -> burst(g.padX, Breakar.PAD_Y, Neon.LIME, true) }
        if (it == "level") burst(180f, 200f, Neon.MAGENTA, true)
        when (it) { "wall" -> "wall"; "pad" -> "you"; "brick" -> "brick"; "hard" -> "hard"; "cap" -> "cap"; "lose" -> "miss"; "over" -> "lose"; "level" -> "level"; else -> "launch" }
    }.also { g.events.clear() }
    override fun overTitle() = race?.let { raceTitle(it.result) } ?: say("GAME OVER", "FIN DEL JUEGO")
    override fun overSub() = race?.let { say("You ", "Tú ") + g.score + say(" · friend ", " · amigo ") + it.friendScore + say(" · first to clear the wall", " · primero en romper el muro") +
        if (!it.duo.host) say("\nThe host's \"Play again\" starts the next race.", "\nEl \"Otra vez\" del anfitrión empieza la siguiente.") else "" }
        ?: (say("Score ", "Puntos ") + g.score + say(" · level ", " · nivel ") + g.level + if (g.score > best) say(" · NEW BEST", " · NUEVO RÉCORD") else "")
    override fun diaryLine() = race?.let { "RESULT two-phone race BLOCK BREAKAR (" + (if (it.duo.host) "host" else "friend's phone") + "): you ${g.score}, friend ${it.friendScore}, winner ${winnerWord(it.result)} (first to clear the wall)" }
        ?: ("game: score ${g.score}, level ${g.level}" + if (g.score > best) " (new best)" else "")

    override fun draw(now: Long) {
        drawOne(now)
        if (race != null && fState != null) { val mg = g; val mb = board; g = fg; board = fboard; try { besideHalf { drawOne(now) } } finally { g = mg; board = mb } }
    }
    private fun drawOne(now: Long) {
        field()
        // 80s sunset grid on the table at your end
        val sh = (now % 1400) / 1400f
        for (i in 0 until 8) { val y = 470f + (i + sh) * 22f; if (y < 636f) Gfx.glow(180f, y, 178f, 0.6f, 5f, Neon.MAGENTA, 0.18f + i * 0.02f) }
        for (k in -4..4) Gfx.glow(180f + k * 40f, 555f, 0.6f, 85f, 5f, Neon.MAGENTA, 0.14f)
        Gfx.glow(g.padX, Breakar.PAD_Y, g.padW / 2, 5f, 22f, Neon.CYAN, 0.55f)
        for (b in g.balls) Gfx.glow(b.x, b.y, 5f, 5f, 16f, Neon.WHITE, 0.5f)
        for (k in g.bricks) if (k.hp > 0) Gfx.glow(k.x + Breakar.BW / 2, k.y + Breakar.BH / 2, Breakar.BW / 2 - 3f, Breakar.BH / 2, 12f, rowColor(k.row), 0.22f)
        Gfx.modeSolid()
        rails(0f, 0f, 360f, 640f, Neon.EDGE)
        for (k in g.bricks) if (k.hp > 0) {
            val c = rowColor(k.row); val cx = k.x + Breakar.BW / 2; val cy = k.y + Breakar.BH / 2
            if (k.hp == 2) { Gfx.box(cx, 8f, cy, Breakar.BW / 2 - 2.5f, 8f, Breakar.BH / 2 - 0.5f, c, 0.1f); Gfx.box(cx, 16.5f, cy, Breakar.BW / 2 - 9f, 1f, Breakar.BH / 2 - 4f, Neon.WHITE, 0.9f) }
            else Gfx.box(cx, 8f, cy, Breakar.BW / 2 - 2.5f, 8f, Breakar.BH / 2 - 0.5f, c, 0.5f)
        }
        for (c in g.caps) {
            Gfx.box(c.x, 7f, c.y, 14f, 6f, 7f, if (c.kind == 'W') Neon.AMBER else Neon.LIME, 0.7f)
        }
        Gfx.box(g.padX, 6f, Breakar.PAD_Y, g.padW / 2, 6f, 5f, Neon.CYAN, 0.6f)
        for (b in g.balls) Gfx.ball(b.x, 6f, b.y, 5.5f, Neon.WHITE, 0.85f)
        screenBack(180f, 75f, -34f, 150f, 52f, Neon.MAGENTA)
        Gfx.modeSolid()
        board.draw(0, now, 180f, 95f, -32f, 6f, Neon.MAGENTA)
        board.draw(1, now, 45f, 45f, -32f, 4f, Neon.AMBER, align = -1)
        board.draw(2, now, 315f, 45f, -32f, 4f, Neon.CYAN, align = 1)
        board.draw(3, now, 180f, 45f, -32f, 2.6f, Neon.hsv(230f, 0.4f, 0.9f))
    }
}

// ======================================================================== TETRAR
/** The well stands upright on the table like a glass case, facing you (9 x 16, Chat's limits). */
class TetrarGame(private val best: Int) : TableGame("tetrar") {
    override val tall = 680f
    private val duo = Duo.now
    private val race = duo?.let { Race(it) }
    private var g = race?.let { Tetrar(it.seed) } ?: Tetrar()
    private val fg = Tetrar(); private val fboard = Voxels(6); private var fState: String? = null
    override val wantsNew get() = race != null && duo!!.host && duo.againAsked && over
    override fun again() { duo?.let { if (!it.host) it.sendAgain() } }
    override val duoSub get() = say("Falling shapes · race your friend · first to 10 lines wins", "Figuras que caen · carrera con tu amigo · gana quien llega a 10 filas")
    override val fitPlate get() = if (race != null) floatArrayOf(280f, 320f, 292f, 60f) else plate
    override fun prompt(): String? = race?.let { waitPrompt(it.duo, it.playing) }
    private fun done() = if (g.over) 2 else if (g.lines >= 10) 1 else 0
    private val cs = 34f; private val ox = 180f - Tetrar.C * 34f / 2f; private val wy = 320f
    override val plate = floatArrayOf(180f, 320f, 172f, 46f)
    private var started = false
    override val over get() = race?.let { it.result != 0 } ?: g.over
    override val won get() = race?.result == 1
    override val score get() = g.score
    override val helpSub get() = say("Falling shapes · fill a row to clear it", "Figuras que caen · llena una fila para borrarla")
    override val helpSteps get() = listOf(
        say("Drag left and right to move the falling shape. Tap to turn it.", "Arrastra a los lados para mover la figura. Toca para girarla."),
        say("Swipe down to drop it.", "Desliza hacia abajo para soltarla."))
    private fun hue(lv: Int) = Neon.hsv(185f + (lv - 1) * 47f)
    override fun step(dt: Float, now: Long) {
        if (!started) { started = true; for (i in 0..2) board.gust(i, now) }
        lastNow = now
        val r = race
        if (r != null) {
            if (r.pump(now, g.score, done()) { g.save() }) { g = Tetrar(r.seed); g.events.clear() }
            val fs = r.friendState
            if (fs != null && fs !== fState) { fState = fs; fg.load(fs) }
            fboard.set(0, pad(fg.score, 6), now); fboard.set(1, "LINES ${fg.lines}", now); fboard.set(2, say("FRIEND", "AMIGO"), now)
        }
        if (r == null || r.live()) g.step(dt)
        board.set(0, pad(g.score, 6), now); board.set(1, "LINES ${g.lines}", now); board.set(2, if (r != null) say("YOU · FIRST TO 10", "TÚ · PRIMERO A 10") else "HI" + pad(maxOf(best, g.score), 6), now)
    }
    // drag / tap / swipe, in screen pixels
    private var sx0 = 0f; private var sy0 = 0f; private var t0 = 0L; private var cx0 = 0; private var cellPx = 60f
    private var moved = false; private var dropped = false; private var downPid = -1
    override fun touch(kind: Int, pid: Int, f: FloatArray?, sx: Float, sy: Float, now: Long) {
        if (race != null && !race.live()) return
        when (kind) {
            DOWN -> {
                if (downPid != -1) return
                downPid = pid; sx0 = sx; sy0 = sy; t0 = now; cx0 = g.cx; moved = false; dropped = false
                val h = (Tetrar.R - g.cy) * cs
                val a = screen.project(ox, h, wy); val b = screen.project(ox + cs * Tetrar.C, h, wy)
                if (a != null && b != null) cellPx = (hypot(b[0] - a[0], b[1] - a[1]) / Tetrar.C).coerceAtLeast(dp(14f))
            }
            MOVE -> if (pid == downPid && !dropped) {
                val dx = ((sx - sx0) / cellPx).roundToInt()
                if (abs(sx - sx0) > cellPx * 0.5f) moved = true
                g.slideTo(cx0 + dx)
                if (sy - sy0 > dp(56f) && abs(sy - sy0) > abs(sx - sx0)) { dropped = true; moved = true; g.drop() }
            }
            UP -> if (pid == downPid) { if (!moved && now - t0 < 320) g.rotate(); downPid = -1 }
        }
    }
    override fun sounds(): List<String> = g.events.map {
        if (it == "row" || it == "level") burst(180f, wy, hue(g.level), true, 20f)
        if (it == "lock") burst(180f, wy, hue(g.level), false, 4f)
        when (it) { "turn" -> "turn"; "lock" -> "lock"; "row" -> "row"; "level" -> "level"; else -> "lose" } }.also { g.events.clear() }
    override fun overTitle() = race?.let { raceTitle(it.result) } ?: say("STACKED OUT", "SE LLENÓ")
    override fun overSub() = race?.let { say("You ", "Tú ") + g.lines + say(" lines · friend ", " filas · amigo ") + (fg.lines) + say(" · first to 10 lines", " · primero a 10 filas") +
        if (!it.duo.host) say("\nThe host's \"Play again\" starts the next race.", "\nEl \"Otra vez\" del anfitrión empieza la siguiente.") else "" }
        ?: (say("Score ", "Puntos ") + g.score + say(" · lines ", " · filas ") + g.lines + if (g.score > best) say(" · NEW BEST", " · NUEVO RÉCORD") else "")
    override fun diaryLine() = race?.let { "RESULT two-phone race TETRAR (" + (if (it.duo.host) "host" else "friend's phone") + "): you ${g.score} (${g.lines} lines), friend ${it.friendScore} (${fg.lines} lines), winner ${winnerWord(it.result)} (first to 10 lines)" }
        ?: ("game: score ${g.score}, lines ${g.lines}, level ${g.level}" + if (g.score > best) " (new best)" else "")

    private fun cellH(row: Int) = (Tetrar.R - 1 - row) * cs + cs / 2 + 4f
    override fun draw(now: Long) {
        drawOne(now)
        if (race != null && fState != null) { val mg = g; val mb = board; g = fg; board = fboard; try { besideHalf { drawOne(now) } } finally { g = mg; board = mb } }
    }
    private fun drawOne(now: Long) {
        field()
        val hc = hue(g.level)
        Gfx.glow(180f, wy, Tetrar.C * cs / 2, 18f, 26f, hc, 0.35f)
        // the glass case: a calm dark back wall, glowing edges in this level's hue
        Gfx.modeLight()
        Gfx.wallPlate(180f, Tetrar.R * cs / 2 + 4f, wy - cs / 2 - 2f, Tetrar.C * cs / 2 + 4f, Tetrar.R * cs / 2 + 4f, Neon.DARK, 0.72f)
        Gfx.modeSolid()
        val top = Tetrar.R * cs + 8f; val wl = ox - 4f; val wr = ox + Tetrar.C * cs + 4f
        for (zz in floatArrayOf(wy - cs / 2 - 2f, wy + cs / 2 + 2f)) {
            Gfx.box(wl, top / 2, zz, 2.5f, top / 2, 2.5f, hc, 0.75f); Gfx.box(wr, top / 2, zz, 2.5f, top / 2, 2.5f, hc, 0.75f)
            Gfx.box(180f, top, zz, (wr - wl) / 2, 2.5f, 2.5f, hc, 0.75f)
        }
        Gfx.box(180f, 2f, wy, (wr - wl) / 2 + 2f, 2f, cs / 2 + 4f, hc, 0.5f)
        for (y in 0 until Tetrar.R) for (x in 0 until Tetrar.C) {
            val v = g.at(x, y); if (v == 0) continue
            val fl = y in g.flashRows
            Gfx.box(ox + x * cs + cs / 2, cellH(y), wy, cs / 2 - 2f, cs / 2 - 2f, cs / 2 - 2f, if (fl) Neon.WHITE else hue(v), if (fl) 1f else 0.35f)
        }
        if (g.flashRows.isEmpty() && !g.over) {
            var i = 0; val c = g.cells
            while (i < c.size) {
                val y = g.cy + c[i + 1]
                if (y >= 0) Gfx.box(ox + (g.cx + c[i]) * cs + cs / 2, cellH(y), wy, cs / 2 - 2f, cs / 2 - 2f, cs / 2 - 2f, hc, 0.8f)
                i += 2
            }
        }
        // the score screen sits on top of the case
        screenBack(180f, top + 62f, wy - cs / 2 - 4f, 150f, 50f, hc)
        Gfx.modeSolid()
        board.draw(0, now, 180f, top + 80f, wy - cs / 2 - 2f, 6f, hc)
        board.draw(1, now, 180f, top + 46f, wy - cs / 2 - 2f, 3.4f, Neon.WHITE)
        board.draw(2, now, 180f, top + 24f, wy - cs / 2 - 2f, 2.4f, Neon.hsv(230f, 0.4f, 0.9f))
    }
}

// ======================================================================== PINGBAR
class PingbarGame(private val best: Int) : TableGame("pingbar") {
    override val tall = 240f
    private val duo = Duo.now
    private val turns = duo?.let { Turns(it) }
    private var g = Pingbar()
    /** the friend's table (while it is the friend's ball) */
    private val fg = Pingbar(); private var fState: String? = null; private var lastBalls = 3
    private fun watching() = turns != null && !turns.mine()
    override val wantsNew get() = turns != null && duo!!.host && duo.againAsked && over
    override fun again() { duo?.let { if (!it.host) it.sendAgain() } }
    override val duoSub get() = say("Pinball · taking turns with your friend · 3 balls each", "Pinball · por turnos con tu amigo · 3 pelotas cada uno")
    override val tilt = 6.5f
    override val plate = floatArrayOf(180f, 320f, 186f, 330f)
    private val sides = HashMap<Int, Int>()
    private var started = false
    override val over get() = turns?.let { it.result != 0 } ?: g.over
    override val won get() = turns?.result == 1
    override val score get() = g.score
    override val pinchOk get() = g.inLane || g.over || watching()
    override val helpSub get() = say("Pinball on the bar · two floors · three balls", "Pinball en la barra · dos pisos · tres pelotas")
    override val helpSteps get() = listOf(
        say("Tap to launch. Left half of the screen = left flipper, right half = right flipper.", "Toca para lanzar. Mitad izquierda de la pantalla = flíper izquierdo, mitad derecha = derecho."),
        say("Shoot the ramps (middle and sides) up to the 2nd floor. Roll over its 3 lights: the score multiplies.", "Tira a las rampas (centro y lados) al 2º piso. Pasa por sus 3 luces: los puntos se multiplican."),
        say("Two fingers change the size only while the ball waits in the lane.", "Dos dedos cambian el tamaño solo mientras la pelota espera en el carril."))
    override fun prompt(): String? {
        val t = turns ?: return if (g.inLane && !g.over) say("Tap to launch", "Toca para lanzar") else null
        waitPrompt(t.duo, t.friendLinked)?.let { return it }
        if (t.result != 0) return null
        val ball = t.k / 2 + 1
        return if (t.mine()) (if (g.inLane) say("Your ball $ball of 3 · tap to launch", "Tu pelota $ball de 3 · toca para lanzar") else null)
            else say("Your friend's ball $ball of 3 · you ${g.score} · friend ${t.friendScore}", "Pelota $ball de 3 de tu amigo · tú ${g.score} · amigo ${t.friendScore}")
    }
    override fun step(dt: Float, now: Long) {
        if (!started) { started = true; for (i in 0..4) board.gust(i, now) }
        lastNow = now
        val t = turns
        if (t == null) g.step(dt)
        else {
            t.pump(now, g.score) { g.save() }
            val fs = t.friendState
            if (fs != null && fs !== fState) { fState = fs; fg.load(fs) }
            if (t.friendLinked && t.mine() && t.result == 0) {
                g.step(dt)
                // one ball per turn: when it drains, the table goes to the friend
                if (g.balls < lastBalls) { lastBalls = g.balls; t.next() }
            }
        }
        val e = if (watching() && fState != null) fg else g
        board.set(0, pad(e.score, 7), now); board.set(1, "BALL ${e.ballNo.coerceAtMost(3)}", now)
        board.set(2, "x${e.mult}", now); board.set(3, if (t != null) (if (t.mine()) say("YOU", "TÚ") else say("FRIEND", "AMIGO")) else "HI" + pad(maxOf(best, g.score), 7), now)
        val m = if (e.messageT > 0f) e.message else ""
        board.set(4, m, now)
    }
    override fun touch(kind: Int, pid: Int, f: FloatArray?, sx: Float, sy: Float, now: Long) {
        if (turns != null && (watching() || turns.result != 0 || !turns.friendLinked)) return
        when (kind) {
            DOWN -> { if (g.launch()) return; val s = if (sx < screen.w / 2f) 0 else 1; sides[pid] = s; g.flip(s, true) }
            UP -> sides.remove(pid)?.let { s -> if (s !in sides.values) g.flip(s, false) }
        }
    }
    override fun sounds(): List<String> = g.events.map {
        val hh = g.height() + 8f
        when { it.startsWith("bumper") -> burst(g.x, g.y, Neon.MAGENTA, false, hh); it == "target" -> burst(g.x, g.y, Neon.CYAN, false, hh)
            it == "ramp" || it == "all" -> burst(g.x, g.y, Neon.LIME, true, hh); it == "drain" -> burst(180f, 620f, Neon.AMBER, true) }
        when { it == "flip" -> "flip"; it.startsWith("bumper") -> "bump"; it == "target" -> "target"; it == "all" -> "all"; it == "ramp" -> "ramp"
            it == "launch" -> "launch"; it == "drain" -> "miss"; it == "over" -> "lose"; else -> "wall" }
    }.filter { it != "wall" }.also { g.events.clear() }
    override fun overTitle() = turns?.let { raceTitle(it.result) } ?: say("GAME OVER", "FIN DEL JUEGO")
    override fun overSub() = turns?.let { say("You ", "Tú ") + g.score + say(" · friend ", " · amigo ") + it.friendScore + say(" · 3 balls each", " · 3 pelotas cada uno") +
        if (!it.duo.host) say("\nThe host's \"Play again\" starts the next match.", "\nEl \"Otra vez\" del anfitrión empieza la siguiente.") else "" }
        ?: (say("Score ", "Puntos ") + g.score + if (g.score > best) say(" · NEW BEST", " · NUEVO RÉCORD") else "")
    override fun diaryLine() = turns?.let { "RESULT two-phone turns PINGBAR (" + (if (it.duo.host) "host" else "friend's phone") + "): you ${g.score}, friend ${it.friendScore}, winner ${winnerWord(it.result)} (3 balls each)" }
        ?: ("game: score ${g.score}" + if (g.score > best) " (new best)" else "")

    override fun draw(now: Long) {
        // while the friend plays, this phone shows the friend's live table
        if (watching() && fState != null) { val mg = g; g = fg; try { drawOne(now) } finally { g = mg } } else drawOne(now)
    }
    private fun drawOne(now: Long) {
        field()
        // light on the lower floor
        for (b in g.bumpers) Gfx.glow(b.x, b.y, b.r, b.r, 18f, Neon.MAGENTA, 0.3f + b.flash * 0.5f)
        for ((i, t) in g.targets.withIndex()) Gfx.glow(t[0], t[1], 8f, 4f, 12f, if (g.lit[i]) Neon.WHITE else Neon.CYAN, 0.4f)
        for (f in g.flippers) { val t = g.tip(f); Gfx.glow((f.px + t[0]) / 2, (f.py + t[1]) / 2, 30f, 8f, 18f, Neon.CYAN, 0.3f) }
        if (g.level == Pingbar.LOWER) Gfx.glow(g.x, g.y, 7f, 7f, 18f, Neon.WHITE, 0.45f)
        Gfx.modeSolid()
        for ((i, s) in g.walls.withIndex()) Gfx.bar(s[0], s[1], s[2], s[3], 4f, 0f, 9f, if (i < 10) Neon.AMBER else Neon.MAGENTA, 0.5f)
        for (b in g.bumpers) {
            Gfx.cylinder(b.x, 10f, b.y, b.r, 10f, Neon.MAGENTA, 0.35f + b.flash * 0.65f)
            Gfx.cylinder(b.x, 21f, b.y, b.r * 0.55f, 1.5f, Neon.WHITE, 0.7f + b.flash * 0.3f)
        }
        for ((i, t) in g.targets.withIndex()) Gfx.box(t[0], 7f, t[1], 8f, 7f, 3f, if (g.lit[i]) Neon.WHITE else Neon.CYAN, if (g.lit[i]) 1f else 0.5f)
        for (f in g.flippers) { val t = g.tip(f); Gfx.bar(f.px, f.py, t[0], t[1], 11f, 0f, 6f, Neon.CYAN, 0.6f) }
        Gfx.box(326f, 8f, if (g.inLane) 620f else 628f, 7f, 8f, 8f, Neon.AMBER, 0.6f)
        // the ramps: glowing side rails rising from the middle and the sides to the 2nd floor
        val H = Pingbar.DECK_H
        for (r in g.ramps) {
            val len = r.mouthY - Pingbar.DECK_Y; val l = hypot(len, H)
            val ang = Math.toDegrees(kotlin.math.atan2(H, len).toDouble()).toFloat()
            val cy = (r.mouthY + Pingbar.DECK_Y) / 2
            for (x in floatArrayOf(r.xl, r.xr)) Gfx.box(x, H / 2 + 5f, cy, 2f, 5f, l / 2, Neon.CYAN, 0.65f, 1f, 0f, ang)
            Gfx.cylinder(r.xl, H / 4, cy + len / 4, 1.8f, H / 4, Neon.EDGE, 0.2f); Gfx.cylinder(r.xr, H / 4, cy + len / 4, 1.8f, H / 4, Neon.EDGE, 0.2f)
        }
        // the 2nd floor: posts, rails, its bumpers
        for (p in arrayOf(floatArrayOf(Pingbar.DECK_L, Pingbar.DECK_TOP), floatArrayOf(Pingbar.DECK_R, Pingbar.DECK_TOP), floatArrayOf(112f, Pingbar.DECK_Y), floatArrayOf(234f, Pingbar.DECK_Y)))
            Gfx.cylinder(p[0], H / 2, p[1], 3f, H / 2, Neon.AMBER, 0.25f)
        for (s in g.deckWalls) Gfx.bar(s[0], s[1], s[2], s[3], 4f, H, 6f, Neon.AMBER, 0.55f)
        for (b in g.deckBumpers) Gfx.cylinder(b.x, H + 8f, b.y, b.r, 8f, Neon.MAGENTA, 0.35f + b.flash * 0.65f)
        // the ball: silver, lit by the table
        Gfx.ball(g.x, g.height() + 8f, g.y, 8f, Neon.SILVER, 0.55f)
        // the backbox: the traditional score screen, standing at the back
        screenBack(180f, 150f, -20f, 170f, 78f, Neon.AMBER)
        Gfx.modeSolid()
        Gfx.box(180f, 36f, -24f, 172f, 36f, 6f, 0x1A1408, 0.05f)
        board.draw(0, now, 180f, 192f, -18f, 6f, Neon.AMBER)
        board.draw(1, now, 30f, 140f, -18f, 3.6f, Neon.CYAN, align = -1)
        board.draw(2, now, 330f, 140f, -18f, 3.6f, Neon.LIME, align = 1)
        board.draw(3, now, 180f, 102f, -18f, 2.6f, Neon.hsv(40f, 0.35f, 0.95f))
        board.draw(4, now, 180f, 140f, -18f, 3.2f, Neon.MAGENTA)
        // see-through parts last: ramp floors, the 2nd floor's glass, its lights
        Gfx.modeLight()
        for (r in g.ramps) {
            val len = r.mouthY - Pingbar.DECK_Y; val l = hypot(len, H)
            val ang = Math.toDegrees(kotlin.math.atan2(H, len).toDouble()).toFloat()
            Gfx.box((r.xl + r.xr) / 2, H / 2, (r.mouthY + Pingbar.DECK_Y) / 2, (r.xr - r.xl) / 2, 1.2f, l / 2, Neon.CYAN, 0.4f, 0.28f, 0f, ang)
        }
        Gfx.plate((Pingbar.DECK_L + Pingbar.DECK_R) / 2, (Pingbar.DECK_TOP + Pingbar.DECK_Y) / 2, (Pingbar.DECK_R - Pingbar.DECK_L) / 2, (Pingbar.DECK_Y - Pingbar.DECK_TOP) / 2, 0x2A1E08, 0.42f, H)
        for ((i, r) in g.rollovers.withIndex()) Gfx.glow(r[0], r[1], 9f, 9f, 12f, if (g.rolled[i]) Neon.WHITE else Neon.LIME, 0.75f, H + 0.5f)
        if (g.level != Pingbar.LOWER) Gfx.glow(g.x, g.y, 7f, 7f, 16f, Neon.WHITE, 0.4f, g.height() + 0.5f)
    }
}
