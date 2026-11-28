package com.metavitae.artar.engine

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * PINGBAR's rules (pinball on the bar table), plain Kotlin. Field 360 x 640, the flippers at the near end.
 * Founder, Nov 27: a lower floor that stays in play, and ramps from the middle and at the sides up to a SECOND FLOOR.
 * Lower floor (from the prototype 0.3): amber shell, plunger lane on the right, slingshots, 3 bumpers, 4 targets, 2 flippers.
 * Second floor (the deck, 60 units up over the far end): 3 rollovers and 2 small bumpers; the ball rolls back down a ramp.
 */
class Pingbar(seed: Long = System.nanoTime()) {
    companion object {
        const val FW = 360f; const val FH = 640f; const val R = 8f; const val GR = 820f
        const val DECK_H = 60f; const val DECK_TOP = 40f; const val DECK_Y = 150f; const val DECK_L = 26f; const val DECK_R = 306f
        const val LOWER = 0; const val DECK = 1
        /** the prototype's outer shell, its top arch in straight pieces */
        val ARCH = floatArrayOf(20f, 560f, 20f, 130f, 34f, 78f, 70f, 40f, 120f, 22f, 180f, 16f, 240f, 22f, 290f, 40f, 326f, 78f, 340f, 130f, 340f, 640f)
    }
    /** A ramp: its lane between xl and xr, its mouth on the lower floor at mouthY, its top at the deck's edge. */
    class Ramp(val xl: Float, val xr: Float, val mouthY: Float)
    class Flipper(val px: Float, val py: Float, val len: Float, val dir: Int) { var a = 0.52f; var up = false; var w = 0f }
    class Round(val x: Float, val y: Float, val r: Float) { var flash = 0f }

    private val rnd = java.util.Random(seed)
    val ramps = listOf(Ramp(DECK_L, 64f, 360f), Ramp(160f, 200f, 300f), Ramp(268f, DECK_R, 360f))
    /** lower floor walls: shell (the first 10), plunger lane wall, inlanes, slingshots */
    val walls = ArrayList<FloatArray>()
    /** the deck's rails, with gaps where the ramps arrive */
    val deckWalls = ArrayList<FloatArray>()
    // the middle bumper sits under the middle ramp (the ramp passes over it), so the ramp's mouth is clear
    val bumpers = listOf(Round(115f, 255f, 22f), Round(245f, 255f, 22f), Round(180f, 215f, 22f))
    val deckBumpers = listOf(Round(100f, 118f, 15f), Round(234f, 118f, 15f))
    val targets = listOf(floatArrayOf(120f, 110f), floatArrayOf(160f, 104f), floatArrayOf(200f, 104f), floatArrayOf(240f, 110f))
    val rollovers = listOf(floatArrayOf(100f, 74f), floatArrayOf(167f, 74f), floatArrayOf(234f, 74f))
    val lit = BooleanArray(4); val rolled = BooleanArray(3)
    val flippers = listOf(Flipper(104f, 548f, 60f, 1), Flipper(256f, 548f, 60f, -1))

    var x = 326f; var y = 600f; var vx = 0f; var vy = 0f
    /** LOWER, DECK, or 2 + ramp number while on a ramp */
    var level = LOWER
    var inLane = true; private set
    var score = 0; private set
    var balls = 3; private set
    var mult = 1; private set
    var over = false; private set
    var ballNo = 1; private set
    var message = ""; var messageT = 0f
    val events = ArrayList<String>()
    private var climbed = false

    init {
        for (i in 0 until ARCH.size / 2 - 1) walls.add(floatArrayOf(ARCH[i * 2], ARCH[i * 2 + 1], ARCH[i * 2 + 2], ARCH[i * 2 + 3]))
        walls.add(floatArrayOf(312f, 640f, 312f, 190f))
        walls.add(floatArrayOf(20f, 470f, 104f, 548f)); walls.add(floatArrayOf(312f, 470f, 256f, 548f))
        walls.add(floatArrayOf(52f, 400f, 52f, 452f)); walls.add(floatArrayOf(52f, 452f, 92f, 490f))
        walls.add(floatArrayOf(280f, 400f, 280f, 452f)); walls.add(floatArrayOf(280f, 452f, 240f, 490f))
        deckWalls.add(floatArrayOf(DECK_L, DECK_TOP, DECK_R, DECK_TOP))
        deckWalls.add(floatArrayOf(DECK_L, DECK_TOP, DECK_L, DECK_Y)); deckWalls.add(floatArrayOf(DECK_R, DECK_TOP, DECK_R, DECK_Y))
        deckWalls.add(floatArrayOf(64f, DECK_Y, 160f, DECK_Y)); deckWalls.add(floatArrayOf(200f, DECK_Y, 268f, DECK_Y))
    }

