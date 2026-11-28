package com.metavitae.artar.engine

/**
 * TETRAR's rules (falling shapes), plain Kotlin. An original look, NOT the protected one (Chat, Nov 27):
 * a 9 x 16 well, a piece set mixing 3-, 4- and 5-cell shapes, one hue per level, no ghost piece, no next-piece box.
 */
class Tetrar(seed: Long = System.nanoTime()) {
    companion object {
        const val C = 9; const val R = 16
        /** cells as x0,y0,x1,y1,... */
        val SHAPES = arrayOf(
            intArrayOf(0, 0, 1, 0, 2, 0), intArrayOf(0, 0, 1, 0, 0, 1), intArrayOf(0, 0, 1, 0, 0, 1, 1, 1), intArrayOf(0, 0, 1, 0, 2, 0, 1, 1),
            intArrayOf(1, 0, 2, 0, 0, 1, 1, 1), intArrayOf(0, 0, 1, 0, 1, 1, 2, 1), intArrayOf(0, 0, 0, 1, 0, 2, 1, 2), intArrayOf(1, 0, 1, 1, 1, 2, 0, 2),
            intArrayOf(0, 0, 1, 0, 2, 0, 3, 0), intArrayOf(1, 0, 0, 1, 1, 1, 2, 1, 1, 2))
        val POINTS = intArrayOf(0, 100, 300, 600, 1000, 1500)
    }
    private val rnd = java.util.Random(seed)
    /** row-major, 0 = empty, else the level the cell was laid in (its hue) */
    val well = IntArray(R * C)
    var cells = IntArray(0); private set
    var cx = 0; private set
    var cy = 0; private set
    var score = 0; private set
    var lines = 0; private set
    var level = 1; private set
    var over = false; private set
    val flashRows = ArrayList<Int>()
    private var ft = 0f; private var fall = 0f
    val events = ArrayList<String>()

    init { spawn() }

    fun at(x: Int, y: Int) = well[y * C + x]
    fun interval() = maxOf(0.12f, 0.8f - (level - 1) * 0.07f)

    fun spawn(shape: Int = rnd.nextInt(SHAPES.size)) {
        cells = SHAPES[shape].copyOf(); cx = C / 2 - 1; cy = 0
        if (hit(cells, cx, cy)) { over = true; events.add("over") }
    }
    fun hit(c: IntArray, x: Int, y: Int): Boolean {
        var i = 0
        while (i < c.size) { val X = x + c[i]; val Y = y + c[i + 1]; if (X < 0 || X >= C || Y >= R || (Y >= 0 && well[Y * C + X] != 0)) return true; i += 2 }
        return false
    }
    fun busy() = flashRows.isNotEmpty() || over

    fun rotate() {
        if (busy()) return
        val n = IntArray(cells.size); var i = 0
        while (i < cells.size) { n[i] = -cells[i + 1]; n[i + 1] = cells[i]; i += 2 }
        var mx = Int.MAX_VALUE; var my = Int.MAX_VALUE; i = 0
        while (i < n.size) { mx = minOf(mx, n[i]); my = minOf(my, n[i + 1]); i += 2 }
        i = 0; while (i < n.size) { n[i] -= mx; n[i + 1] -= my; i += 2 }
        for (k in intArrayOf(0, -1, 1, -2, 2)) if (!hit(n, cx + k, cy)) { cells = n; cx += k; events.add("turn"); return }
    }
    /** Slide toward column x as far as it goes. */
    fun slideTo(x: Int) {
        if (busy()) return
        while (cx < x && !hit(cells, cx + 1, cy)) cx++
        while (cx > x && !hit(cells, cx - 1, cy)) cx--
    }
    fun drop() {
        if (busy()) return
        while (!hit(cells, cx, cy + 1)) { cy++; score += 2 }
        lock()
    }
    private fun lock() {
        var i = 0
        while (i < cells.size) { val y = cy + cells[i + 1]; if (y >= 0) well[y * C + cx + cells[i]] = level; i += 2 }
        events.add("lock")
        for (y in 0 until R) if ((0 until C).all { well[y * C + it] != 0 }) flashRows.add(y)
        if (flashRows.isNotEmpty()) {
            ft = 0.25f; score += POINTS[flashRows.size.coerceAtMost(5)] * level; lines += flashRows.size; events.add("row")
        } else spawn()
    }
    private fun clearRows() {
        for (y in flashRows.sorted()) {
            for (yy in y downTo 1) for (x in 0 until C) well[yy * C + x] = well[(yy - 1) * C + x]
            for (x in 0 until C) well[x] = 0
        }
        flashRows.clear()
        val nl = 1 + lines / 8
        if (nl > level) { level = nl; events.add("level") }
        spawn()
    }
    fun step(dt: Float) {
        if (over) return
        if (flashRows.isNotEmpty()) { ft -= dt; if (ft <= 0) clearRows(); return }
        fall += dt
        if (fall >= interval()) { fall = 0f; if (!hit(cells, cx, cy + 1)) cy++ else lock() }
    }
    /** Two phones: everything the friend's phone needs to draw this well. */
    fun save(): String = buildString {
        append(level).append(',').append(score).append(',').append(lines).append(',').append(if (over) 1 else 0).append(',').append(cx).append(',').append(cy).append(';')
        for (v in well) append(v.coerceIn(0, 35).toString(36)); append(';')
        cells.joinTo(this, ","); append(';'); flashRows.joinTo(this, ",")
    }
    fun load(s: String) {
        val p = s.split(';'); if (p.size < 4) return
        val a = p[0].split(',').map { it.toIntOrNull() ?: 0 }; if (a.size < 6) return
        level = a[0]; score = a[1]; lines = a[2]; over = a[3] == 1; cx = a[4]; cy = a[5]
        for (i in well.indices) well[i] = p[1].getOrNull(i)?.digitToIntOrNull(36) ?: 0
        cells = p[2].split(',').mapNotNull { it.toIntOrNull() }.toIntArray()
        flashRows.clear(); p[3].split(',').mapNotNull { it.toIntOrNull() }.forEach { flashRows.add(it) }
    }

    /** For checks: fill a row except the given columns. */
    fun fillRow(y: Int, except: Set<Int>) { for (x in 0 until C) well[y * C + x] = if (x in except) 0 else 1 }
}
