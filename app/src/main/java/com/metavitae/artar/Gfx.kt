package com.metavitae.artar

import android.opengl.GLES20
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Everything drawn on the table, in FIELD UNITS: x across, y from the far end (0) to you (640), h = height.
 * Pieces are lit 3D shapes (box, ball, cylinder) that also glow: a bright core plus a phosphor halo on the table
 * under them. Calm parts (the plate, edge lines) are flat. No blur pass: cheap enough for the POCO.
 */
object Gfx {
    var error: String? = null
    /** founder, Nov 27: "more brilliance" — every glow 35 % stronger (pieces only; the calm menus never glow) */
    const val BRIGHT = 1.35f
    private var flat = 0; private var glow = 0; private var lit = 0
    // cached places in the shaders (hundreds of draws a frame)
    private var fM = 0; private var fR = 0; private var fH = 0; private var fCol = 0; private var fC = 0
    private var gM = 0; private var gR = 0; private var gG = 0; private var gCol = 0; private var gA = 0; private var gH = 0; private var gC = 0
    private var lM = 0; private var lN = 0; private var lCol = 0; private var lE = 0; private var lA = 0; private var lP = 0; private var lNo = 0
    private val corners: FloatBuffer = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private lateinit var cube: Mesh; private lateinit var sphere: Mesh; private lateinit var cyl: Mesh

    private class Mesh(val data: FloatBuffer, val count: Int)

    /** field units -> clip space, set once a frame by the Stage */
    val base = FloatArray(16)
    private val local = FloatArray(16); private val rot = FloatArray(16); private val nm = FloatArray(16); private val mvp = FloatArray(16); private val tmp = FloatArray(16)

    fun init() {
        flat = program(
            "uniform mat4 m; uniform vec4 r; uniform float h; attribute vec2 c; void main(){ vec2 p = r.xy + c * r.zw; gl_Position = m * vec4(p.x, h, p.y, 1.0); }",
            "precision mediump float; uniform vec4 col; void main(){ gl_FragColor = col; }")
        glow = program(
            "uniform mat4 m; uniform vec4 r; uniform float g; uniform float h; attribute vec2 c; varying vec2 v; void main(){ vec2 e = c * (r.zw + vec2(g)); v = e; vec2 p = r.xy + e; gl_Position = m * vec4(p.x, h, p.y, 1.0); }",
            """precision mediump float; uniform vec4 r; uniform float g; uniform vec3 col; uniform float a; varying vec2 v;
            void main(){
              vec2 q = abs(v) - r.zw;
              float d = length(max(q, 0.0));
              float inside = 1.0 - smoothstep(0.0, 1.2, d);
              float deep = clamp(-max(q.x, q.y) / max(min(r.z, r.w), 0.5), 0.0, 1.0);
              vec3 core = mix(col, vec3(1.0), 0.4 + 0.5 * deep);
              // 0.3.0 brighter: a tight hot halo plus a wide soft one
              float halo = (exp(-3.0 * d / g) * 0.95 + exp(-1.1 * d / g) * 0.35) * (1.0 - inside);
              vec3 rgb = (core * inside * 1.15 + col * halo) * a;
              gl_FragColor = vec4(rgb, max(rgb.r, max(rgb.g, rgb.b)));
            }""")
        lit = program(
            "uniform mat4 m; uniform mat4 n; attribute vec3 p; attribute vec3 q; varying vec3 vn; varying float vh; void main(){ gl_Position = m * vec4(p, 1.0); vn = (n * vec4(q, 0.0)).xyz; vh = p.y; }",
            """precision mediump float; uniform vec3 col; uniform float e; uniform float a; varying vec3 vn; varying float vh;
            void main(){
              vec3 nn = normalize(vn);
              float d = max(dot(nn, normalize(vec3(-0.35, 1.0, 0.55))), 0.0);
              float rim = pow(1.0 - abs(nn.y), 2.0) * (0.3 + 0.5 * e);
              vec3 c = col * (0.45 + 0.6 * d) + col * rim;
              c = mix(c, vec3(1.0), e * 0.5) + col * e * 0.6;
              gl_FragColor = vec4(c * a, a);
            }""")
        fM = u(flat, "m"); fR = u(flat, "r"); fH = u(flat, "h"); fCol = u(flat, "col"); fC = GLES20.glGetAttribLocation(flat, "c")
        gM = u(glow, "m"); gR = u(glow, "r"); gG = u(glow, "g"); gCol = u(glow, "col"); gA = u(glow, "a"); gH = u(glow, "h"); gC = GLES20.glGetAttribLocation(glow, "c")
        lM = u(lit, "m"); lN = u(lit, "n"); lCol = u(lit, "col"); lE = u(lit, "e"); lA = u(lit, "a")
        lP = GLES20.glGetAttribLocation(lit, "p"); lNo = GLES20.glGetAttribLocation(lit, "q")
        cube = cubeMesh(); sphere = sphereMesh(12, 8); cyl = cylMesh(16)
    }
    private fun u(p: Int, n: String) = GLES20.glGetUniformLocation(p, n)

