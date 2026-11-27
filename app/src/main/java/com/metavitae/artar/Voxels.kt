package com.metavitae.artar

import kotlin.math.PI
import kotlin.math.sin

/**
 * Score screens made of pixel cubes: 8-bit letters, drawn as lit 3D cubes (N64 style).
 * When a value changes, its cubes blow in on a gust from the left and from all around and click into place
 * (founder, Nov 27: scores show up the UI's way, in each game's own glow). Everything here runs on the GL thread.
 */
class Voxels(slots: Int) {
    companion object {
        /** 5 x 7 letters, each row 5 bits, top row first */
        val FONT: Map<Char, IntArray> = mapOf(
            '0' to intArrayOf(14, 17, 19, 21, 25, 17, 14),
            '1' to intArrayOf(4, 12, 4, 4, 4, 4, 14),
            '2' to intArrayOf(14, 17, 1, 2, 4, 8, 31),
            '3' to intArrayOf(30, 1, 1, 14, 1, 1, 30),
            '4' to intArrayOf(2, 6, 10, 18, 31, 2, 2),
            '5' to intArrayOf(31, 16, 30, 1, 1, 17, 14),
            '6' to intArrayOf(6, 8, 16, 30, 17, 17, 14),
            '7' to intArrayOf(31, 1, 2, 4, 8, 8, 8),
            '8' to intArrayOf(14, 17, 17, 14, 17, 17, 14),
            '9' to intArrayOf(14, 17, 17, 15, 1, 2, 12),
            'A' to intArrayOf(14, 17, 17, 31, 17, 17, 17),
            'B' to intArrayOf(30, 17, 17, 30, 17, 17, 30),
            'C' to intArrayOf(14, 17, 16, 16, 16, 17, 14),
            'D' to intArrayOf(30, 17, 17, 17, 17, 17, 30),
            'E' to intArrayOf(31, 16, 16, 30, 16, 16, 31),
            'F' to intArrayOf(31, 16, 16, 30, 16, 16, 16),
            'G' to intArrayOf(14, 17, 16, 23, 17, 17, 15),
            'H' to intArrayOf(17, 17, 17, 31, 17, 17, 17),
            'I' to intArrayOf(14, 4, 4, 4, 4, 4, 14),
            'J' to intArrayOf(7, 2, 2, 2, 2, 18, 12),
            'K' to intArrayOf(17, 18, 20, 24, 20, 18, 17),
            'L' to intArrayOf(16, 16, 16, 16, 16, 16, 31),
            'M' to intArrayOf(17, 27, 21, 21, 17, 17, 17),
            'N' to intArrayOf(17, 17, 25, 21, 19, 17, 17),
            'O' to intArrayOf(14, 17, 17, 17, 17, 17, 14),
            'P' to intArrayOf(30, 17, 17, 30, 16, 16, 16),
            'Q' to intArrayOf(14, 17, 17, 17, 21, 18, 13),
            'R' to intArrayOf(30, 17, 17, 30, 20, 18, 17),
            'S' to intArrayOf(15, 16, 16, 14, 1, 1, 30),
            'T' to intArrayOf(31, 4, 4, 4, 4, 4, 4),
            'U' to intArrayOf(17, 17, 17, 17, 17, 17, 14),
            'V' to intArrayOf(17, 17, 17, 17, 17, 10, 4),
            'W' to intArrayOf(17, 17, 17, 21, 21, 21, 10),
            'X' to intArrayOf(17, 17, 10, 4, 10, 17, 17),
            'Y' to intArrayOf(17, 17, 10, 4, 4, 4, 4),
            'Z' to intArrayOf(31, 1, 2, 4, 8, 16, 31),
            ':' to intArrayOf(0, 4, 4, 0, 4, 4, 0),
            '+' to intArrayOf(0, 4, 4, 31, 4, 4, 0),
            '-' to intArrayOf(0, 0, 0, 31, 0, 0, 0),
            '.' to intArrayOf(0, 0, 0, 0, 0, 12, 12),
            '!' to intArrayOf(4, 4, 4, 4, 4, 0, 4),
            'x' to intArrayOf(0, 0, 17, 10, 4, 10, 17),
            '*' to intArrayOf(0, 10, 31, 31, 14, 4, 0)
        )
        const val GUST_MS = 620f
        private fun hash(a: Int, b: Int, c: Int): Float {
            var h = a * 73856093 xor b * 19349663 xor c * 83492791
            h = (h xor (h ushr 13)) * 1274126177
            return ((h ushr 8) and 0xFFFF) / 65535f
        }
    }
    private val text = Array(slots) { "" }
    /** when each letter of each slot last changed (ms) */
    private val since = Array(slots) { LongArray(24) }
    var motion = true

