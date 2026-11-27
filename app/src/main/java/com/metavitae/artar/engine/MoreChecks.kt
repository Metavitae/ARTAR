package com.metavitae.artar.engine

import com.metavitae.artar.engine.Checks.Result

object BreakarChecks {
    fun launch(): Result {
        val g = Breakar(1); g.launch(); val b = g.balls[0]
        val sp = kotlin.math.hypot(b.vx, b.vy)
        return Result("Launch", !g.stuck && b.vy < 0 && sp > 300f, "ball leaves the paddle upward at ${sp.toInt()}")
    }
    fun breaks(): Result {
        val g = Breakar(2); val before = g.bricksLeft(); g.launch()
        var t = 0f; while (t < 30f && g.bricksLeft() == before && !g.over) { g.setPad(g.balls.firstOrNull()?.x ?: 180f); g.step(1f / 60f); t += 1f / 60f }
        return Result("Bricks break", g.bricksLeft() < before && g.score > 0, "first brick gone after ${"%.1f".format(t)} s, score ${g.score}")
    }
    fun lives(): Result {
        val g = Breakar(3); var t = 0f
        while (!g.over && t < 300f) { if (g.stuck) g.launch(); g.setPad(0f); g.step(1f / 60f); t += 1f / 60f }
        return Result("Three lives", g.over && g.lives == 0, "paddle kept away: game over after 3 lost balls")
    }
    fun nextLevel(): Result {
        val g = Breakar(4); for (b in g.bricks) b.hp = 0
        // the last brick sits low in the middle, where the ball goes
        g.bricks.first { it.row == Breakar.ROWS - 1 && it.x == 3 * Breakar.BW }.hp = 1; g.launch()
        var t = 0f; while (g.level == 1 && t < 120f && !g.over) { g.setPad(g.balls.firstOrNull()?.x ?: 180f); if (g.stuck) g.launch(); g.step(1f / 60f); t += 1f / 60f }
        return Result("Next level", g.level == 2 && g.bricksLeft() > 0, "wall cleared: level ${g.level} with ${g.bricksLeft()} new bricks")
    }
    fun capsule(): Result {
        val g = Breakar(5); g.launch()
        g.caps.add(Breakar.Cap(g.padX, Breakar.PAD_Y - 30f, 'W'))
        repeat(30) { g.step(1f / 60f) }
        return Result("Wide capsule", g.padW == Breakar.PAD_WIDE, "caught W: paddle ${g.padW.toInt()} wide")
    }
}

object TetrarChecks {
    fun lookRules(): Result {
        val sizes = Tetrar.SHAPES.map { it.size / 2 }.toSet()
        val ok = Tetrar.C == 9 && Tetrar.R == 16 && 3 in sizes && 5 in sizes
        return Result("Its own look", ok, "well ${Tetrar.C} x ${Tetrar.R}, shapes of ${sizes.sorted().joinToString("/")} cells")
    }
    fun dropLocks(): Result {
        val g = Tetrar(1); g.spawn(0); g.drop()
        val filled = g.well.count { it != 0 }
        return Result("Drop lays the piece", filled == 3 && g.score >= 2, "$filled cells on the floor, score ${g.score}")
    }
    fun rowClears(): Result {
        val g = Tetrar(2); g.fillRow(Tetrar.R - 1, setOf(3, 4, 5)); g.spawn(0); g.slideTo(3); g.drop()
        repeat(30) { g.step(1f / 60f) }
        val bottomEmpty = (0 until Tetrar.C).all { g.at(it, Tetrar.R - 1) == 0 }
        return Result("Full row clears", g.lines == 1 && g.score >= 100 && bottomEmpty, "lines ${g.lines}, score ${g.score}")
    }
    fun turns(): Result {
        val g = Tetrar(3); g.spawn(0); val before = g.cells.copyOf(); g.rotate()
        return Result("Tap turns", !before.contentEquals(g.cells), "the 3-in-a-row stands up")
    }
    fun stackedOut(): Result {
        val g = Tetrar(4); var n = 0
        while (!g.over && n < 400) { g.drop(); repeat(20) { g.step(1f / 60f) }; n++ }
        return Result("Stacked out", g.over, "game ends when a new piece cannot fit ($n pieces)")
    }
}

object PingbarChecks {
    private fun run(g: Pingbar, s: Float, until: (Pingbar) -> Boolean = { false }): Float {
        var t = 0f; while (t < s && !g.over && !until(g)) { g.step(1f / 120f); t += 1f / 120f }; return t
    }
    fun plunger(): Result {
        val g = Pingbar(1); val ok = g.launch()
        run(g, 0.6f)
        return Result("Plunger", ok && !g.inLane && g.y < 300f, "ball shot up the lane to y ${g.y.toInt()}")
    }
    fun rampUp(): Result {
        val g = Pingbar(2); g.launch(); g.x = 180f; g.y = 330f; g.vx = 0f; g.vy = -1100f
        val t = run(g, 1.5f) { it.level == Pingbar.DECK }
        return Result("Ramp to the 2nd floor", g.level == Pingbar.DECK && g.score >= 500, "middle ramp: on the deck after ${"%.2f".format(t)} s, +${g.score}")
    }
    fun rampDown(): Result {
        val g = Pingbar(3); g.launch(); g.level = Pingbar.DECK; g.x = 180f; g.y = 120f; g.vx = 0f; g.vy = 50f
        val t = run(g, 3f) { it.level == Pingbar.LOWER }
        return Result("Back down a ramp", g.level == Pingbar.LOWER && g.y > 300f, "rolled down to the lower floor in ${"%.2f".format(t)} s")
    }
    fun drain(): Result {
        val g = Pingbar(4); var drains = 0
        while (!g.over && drains < 10) { g.launch(); g.x = 180f; g.y = 600f; g.vx = 0f; g.vy = 300f; run(g, 2f) { it.inLane || it.over }; drains++ }
        return Result("Three balls", g.over && g.balls == 0, "game over after 3 balls down the middle")
    }
    fun staysInside(): Result {
        val r = java.util.Random(9)
        for (s in 0 until 10) {
            val g = Pingbar(50L + s); g.launch(); var t = 0f
            while (t < 40f && !g.over) {
                if (g.inLane) g.launch()
                g.flip(0, r.nextFloat() < 0.3f); g.flip(1, r.nextFloat() < 0.3f)
                g.step(1f / 120f); t += 1f / 120f
                if (g.x < 0f || g.x > Pingbar.FW || g.y < 0f) return Result("Ball stays on the table", false, "seed ${50 + s}: ${g.x.toInt()}, ${g.y.toInt()} level ${g.level}")
            }
        }
        return Result("Ball stays on the table", true, "10 random games, 40 s each, never outside the shell")
    }
}
