package com.metavitae.artar.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin

/**
 * PONGAR's rules, plain Kotlin (no phone parts), shared by the computer checks, the in-app Lab and the game.
 * Field: 360 wide x 640 long, in field units. You play the near end (y = 604), the machine the far end (y = 36).
 * Numbers start from the browser prototype 0.3 (Chat, Nov 27): serve 250, +6 % per hit up to 720, first to 11.
 */
class Pongar(seed: Long = System.nanoTime()) {
    companion object {
        const val FW = 360f; const val FH = 640f; const val WIN = 11
        const val PADDLE_W = 64f; const val BALL = 10f
        const val YOU_Y = 604f; const val CPU_Y = 36f
        const val SERVE_SPEED = 250f; const val MAX_SPEED = 720f; const val SPEEDUP = 1.06f
        const val CPU_SPEED = 330f
        // what just happened, for sounds
        const val WALL = 1; const val HIT_YOU = 2; const val HIT_CPU = 3; const val POINT_YOU = 4; const val POINT_CPU = 5; const val WON = 6; const val LOST = 7
    }

    private val rnd = java.util.Random(seed)
    var youX = FW / 2; private set
    var cpuX = FW / 2; private set
    var bx = FW / 2; var by = FH / 2; var vx = 0f; var vy = 0f
    /** Seconds before the ball moves after a serve (it blinks meanwhile). */
    var wait = 1f
    var you = 0; private set
    var cpu = 0; private set
    var over = false; private set
    val youWon get() = over && you > cpu
    /** Hits in this rally, and the longest rally of the match. */
    var rally = 0; private set
    var longest = 0; private set
    val events = ArrayList<Int>()

    init { serve(if (rnd.nextBoolean()) 1 else -1) }

    /** dir +1 = toward you, -1 = toward the machine. */
    fun serve(dir: Int) {
        bx = FW / 2; by = FH / 2
        val a = rnd.nextFloat() * 0.6f - 0.3f
        vx = sin(a) * SERVE_SPEED; vy = cos(a) * SERVE_SPEED * dir
        wait = 0.9f; rally = 0; ballId++
    }

    fun setYou(x: Float) { youX = x.coerceIn(PADDLE_W / 2, FW - PADDLE_W / 2) }
    /** For checks and two-phone play: the far paddle by hand. */
    fun setCpu(x: Float) { cpuX = x.coerceIn(PADDLE_W / 2, FW - PADDLE_W / 2) }

    fun speed() = hypot(vx, vy)

    /** Two phones: the friend's phone shows the host's match (already turned round to its own end); no rules run here. */
    fun show(bx: Float, by: Float, vx: Float, vy: Float, youX: Float, cpuX: Float, you: Int, cpu: Int, wait: Float, over: Boolean, rally: Int) {
        this.bx = bx; this.by = by; this.vx = vx; this.vy = vy; setYou(youX); setCpu(cpuX)
        this.you = you; this.cpu = cpu; this.wait = wait; this.over = over; this.rally = rally; longest = maxOf(longest, rally)
    }
    /** The friend's phone between two messages: the ball keeps flying, so it looks smooth (the next message corrects it). */
    fun coast(dt: Float) { if (!over && wait <= 0f) { bx = (bx + vx * dt).coerceIn(0f, FW); by += vy * dt } else if (wait > 0f) wait -= dt }

    /** One step of play; dt in seconds. machine = false leaves the far paddle alone (checks). */
    fun step(dt: Float, machine: Boolean = true) {
        if (over) return
        if (machine) machineStep(dt)
        if (wait > 0) { wait -= dt; return }
        // small steps so a fast ball cannot jump over a paddle
        val n = 4
        for (i in 0 until n) { if (sub(dt / n)) return }
    }

