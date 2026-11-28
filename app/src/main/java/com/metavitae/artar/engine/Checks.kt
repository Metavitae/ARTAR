package com.metavitae.artar.engine

import kotlin.math.abs

/** The rules checks: run on the computer before every build (CI) and on the phone in the Lab. */
object Checks {
    data class Result(val name: String, val ok: Boolean, val detail: String)

    fun all(): List<Result> = pongar() + breakar() + tetrar() + pingbar() + twoPhones()
    fun twoPhones() = safe("TWO PHONES", listOf(TwoPhoneChecks::breakarCopy, TwoPhoneChecks::tetrarSameSeed, TwoPhoneChecks::tetrarCopy, TwoPhoneChecks::pingbarCopy))
    fun pongar() = safe("PONGAR", listOf(::serve, ::walls, ::paddleHit, ::speedCap, ::missScores, ::matchEnds, ::fullMatch, ::staysInside))
    fun breakar() = safe("BLOCK BREAKAR", listOf(BreakarChecks::launch, BreakarChecks::breaks, BreakarChecks::lives, BreakarChecks::nextLevel, BreakarChecks::capsule))
    fun tetrar() = safe("TETRAR", listOf(TetrarChecks::lookRules, TetrarChecks::dropLocks, TetrarChecks::rowClears, TetrarChecks::turns, TetrarChecks::stackedOut))
    fun pingbar() = safe("PINGBAR", listOf(PingbarChecks::plunger, PingbarChecks::rampUp, PingbarChecks::rampDown, PingbarChecks::drain, PingbarChecks::staysInside))

    private fun safe(game: String, fs: List<kotlin.reflect.KFunction0<Result>>) = fs.map { f ->
        val r = try { f() } catch (e: Throwable) { Result(f.name, false, "crashed: ${e.javaClass.simpleName} ${e.message}") }
        r.copy(name = "$game · " + r.name)
    }

    private fun run(g: Pongar, seconds: Float, machine: Boolean = true, you: ((Pongar) -> Unit)? = null) {
        var t = 0f
        while (t < seconds && !g.over) { you?.invoke(g); g.step(1f / 60f, machine); t += 1f / 60f }
    }

    fun serve(): Result {
        for (s in 1L..200L) {
            val g = Pongar(s)
            val angle = Math.toDegrees(kotlin.math.atan2(abs(g.vx), abs(g.vy)).toDouble())
            if (abs(g.speed() - Pongar.SERVE_SPEED) > 0.5f || angle > 17.3) return Result("Serve", false, "seed $s: speed ${g.speed()}, angle $angle")
        }
        return Result("Serve", true, "200 serves: speed 250, at most 17 degrees off straight")
    }

    fun walls(): Result {
        val g = Pongar(1); g.wait = 0f; g.bx = 20f; g.by = 320f; g.vx = -300f; g.vy = 20f
        run(g, 1.0f, machine = false)
        return Result("Side walls", g.vx > 0 && g.bx > 0, "ball heading left bounced back, vx = ${g.vx.toInt()}")
    }

    fun paddleHit(): Result {
        val g = Pongar(2); g.wait = 0f; g.setYou(180f); g.bx = 180f; g.by = 560f; g.vx = 0f; g.vy = 300f
        run(g, 0.4f, machine = false)
        val ok = g.vy < 0 && abs(g.speed() - 300f * Pongar.SPEEDUP) < 1f && g.rally == 1
        return Result("Your paddle", ok, "ball sent back at ${g.speed().toInt()} (300 x 1.06 = 318)")
    }

    fun speedCap(): Result {
        val g = Pongar(3); g.wait = 0f; g.setYou(180f); g.bx = 180f; g.by = 590f; g.vx = 0f; g.vy = 715f
        run(g, 0.05f, machine = false)
        return Result("Top speed", g.vy < 0 && g.speed() <= Pongar.MAX_SPEED + 0.1f, "fast ball stays at or under 720: ${g.speed().toInt()}")
    }

    fun missScores(): Result {
        val g = Pongar(4); g.wait = 0f; g.setYou(20f); g.bx = 300f; g.by = 600f; g.vx = 0f; g.vy = 300f
        run(g, 0.5f, machine = false)
        return Result("Missed ball", g.cpu == 1 && g.you == 0, "the machine gets the point: you ${g.you}, machine ${g.cpu}")
    }

    fun matchEnds(): Result {
        val g = Pongar(5)
        // nobody moves: every serve toward you is a point for the machine
        run(g, 600f, machine = true) { it.setYou(0f) }
        val before = g.you + g.cpu
        run(g, 10f, machine = true)
        val ok = g.over && maxOf(g.you, g.cpu) == Pongar.WIN && g.you + g.cpu == before
        return Result("First to 11", ok, "ended ${g.you}-${g.cpu}, nothing moves after the end")
    }

    fun fullMatch(): Result {
        // a player who follows the ball a little late: a real match must end, and rallies happen
        val g = Pongar(6)
        var t = 0f
        while (!g.over && t < 1800f) {
            val target = if (g.vy > 0) g.bx + 18f else 180f
            g.setYou(g.youX + (target - g.youX).coerceIn(-5f, 5f))
            g.step(1f / 60f); t += 1f / 60f
        }
        return Result("A whole match", g.over && g.longest >= 2, "ended ${g.you}-${g.cpu} in ${(t / 60).toInt()} min ${(t % 60).toInt()} s, longest rally ${g.longest}")
    }

    fun staysInside(): Result {
        val r = java.util.Random(7)
        for (s in 0 until 20) {
            val g = Pongar(100L + s)
            repeat(4000) {
                g.setYou(r.nextFloat() * Pongar.FW)
                g.step(r.nextFloat() * 0.05f)
                if (g.bx < 0f || g.bx > Pongar.FW) return Result("Ball stays on the field", false, "seed ${100 + s}: x = ${g.bx}")
            }
        }
        return Result("Ball stays on the field", true, "80,000 random steps, never past a side wall")
    }
}