    fun set(slot: Int, s: String, now: Long) {
        val old = text[slot]
        if (old == s) return
        val t = since[slot]
        for (i in 0 until minOf(s.length, t.size)) if (i >= old.length || old[i] != s[i]) t[i] = now
        text[slot] = s
    }
    /** Every letter of the slot blows in again (a new screen). */
    fun gust(slot: Int, now: Long) { since[slot].fill(now) }
    /** True while any cube of this slot is still flying. */
    fun flying(slot: Int, now: Long) = since[slot].any { now - it < GUST_MS + 400 }

    /**
     * Draws one slot. upright = standing like a screen at field row y (facing you); else lying on the table.
     * x, h, y = the text's centre; u = one pixel's size in field units; align -1 left, 0 centre, 1 right.
     */
    fun draw(slot: Int, now: Long, x: Float, h: Float, y: Float, u: Float, rgb: Int, upright: Boolean = true, align: Int = 0, e: Float = 0.55f) {
        val s = text[slot]; if (s.isEmpty()) return
        val w = s.length * 6 - 1
        val left = when (align) { -1 -> x; 1 -> x - w * u; else -> x - w * u / 2f }
        val half = u * 0.42f
        for ((i, ch) in s.withIndex()) {
            val g = FONT[ch] ?: continue
            val t0 = since[slot][i.coerceAtMost(since[slot].size - 1)]
            for (row in 0 until 7) for (col in 0 until 5) {
                if ((g[row] shr (4 - col)) and 1 == 0) continue
                val px = left + (i * 6 + col) * u + u / 2
                // where it lands
                val tx: Float; val th: Float; val ty: Float
                if (upright) { tx = px; th = h + (3 - row) * u; ty = y } else { tx = px; th = h + half; ty = y + (row - 3) * u }
                // the gust: the wind sweeps left to right, a few cubes come from all around
                val k = i * 35 + row * 5 + col
                val delay = (i * 6 + col).toFloat() / w.coerceAtLeast(1) * 260f + hash(slot, k, 1) * 140f
                val p = if (!motion) 1f else ((now - t0 - delay) / GUST_MS).coerceIn(0f, 1f)
                if (p <= 0f) continue
                val q = 1f - (1f - p) * (1f - p) * (1f - p)
                val around = hash(slot, k, 2) < 0.3f
                val sx: Float; val sh: Float; val sy: Float
                if (around) {
                    val a = hash(slot, k, 3) * 2f * PI.toFloat(); val r = 160f + hash(slot, k, 4) * 140f
                    sx = tx + kotlin.math.cos(a) * r; sh = th + (hash(slot, k, 5) - 0.3f) * 160f; sy = ty + sin(a) * r * 0.6f
                } else {
                    sx = tx - 220f - hash(slot, k, 6) * 220f; sh = th + 30f + hash(slot, k, 7) * 120f; sy = ty + (hash(slot, k, 8) - 0.5f) * 140f
                }
                val bulge = sin(PI.toFloat() * p) * 26f * (1f - p)
                val cx = sx + (tx - sx) * q; val ch = sh + (th - sh) * q + bulge; val cy = sy + (ty - sy) * q
                val sc = half * (0.55f + 0.45f * q)
                val spin = (1f - q) * 540f * (if (hash(slot, k, 9) < 0.5f) 1 else -1)
                Gfx.box(cx, ch, cy, sc, sc, sc, rgb, e + 0.45f * (1f - q), 1f, spin, spin * 0.5f)
            }
        }
    }
}