    // ---- the machine plays like a person (founder 12-01: "Pongar is impossible to score"; it used to sit exactly
    //      under the ball, so it could not miss). Now, for each ball that comes at it: it reacts a moment late, guesses
    //      where the ball will cross, and sometimes misjudges it - more often when the ball is fast or at an angle.
    //      It gets sharper when it falls behind and sloppier when it leads, so matches stay close.
    //      Tuned on simulated matches: a player at the founder's level (0-11 against the old machine) now wins about 45%.
    private var ballId = 0; private var cpuFor = -1; private var cpuErr = 0f; private var cpuReact = 0f
    /** how sharp the machine is right now (0.3 sloppy .. 0.9 sharp) */
    val cpuSkill get() = (0.6f + 0.06f * (you - cpu)).coerceIn(0.3f, 0.9f)
    private fun machineStep(dt: Float) {
        val sp = CPU_SPEED * dt
        if (vy >= 0f) { setCpu(cpuX + (FW / 2 - cpuX) * (1 - kotlin.math.exp(-1.2f * dt))); return }   // ball going away: drift home
        if (cpuFor != ballId) {
            cpuFor = ballId
            val s = speed(); val sk = cpuSkill
            val angle = abs(vx) / maxOf(1f, s)
            val miss = (0.01f + 0.10f * (s - SERVE_SPEED) / (MAX_SPEED - SERVE_SPEED) + 0.08f * angle) * (1.35f - sk)
            cpuErr = if (rnd.nextFloat() < miss) (if (rnd.nextBoolean()) 1f else -1f) * (PADDLE_W / 2 + BALL + 8f + rnd.nextFloat() * 40f)
                     else (rnd.nextGaussian().toFloat() * PADDLE_W * 0.16f).coerceIn(-PADDLE_W * 0.36f, PADDLE_W * 0.36f)
            cpuReact = 0.10f + 0.18f * (1f - sk)
        }
        if (cpuReact > 0f) { cpuReact -= dt; return }
        val rem = ((by - CPU_Y) / (FH - CPU_Y)).coerceIn(0f, 1f)
        val tx = crossX(CPU_Y) + cpuErr * (1f + 0.6f * rem)
        setCpu(cpuX + (tx - cpuX).coerceIn(-sp, sp))
    }
    /** where the ball will cross the line y = [ly], bouncing off the side walls on the way */
    fun crossX(ly: Float): Float {
        if (abs(vy) < 1e-3f) return bx
        val r = BALL / 2; val lo = r; val w = FW - 2 * r
        var x = bx + vx * ((ly - by) / vy) - lo
        val m = 2 * w; x = ((x % m) + m) % m
        return lo + (if (x <= w) x else m - x)
    }

    /** True when a point was scored (the rest of this step is skipped). */
    private fun sub(dt: Float): Boolean {
        bx += vx * dt; by += vy * dt
        val r = BALL / 2
        if (bx < r) { bx = r; vx = abs(vx); events.add(WALL) }
        if (bx > FW - r) { bx = FW - r; vx = -abs(vx); events.add(WALL) }
        hit(youX, YOU_Y, -1, HIT_YOU)
        hit(cpuX, CPU_Y, 1, HIT_CPU)
        if (by > FH + 10 || by < -10) {
            val youScored = by < 0
            if (youScored) you++ else cpu++
            events.add(if (youScored) POINT_YOU else POINT_CPU)
            longest = maxOf(longest, rally)
            if (you >= WIN || cpu >= WIN) { over = true; events.add(if (you > cpu) WON else LOST) }
            else serve(if (youScored) -1 else 1)
            return true
        }
        return false
    }

    /** dir = where the ball goes after this paddle (-1 away from you). */
    private fun hit(px: Float, py: Float, dir: Int, ev: Int) {
        val r = BALL / 2
        if (abs(by - py) < r + 5 && abs(bx - px) < PADDLE_W / 2 + r && sign(vy) == -dir.toFloat()) {
            val off = ((bx - px) / (PADDLE_W / 2)).coerceIn(-1f, 1f)
            val sp = min(MAX_SPEED, speed() * SPEEDUP)
            vx = sin(off) * sp; vy = cos(off) * sp * dir
            by = py + dir * (r + 6)
            rally++; ballId++
            events.add(ev)
        }
    }
}