    /** The ball's height over the lower floor, for drawing. */
    fun height(): Float = when {
        level == DECK -> DECK_H
        level >= 2 -> { val r = ramps[level - 2]; (DECK_H * (r.mouthY - y) / (r.mouthY - DECK_Y)).coerceIn(0f, DECK_H) }
        else -> 0f
    }
    fun tip(f: Flipper) = floatArrayOf(f.px + cos(f.a) * f.len * f.dir, f.py + sin(f.a) * f.len)

    /** Tap: launches the ball from the plunger lane. True when it did. */
    fun launch(): Boolean {
        if (over || !inLane || y < 560f) return false
        inLane = false; vy = -1180f - rnd.nextFloat() * 80f; events.add("launch"); return true
    }
    /** Two phones (taking turns): everything the watching phone needs to draw this table. */
    fun save(): String = buildString {
        append(x.toInt()).append(',').append(y.toInt()).append(',').append(level).append(',').append(if (inLane) 1 else 0).append(',').append(score)
        append(',').append(balls).append(',').append(mult).append(',').append(if (over) 1 else 0).append(',').append(ballNo).append(';')
        flippers.joinTo(this, ",") { String.format(java.util.Locale.US, "%.2f", it.a) }; append(';')
        (bumpers + deckBumpers).joinTo(this, ",") { String.format(java.util.Locale.US, "%.2f", it.flash) }; append(';')
        for (b in lit) append(if (b) 1 else 0); append(';'); for (b in rolled) append(if (b) 1 else 0); append(';')
        append(if (messageT > 0f) message.replace(';', ' ').take(16) else "")
    }
    fun load(s: String) {
        val p = s.split(';'); if (p.size < 6) return
        val a = p[0].split(',').map { it.toIntOrNull() ?: 0 }; if (a.size < 9) return
        x = a[0].toFloat(); y = a[1].toFloat(); level = a[2]; inLane = a[3] == 1; score = a[4]; balls = a[5]; mult = a[6]; over = a[7] == 1; ballNo = a[8]
        p[1].split(',').mapNotNull { it.toFloatOrNull() }.forEachIndexed { i, v -> flippers.getOrNull(i)?.a = v }
        p[2].split(',').mapNotNull { it.toFloatOrNull() }.forEachIndexed { i, v -> (bumpers + deckBumpers).getOrNull(i)?.flash = v }
        for (i in lit.indices) lit[i] = p[3].getOrNull(i) == '1'
        for (i in rolled.indices) rolled[i] = p[4].getOrNull(i) == '1'
        message = p[5]; messageT = if (p[5].isEmpty()) 0f else 0.5f
    }

    fun flip(side: Int, on: Boolean) { val f = flippers[side]; if (on && !f.up) events.add("flip"); f.up = on }

    fun step(dt: Float) {
        if (over) return
        val n = 10; val h = dt / n
        for (k in 0 until n) sub(h)
        for (b in bumpers) b.flash = (b.flash - dt * 4).coerceAtLeast(0f)
        for (b in deckBumpers) b.flash = (b.flash - dt * 4).coerceAtLeast(0f)
        messageT = (messageT - dt).coerceAtLeast(0f)
        if (y > FH + 20) {
            balls--; mult = 1; events.add("drain")
            if (balls <= 0) { over = true; events.add("over") } else { ballNo++; newBall() }
        }
    }
    private fun newBall() { x = 326f; y = 600f; vx = 0f; vy = 0f; level = LOWER; inLane = true }
    private fun say(s: String) { message = s; messageT = 1.6f }

