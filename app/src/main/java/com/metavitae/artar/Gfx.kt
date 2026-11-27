package com.metavitae.artar

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * The two ways a piece is drawn on the table, in field units on the table top (y = 0):
 * flat = calm (the dark plate, the field lines), glow = phosphor (coloured halo, white-hot core), added on top.
 * No blur pass: cheap enough for the POCO.
 */
object Gfx {
    private var flat = 0; private var glow = 0
    private val corners: FloatBuffer = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    var error: String? = null

    fun init() {
        flat = program(
            "uniform mat4 m; uniform vec4 r; attribute vec2 c; void main(){ vec2 p = r.xy + c * r.zw; gl_Position = m * vec4(p.x, 0.0, p.y, 1.0); }",
            "precision mediump float; uniform vec4 col; void main(){ gl_FragColor = col; }")
        glow = program(
            "uniform mat4 m; uniform vec4 r; uniform float g; attribute vec2 c; varying vec2 v; void main(){ vec2 e = c * (r.zw + vec2(g)); v = e; vec2 p = r.xy + e; gl_Position = m * vec4(p.x, 0.0, p.y, 1.0); }",
            """precision mediump float; uniform vec4 r; uniform float g; uniform vec3 col; uniform float a; varying vec2 v;
            void main(){
              vec2 q = abs(v) - r.zw;
              float d = length(max(q, 0.0));
              float inside = 1.0 - smoothstep(0.0, 1.2, d);
              float deep = clamp(-max(q.x, q.y) / max(min(r.z, r.w), 0.5), 0.0, 1.0);
              vec3 core = mix(col, vec3(1.0), 0.45 + 0.5 * deep);
              float halo = exp(-3.2 * d / g) * 0.75 * (1.0 - inside);
              vec3 rgb = (core * inside + col * halo) * a;
              gl_FragColor = vec4(rgb, max(rgb.r, max(rgb.g, rgb.b)));
            }""")
    }

    /** Calm: a filled rectangle, centre (cx, cy) and half sizes (hx, hy) in field units; colour 0xRRGGBB and alpha. */
    fun flat(m: FloatArray, cx: Float, cy: Float, hx: Float, hy: Float, rgb: Int, alpha: Float) {
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUseProgram(flat)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(flat, "m"), 1, false, m, 0)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(flat, "r"), cx, cy, hx, hy)
        val a = alpha.coerceIn(0f, 1f)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(flat, "col"), r(rgb) * a, g(rgb) * a, b(rgb) * a, a)
        quad(flat)
    }

    /** Phosphor: the piece glows; halo = how far the light reaches, in field units; alpha fades trails. */
    fun glow(m: FloatArray, cx: Float, cy: Float, hx: Float, hy: Float, halo: Float, rgb: Int, alpha: Float) {
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE)
        GLES20.glUseProgram(glow)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(glow, "m"), 1, false, m, 0)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(glow, "r"), cx, cy, hx, hy)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(glow, "g"), halo)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(glow, "col"), r(rgb), g(rgb), b(rgb))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(glow, "a"), alpha)
        quad(glow)
    }

    private fun quad(p: Int) {
        val at = GLES20.glGetAttribLocation(p, "c")
        corners.position(0)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, corners); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(at)
    }

    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f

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
