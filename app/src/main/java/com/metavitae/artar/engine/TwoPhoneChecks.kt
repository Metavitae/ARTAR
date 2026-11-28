package com.metavitae.artar.engine

import com.metavitae.artar.engine.Checks.Result

/** Two phones (Nov 27): the friend's copy of a field must match the player's, and races must start the same. */
object TwoPhoneChecks {
    fun breakarCopy(): Result {
        val a = Breakar(7); a.launch(); repeat(600) { a.setPad(a.balls.firstOrNull()?.x ?: 180f); a.step(1f / 60f); if (a.stuck) a.launch() }
        val b = Breakar(99); b.load(a.save())
        val same = a.score == b.score && a.lives == b.lives && a.level == b.level && a.bricks.map { it.hp } == b.bricks.map { it.hp } && a.balls.size == b.balls.size
        return Result("BLOCK BREAKAR friend's copy", same, "score ${b.score}, ${b.bricksLeft()} bricks, ${b.balls.size} ball(s) copied")
    }
    fun tetrarSameSeed(): Result {
        val a = Tetrar(42); val b = Tetrar(42); var same = true
        repeat(30) { if (!a.cells.contentEquals(b.cells)) same = false; a.drop(); b.drop(); repeat(40) { a.step(0.05f); b.step(0.05f) } }
        return Result("TETRAR race: same pieces", same, "two wells with one seed got the same 30 pieces")
    }
    fun tetrarCopy(): Result {
        val a = Tetrar(3); repeat(12) { a.slideTo(it % 9); a.drop(); repeat(30) { a.step(0.05f) } }
        val b = Tetrar(5); b.load(a.save())
        val same = a.well.contentEquals(b.well) && a.score == b.score && a.lines == b.lines && a.cells.contentEquals(b.cells)
        return Result("TETRAR friend's copy", same, "well, piece, score ${b.score} copied")
    }
    fun pingbarCopy(): Result {
        val a = Pingbar(1); a.launch(); repeat(200) { a.step(1f / 60f) }
        val b = Pingbar(2); b.load(a.save())
        val same = kotlin.math.abs(a.x - b.x) < 1.5f && kotlin.math.abs(a.y - b.y) < 1.5f && a.score == b.score && a.ballNo == b.ballNo
        return Result("PINGBAR watcher's copy", same, "ball at ${b.x.toInt()},${b.y.toInt()}, score ${b.score}")
    }
}