    private fun sub(h: Float) {
        for (f in flippers) { val target = if (f.up) -0.42f else 0.52f; val prev = f.a; f.a += (target - f.a).coerceIn(-26 * h, 26 * h); f.w = (f.a - prev) / h }
        if (inLane && y >= 600f && vy >= 0f) { y = 600f; vy = 0f; return }
        val py = y
        // on a ramp the slope pulls the ball back harder
        vy += GR * h * (if (level >= 2) 1.9f else 1f)
        x += vx * h; y += vy * h
        when {
            level == LOWER -> {
                for (r in ramps) if (vy < 0 && py >= r.mouthY && y < r.mouthY && x > r.xl + 2 && x < r.xr - 2) { level = 2 + ramps.indexOf(r); climbed = false; events.add("ramp in"); break }
                if (level == LOWER) lowerFloor()
            }
            level == DECK -> {
                for (r in ramps) if (vy > 0 && py <= DECK_Y && y > DECK_Y && x > r.xl && x < r.xr) { level = 2 + ramps.indexOf(r); climbed = true; break }
                if (level == DECK) deckFloor()
            }
            else -> {
                val r = ramps[level - 2]
                if (x < r.xl + R) { x = r.xl + R; vx = kotlin.math.abs(vx) * 0.5f }
                if (x > r.xr - R) { x = r.xr - R; vx = -kotlin.math.abs(vx) * 0.5f }
                vx *= 0.995f
                if (y < DECK_Y) {
                    level = DECK
                    if (!climbed) { climbed = true; add(500); events.add("ramp"); say("RAMP +${500 * mult}") }
                } else if (y > r.mouthY) { level = LOWER; events.add("ramp out") }
            }
        }
        val sp = hypot(vx, vy); if (sp > 1500) { vx *= 1500 / sp; vy *= 1500 / sp }
    }

    private fun add(p: Int) { score += p * mult }

    private fun lowerFloor() {
        for (s in walls) seg(s[0], s[1], s[2], s[3], 1f)
        for (f in flippers) { val t = tip(f); seg(f.px, f.py, t[0], t[1], 6f, 0.3f, f.px, f.py, f.w * f.dir) }
        for ((i, b) in bumpers.withIndex()) if (round(b, 620f)) { add(100); events.add("bumper$i") }
        for ((i, t) in targets.withIndex()) if (!lit[i] && hypot(x - t[0], y - t[1]) < R + 8) {
            lit[i] = true; add(250); events.add("target")
            if (lit.all { it }) { add(2000); lit.fill(false); events.add("all"); say("ALL LIT +${2000 * mult}") }
        }
    }

    private fun deckFloor() {
        for (s in deckWalls) seg(s[0], s[1], s[2], s[3], 1f)
        for (b in deckBumpers) if (round(b, 520f)) { add(150); events.add("bumper1") }
        for ((i, r) in rollovers.withIndex()) if (!rolled[i] && hypot(x - r[0], y - r[1]) < R + 10) {
            rolled[i] = true; add(300); events.add("target")
            if (rolled.all { it }) { add(3000); rolled.fill(false); mult = (mult + 1).coerceAtMost(3); events.add("all"); say("2ND FLOOR x$mult") }
        }
    }

    private fun round(b: Round, kick: Float): Boolean {
        val dx = x - b.x; val dy = y - b.y; val d = hypot(dx, dy)
        if (d >= R + b.r || d < 1e-6f) return false
        val nx = dx / d; val ny = dy / d
        x = b.x + nx * (R + b.r); y = b.y + ny * (R + b.r); vx = nx * kick; vy = ny * kick; b.flash = 1f
        return true
    }

    private fun seg(x1: Float, y1: Float, x2: Float, y2: Float, rad: Float, rest: Float = 0.45f, pvx: Float = Float.NaN, pvy: Float = 0f, omega: Float = 0f): Boolean {
        val dx = x2 - x1; val dy = y2 - y1; val l2 = dx * dx + dy * dy
        val t = (((x - x1) * dx + (y - y1) * dy) / l2).coerceIn(0f, 1f)
        val cx = x1 + dx * t; val cy = y1 + dy * t; val ex = x - cx; val ey = y - cy; val d = hypot(ex, ey)
        if (d >= R + rad || d < 1e-6f) return false
        val nx = ex / d; val ny = ey / d
        x = cx + nx * (R + rad); y = cy + ny * (R + rad)
        var wvx = 0f; var wvy = 0f
        if (!pvx.isNaN()) { val rx = cx - pvx; val ry = cy - pvy; wvx = -omega * ry; wvy = omega * rx }
        val rvx = vx - wvx; val rvy = vy - wvy; val vn = rvx * nx + rvy * ny
        if (vn < 0) { vx -= (1 + rest) * vn * nx; vy -= (1 + rest) * vn * ny }
        return true
    }
}
