package com.metavitae.artar.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * BLOCK BREAKAR's rules (1980s block breaker), plain Kotlin. Field 360 x 640, you at the near end.
 * Numbers start from the browser prototype 0.3: 8 x 7 wall, 3 lives, two capsules (W = wider paddle 10 s, M = extra ball).
 */
class Breakar(seed: Long = System.nanoTime()) {
    companion object {
        const val FW = 360f; const val FH = 640f
        const val COLS = 8; const val ROWS = 7; const val BW = FW / COLS; const val BH = 18f; const val TOP = 90f
        const val PAD_Y = 588f; const val PAD_W = 68f; const val PAD_WIDE = 104f; const val BALL_R = 5f
    }
    class Brick(val x: Float, val y: Float, val row: Int, var hp: Int, val hard: Boolean)
    class Ball(var x: Float, var y: Float, var vx: Float, var vy: Float)
    class Cap(var x: Float, var y: Float, val kind: Char)

    private val rnd = java.util.Random(seed)
    var padX = FW / 2; private set
    var padW = PAD_W; private set
    val balls = ArrayList<Ball>()
    val bricks = ArrayList<Brick>()
    val caps = ArrayList<Cap>()
    var lives = 3; private set
    var score = 0; private set
    var level = 1; private set
    var stuck = true; private set
    var wide = 0f; private set
    var over = false; private set
    var time = 0f; private set
    val events = ArrayList<String>()

    init { build(); reset() }

    fun build() {
        bricks.clear()
        for (r in 0 until ROWS) for (c in 0 until COLS) {
            val keep = when (level % 3) { 1 -> true; 2 -> (r + c) % 2 == 0 || r < 2; else -> abs(c - 3.5f) + r < 7 }
            if (keep) { val hard = r == 0 && level > 1; bricks.add(Brick(c * BW, TOP + r * (BH + 4), r, if (hard) 2 else 1, hard)) }
        }
    }
    private fun reset() { balls.clear(); balls.add(Ball(padX, PAD_Y - 12, 0f, 0f)); stuck = true }

    fun launch() {
        if (!stuck || over) return
        stuck = false
        val sp = 300f + level * 20
        balls[0].vx = sp * 0.45f * (if (rnd.nextBoolean()) 1 else -1); balls[0].vy = -sp * 0.9f
        events.add("launch")
    }
    fun setPad(x: Float) { padX = x.coerceIn(padW / 2, FW - padW / 2) }
    fun bricksLeft() = bricks.count { it.hp > 0 }

    /** Two phones: everything the friend's phone needs to draw this field (a short line of text). */
    fun save(): String = buildString {
        append(level).append(',').append(score).append(',').append(lives).append(',').append(if (over) 1 else 0).append(',').append(if (stuck) 1 else 0)
        append(',').append(padX.toInt()).append(',').append(padW.toInt()).append(';')
        for (k in bricks) append(k.hp); append(';')
        balls.take(4).joinTo(this, " ") { "${it.x.toInt()} ${it.y.toInt()}" }; append(';')
        caps.take(4).joinTo(this, " ") { "${it.x.toInt()} ${it.y.toInt()} ${it.kind}" }
    }
    fun load(s: String) {
        val p = s.split(';'); if (p.size < 4) return
        val a = p[0].split(',').map { it.toIntOrNull() ?: 0 }; if (a.size < 7) return
        if (a[0] != level || bricks.isEmpty()) { level = a[0]; build() }
        score = a[1]; lives = a[2]; over = a[3] == 1; stuck = a[4] == 1; padX = a[5].toFloat(); padW = a[6].toFloat()
        for ((i, k) in bricks.withIndex()) k.hp = p[1].getOrNull(i)?.digitToIntOrNull() ?: 0
        balls.clear(); p[2].split(' ').filter { it.isNotEmpty() }.chunked(2).forEach { if (it.size == 2) balls.add(Ball(it[0].toFloat(), it[1].toFloat(), 0f, 0f)) }
        caps.clear(); p[3].split(' ').filter { it.isNotEmpty() }.chunked(3).forEach { if (it.size == 3) caps.add(Cap(it[0].toFloat(), it[1].toFloat(), it[2][0])) }
    }

    fun step(dt: Float) {
        if (over) return
        time += dt
        if (wide > 0) { wide -= dt; padW = PAD_WIDE } else padW = PAD_W
        setPad(padX)
        if (stuck) { balls[0].x = padX; balls[0].y = PAD_Y - 12; return }
        for (b in balls) {
            val n = 3
            for (s in 0 until n) {
                b.x += b.vx * dt / n; b.y += b.vy * dt / n
                if (b.x < BALL_R) { b.x = BALL_R; b.vx = abs(b.vx); events.add("wall") }
                if (b.x > FW - BALL_R) { b.x = FW - BALL_R; b.vx = -abs(b.vx); events.add("wall") }
                if (b.y < BALL_R) { b.y = BALL_R; b.vy = abs(b.vy); events.add("wall") }
                if (b.vy > 0 && b.y > PAD_Y - 11 && b.y < PAD_Y + 6 && abs(b.x - padX) < padW / 2 + 5) {
                    val off = ((b.x - padX) / (padW / 2)).coerceIn(-1f, 1f); val sp = hypot(b.vx, b.vy)
                    b.vx = sp * sin(off * 1.05f); b.vy = -sp * cos(off * 1.05f); events.add("pad")
                }
                for (k in bricks) {
                    if (k.hp > 0 && b.x > k.x - 4 && b.x < k.x + BW + 4 && b.y > k.y - 4 && b.y < k.y + BH + 4) {
                        val ox = min(b.x - (k.x - 4), k.x + BW + 4 - b.x); val oy = min(b.y - (k.y - 4), k.y + BH + 4 - b.y)
                        if (ox < oy) b.vx = -b.vx else b.vy = -b.vy
                        k.hp--
                        if (k.hp == 0) {
                            score += 10 * (ROWS - k.row); events.add("brick")
                            if (rnd.nextFloat() < 0.1f) caps.add(Cap(k.x + BW / 2, k.y, if (rnd.nextBoolean()) 'W' else 'M'))
                        } else events.add("hard")
                        val sp = min(560f, hypot(b.vx, b.vy) * 1.01f); val a = atan2(b.vy, b.vx)
                        b.vx = cos(a) * sp; b.vy = sin(a) * sp
                        break
                    }
                }
            }
        }
        balls.removeAll { it.y > FH + 10 }
        if (balls.isEmpty()) {
            lives--; events.add("lose")
            if (lives <= 0) { over = true; events.add("over") } else reset()
        }
        for (c in caps) {
            c.y += 120 * dt
            if (c.y > PAD_Y - 8 && c.y < PAD_Y + 8 && abs(c.x - padX) < padW / 2 + 10) {
                c.y = FH + 99; events.add("cap")
                if (c.kind == 'W') wide = 10f else balls.firstOrNull()?.let { b -> balls.add(Ball(b.x, b.y, -b.vx, b.vy)) }
            }
        }
        caps.removeAll { it.y > FH + 20 }
        if (!over && bricks.all { it.hp <= 0 }) { level++; build(); reset(); caps.clear(); events.add("level") }
    }
}