    // ---------------------------------------------------------------- modes
    /** flat things on the table: no depth */
    fun modeFlat() { GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false); GLES20.glEnable(GLES20.GL_BLEND) }
    /** solid 3D pieces */
    fun modeSolid() { GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthFunc(GLES20.GL_LEQUAL); GLES20.glDepthMask(true); GLES20.glEnable(GLES20.GL_BLEND) }
    /** see-through and light: behind solid pieces, never hiding them */
    fun modeLight() { GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false); GLES20.glEnable(GLES20.GL_BLEND) }
    fun clearDepth() { GLES20.glDepthMask(true); GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT) }

    // ---------------------------------------------------------------- flat and glow
    /** A calm flat rectangle lying at height h; centre (cx, cy), half sizes. */
    fun plate(cx: Float, cy: Float, hx: Float, hy: Float, rgb: Int, alpha: Float, h: Float = 0f, m: FloatArray = base) {
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(flat)
        GLES20.glUniformMatrix4fv(fM, 1, false, m, 0)
        GLES20.glUniform4f(fR, cx, cy, hx, hy); GLES20.glUniform1f(fH, h)
        val a = alpha.coerceIn(0f, 1f)
        GLES20.glUniform4f(fCol, r(rgb) * a, g(rgb) * a, b(rgb) * a, a)
        quad(fC)
    }
    /** Phosphor light lying at height h: a glowing rectangle and its halo (added on top). */
    fun glow(cx: Float, cy: Float, hx: Float, hy: Float, halo: Float, rgb: Int, alpha: Float, h: Float = 0.3f, m: FloatArray = base) {
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUseProgram(glow)
        GLES20.glUniformMatrix4fv(gM, 1, false, m, 0)
        GLES20.glUniform4f(gR, cx, cy, hx, hy); GLES20.glUniform1f(gG, halo); GLES20.glUniform1f(gH, h)
        GLES20.glUniform3f(gCol, r(rgb), g(rgb), b(rgb)); GLES20.glUniform1f(gA, alpha * BRIGHT)
        quad(gC)
    }
    private val wallM = FloatArray(16)
    /** The same light on an upright wall at field row y, facing you: (cx, ch) = across and height. */
    fun wallGlow(cx: Float, ch: Float, y: Float, hx: Float, hh: Float, halo: Float, rgb: Int, alpha: Float) {
        Matrix.translateM(tmp.also { System.arraycopy(base, 0, it, 0, 16) }, 0, 0f, 0f, y)
        Matrix.rotateM(tmp, 0, -90f, 1f, 0f, 0f)
        // after the turn, the glow's second axis points up; its "y" is height
        System.arraycopy(tmp, 0, wallM, 0, 16)
        glow(cx, ch, hx, hh, halo, rgb, alpha, 0f, wallM)
    }
    fun wallPlate(cx: Float, ch: Float, y: Float, hx: Float, hh: Float, rgb: Int, alpha: Float) {
        Matrix.translateM(tmp.also { System.arraycopy(base, 0, it, 0, 16) }, 0, 0f, 0f, y)
        Matrix.rotateM(tmp, 0, -90f, 1f, 0f, 0f)
        System.arraycopy(tmp, 0, wallM, 0, 16)
        plate(cx, ch, hx, hh, rgb, alpha, 0f, wallM)
    }

    // ---------------------------------------------------------------- 3D pieces
    /** A lit box centred at (x, h, y), half sizes (hx across, hh up, hy along); ry turns it on the table (degrees), rx tips it. */
    fun box(x: Float, h: Float, y: Float, hx: Float, hh: Float, hy: Float, rgb: Int, e: Float, a: Float = 1f, ry: Float = 0f, rx: Float = 0f) =
        solid(cube, x, h, y, hx, hh, hy, rgb, e, a, ry, rx)
    fun ball(x: Float, h: Float, y: Float, r: Float, rgb: Int, e: Float, a: Float = 1f) = solid(sphere, x, h, y, r, r, r, rgb, e, a, 0f, 0f)
    /** An upright cylinder: radius r, half height hh. */
    fun cylinder(x: Float, h: Float, y: Float, r: Float, hh: Float, rgb: Int, e: Float, a: Float = 1f) = solid(cyl, x, h, y, r, hh, r, rgb, e, a, 0f, 0f)

    /** A box from (x1, y1) to (x2, y2) on the table: a wall or a rail. */
    fun bar(x1: Float, y1: Float, x2: Float, y2: Float, thick: Float, h0: Float, hh: Float, rgb: Int, e: Float, a: Float = 1f) {
        val dx = x2 - x1; val dy = y2 - y1; val l = kotlin.math.hypot(dx, dy)
        box((x1 + x2) / 2, h0 + hh, (y1 + y2) / 2, l / 2 + thick / 2, hh, thick / 2, rgb, e, a, -Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()).toFloat())
    }

    private fun solid(mesh: Mesh, x: Float, h: Float, y: Float, sx: Float, sy: Float, sz: Float, rgb: Int, e: Float, a: Float, ry: Float, rx: Float) {
        Matrix.setIdentityM(rot, 0)
        if (ry != 0f) Matrix.rotateM(rot, 0, ry, 0f, 1f, 0f)
        if (rx != 0f) Matrix.rotateM(rot, 0, rx, 1f, 0f, 0f)
        Matrix.setIdentityM(local, 0); Matrix.translateM(local, 0, x, h, y)
        Matrix.multiplyMM(tmp, 0, local, 0, rot, 0)
        Matrix.scaleM(tmp, 0, sx, sy, sz)
        Matrix.multiplyMM(mvp, 0, base, 0, tmp, 0)
        System.arraycopy(rot, 0, nm, 0, 16); Matrix.scaleM(nm, 0, 1f / sx, 1f / sy, 1f / sz)
        if (a >= 0.999f) GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA) else GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUseProgram(lit)
        GLES20.glUniformMatrix4fv(lM, 1, false, mvp, 0); GLES20.glUniformMatrix4fv(lN, 1, false, nm, 0)
        GLES20.glUniform3f(lCol, r(rgb), g(rgb), b(rgb)); GLES20.glUniform1f(lE, e); GLES20.glUniform1f(lA, a)
        mesh.data.position(0)
        GLES20.glVertexAttribPointer(lP, 3, GLES20.GL_FLOAT, false, 24, mesh.data); GLES20.glEnableVertexAttribArray(lP)
        mesh.data.position(3)
        GLES20.glVertexAttribPointer(lNo, 3, GLES20.GL_FLOAT, false, 24, mesh.data); GLES20.glEnableVertexAttribArray(lNo)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count)
        GLES20.glDisableVertexAttribArray(lP); GLES20.glDisableVertexAttribArray(lNo)
    }

    private fun quad(at: Int) {
        corners.position(0)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, corners); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(at)
    }

    // ---------------------------------------------------------------- shapes (position + normal)
    private fun cubeMesh(): Mesh {
        val v = ArrayList<Float>()
        fun face(nx: Float, ny: Float, nz: Float, a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray) {
            for (p in arrayOf(a, b, c, a, c, d)) { v.add(p[0]); v.add(p[1]); v.add(p[2]); v.add(nx); v.add(ny); v.add(nz) }
        }
        val p = { x: Float, y: Float, z: Float -> floatArrayOf(x, y, z) }
        face(0f, 1f, 0f, p(-1f, 1f, -1f), p(-1f, 1f, 1f), p(1f, 1f, 1f), p(1f, 1f, -1f))
        face(0f, -1f, 0f, p(-1f, -1f, -1f), p(1f, -1f, -1f), p(1f, -1f, 1f), p(-1f, -1f, 1f))
        face(0f, 0f, 1f, p(-1f, -1f, 1f), p(1f, -1f, 1f), p(1f, 1f, 1f), p(-1f, 1f, 1f))
        face(0f, 0f, -1f, p(-1f, -1f, -1f), p(-1f, 1f, -1f), p(1f, 1f, -1f), p(1f, -1f, -1f))
        face(1f, 0f, 0f, p(1f, -1f, -1f), p(1f, 1f, -1f), p(1f, 1f, 1f), p(1f, -1f, 1f))
        face(-1f, 0f, 0f, p(-1f, -1f, -1f), p(-1f, -1f, 1f), p(-1f, 1f, 1f), p(-1f, 1f, -1f))
        return Mesh(buf(v.toFloatArray()), v.size / 6)
    }
    private fun sphereMesh(seg: Int, rings: Int): Mesh {
        val v = ArrayList<Float>()
        fun pt(i: Int, j: Int) { val th = Math.PI * j / rings; val ph = 2 * Math.PI * i / seg
            val x = (sin(th) * cos(ph)).toFloat(); val y = cos(th).toFloat(); val z = (sin(th) * sin(ph)).toFloat()
            v.add(x); v.add(y); v.add(z); v.add(x); v.add(y); v.add(z) }
        for (j in 0 until rings) for (i in 0 until seg) { pt(i, j); pt(i, j + 1); pt(i + 1, j + 1); pt(i, j); pt(i + 1, j + 1); pt(i + 1, j) }
        return Mesh(buf(v.toFloatArray()), v.size / 6)
    }
    private fun cylMesh(seg: Int): Mesh {
        val v = ArrayList<Float>()
        fun add(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float) { v.add(x); v.add(y); v.add(z); v.add(nx); v.add(ny); v.add(nz) }
        for (i in 0 until seg) {
            val a0 = 2 * Math.PI * i / seg; val a1 = 2 * Math.PI * (i + 1) / seg
            val c0 = cos(a0).toFloat(); val s0 = sin(a0).toFloat(); val c1 = cos(a1).toFloat(); val s1 = sin(a1).toFloat()
            add(c0, -1f, s0, c0, 0f, s0); add(c1, 1f, s1, c1, 0f, s1); add(c1, -1f, s1, c1, 0f, s1)
            add(c0, -1f, s0, c0, 0f, s0); add(c0, 1f, s0, c0, 0f, s0); add(c1, 1f, s1, c1, 0f, s1)
            add(0f, 1f, 0f, 0f, 1f, 0f); add(c1, 1f, s1, 0f, 1f, 0f); add(c0, 1f, s0, 0f, 1f, 0f)
        }
        return Mesh(buf(v.toFloatArray()), v.size / 6)
    }

    fun r(c: Int) = ((c shr 16) and 255) / 255f
    fun g(c: Int) = ((c shr 8) and 255) / 255f
    fun b(c: Int) = (c and 255) / 255f

    fun buf(f: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(f.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(f); position(0) }
    fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, src); GLES20.glCompileShader(it)
            val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) error = GLES20.glGetShaderInfoLog(it)
        }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it) }
    }
}
