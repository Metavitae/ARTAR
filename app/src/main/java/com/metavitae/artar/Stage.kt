package com.metavitae.artar

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.metavitae.artar.engine.Pongar
import java.util.Locale
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The table and the game in one picture.
 * 8T (Google AR): the camera picture, the real table top found, ONE anchor holds the whole field; lost-table fix
 * copied from Classic Casino (keeps looking, puts the field back by itself, tap to put it back, each loss in the diary).
 * POCO (no Google AR): drawn over the camera picture at a fixed tilt; a tap says where the field goes (Classic Casino's way).
 * Two fingers change the size before and after placing (Six Suns GP's way). Runs on the GL thread; the screen talks to
 * it only through the @Volatile fields below.
 */
class Stage(private val a: ArenaActivity, val arOn: Boolean, size: Float) : GLSurfaceView.Renderer {
    companion object {
        /** Field length in metres (the long side, from you to the machine). */
        const val MIN_M = 0.3f
        const val MAX_M = 20f
        fun round(m: Float): Float = if (m < 3f) (m * 20).roundToInt() / 20f else if (m < 10f) (m * 2).roundToInt() / 2f else m.roundToInt().toFloat()
        fun label(m: Float): String = if (m < 1f) "${(m * 100).roundToInt()} cm" else if (m < 10f) String.format(Locale.US, "%.1f m", m) else String.format(Locale.US, "%.0f m", m)
        const val H_NONE = 0; const val H_SEARCH = 1; const val H_AIM = 2; const val H_TAP = 3; const val H_LOST = 4
        private const val HALO_WHITE = 0xB8D4FF
        private const val EDGE = 0x2A4470
        private const val TRAIL = 12
    }

    @Volatile var sizeM = size.coerceIn(MIN_M, MAX_M)
    @Volatile var paused = false
    @Volatile var placing = true; private set
    @Volatile private var tapAt: FloatArray? = null
    @Volatile private var moveAsked = false
    @Volatile private var newAsked = false
    @Volatile private var fx = 0f; @Volatile private var fy = 0f; @Volatile private var fingerDown = false

    fun tap(x: Float, y: Float) { tapAt = floatArrayOf(x, y) }
    fun finger(down: Boolean, x: Float = 0f, y: Float = 0f) { fx = x; fy = y; fingerDown = down }
    fun moveTable() { moveAsked = true }
    fun newMatch() { newAsked = true }

    // ---------------------------------------------------------------- Google AR
    private var session: Session? = null
    var failed: String? = null; private set
    private var camProg = 0; private var camTex = 0
    @Volatile private var geoSet = false
    private val ndc = Gfx.buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uv = Gfx.buf(FloatArray(8))
    private var anchor: Anchor? = null
    /** The direction from the field toward the player, on the table (set when the field is pinned). */
    private var faceX = 0f; private var faceZ = 1f
    private var lastCenter: FloatArray? = null
    private var lostSince = 0L; private var lostWhy = ""; private var lostLong = false; private var lastFind = 0L; private var haveLast = false

    fun resumeAr(): Boolean {
        if (session == null) {
            try {
                session = Session(a).also { s ->
                    val c = Config(s)
                    c.focusMode = Config.FocusMode.AUTO
                    c.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    c.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    c.lightEstimationMode = Config.LightEstimationMode.DISABLED
                    c.instantPlacementMode = Config.InstantPlacementMode.DISABLED
                    s.configure(c)
                }
            } catch (e: Exception) { failed = e.javaClass.simpleName; return false }
            geoSet = false
        }
        return try { session?.resume(); true } catch (e: Exception) { failed = e.javaClass.simpleName; false }
    }
    fun pauseAr() { runCatching { session?.pause() } }
    fun closeAr() { runCatching { session?.close() }; session = null }

    // ---------------------------------------------------------------- picture
    private var w = 1; private var h = 1
    private val viewM = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private val tableM = FloatArray(16); private val model = FloatArray(16); private val mvp = FloatArray(16)
    private val inv = FloatArray(16); private val v4 = FloatArray(4); private val r4 = FloatArray(4)
    /** POCO: where the field's middle is on the pretend table. */
    private var px = 0f; private var pz = 0f

    // ---------------------------------------------------------------- play
    private var game = Pongar()
    private var lastMs = 0L; private var playS = 0f
    private val ballT = FloatArray(TRAIL * 2); private var ballN = 0; private var ballHead = 0; private var lastTrail = 0L
    private val youT = FloatArray(6); private val cpuT = FloatArray(6); private var padN = 0
    private var sentYou = -1; private var sentCpu = -1; private var sentOver = false; private var sentHint = -1

    override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, if (arOn) 1f else 0f)
        if (arOn) {
            val t = IntArray(1); GLES20.glGenTextures(1, t, 0); camTex = t[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camTex)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            camProg = Gfx.program("attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v=t; gl_Position=vec4(p,0.0,1.0); }",
                "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; void main(){ gl_FragColor=vec4(texture2D(s,v).rgb,1.0); }")
        }
        Gfx.init()
        Gfx.error?.let { a.diary("a GL shader would not build: $it") }
    }

    override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) { w = width; h = height; GLES20.glViewport(0, 0, w, h); geoSet = false }

    override fun onDrawFrame(g: GL10?) {
        val now = SystemClock.uptimeMillis()
        val dt = if (lastMs == 0L) 0f else ((now - lastMs) / 1000f).coerceIn(0f, 0.05f)
        lastMs = now
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (newAsked) { newAsked = false; game = Pongar(); ballN = 0; padN = 0; playS = 0f; sentYou = -1; sentCpu = -1; sentOver = false }
        if (moveAsked) {
            moveAsked = false
            anchor?.detach(); anchor = null; lastCenter = null; haveLast = false; lostSince = 0L; lostLong = false
            placing = true; a.onPlacing()
        }
        val show = try { if (arOn) arFrame(now) else liteFrame() } catch (e: Exception) { false }
        report()
        if (!show) return

        // field units (360 x 640, you at y = 640) onto the table: x = right, z = toward you, ${sizeM} m long
        val s = sizeM / Pongar.FH
        System.arraycopy(tableM, 0, model, 0, 16)
        Matrix.scaleM(model, 0, s, s, s)
        Matrix.translateM(model, 0, -Pongar.FW / 2, 0f, -Pongar.FH / 2)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)

        if (!placing && !paused && !lostLong && !game.over) {
            if (fingerDown) onPlane(mvp, fx, fy)?.let { game.setYou(it[0]) }
            game.step(dt); playS += dt
            sounds()
            if (now - lastTrail >= 15) { lastTrail = now; trail() }
        }
        draw(now)
    }

    // ---------------------------------------------------------------- Google AR frame
    private fun arFrame(now: Long): Boolean {
        val s = session ?: return false
        if (!geoSet) { @Suppress("DEPRECATION") s.setDisplayGeometry(a.windowManager.defaultDisplay.rotation, w, h); geoSet = true }
        s.setCameraTextureName(camTex)
        val f = s.update()
        if (f.hasDisplayGeometryChanged()) { ndc.position(0); uv.position(0); f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, ndc, Coordinates2d.TEXTURE_NORMALIZED, uv) }
        if (f.timestamp != 0L) drawCamera()
        val cam = f.camera
        val tracking = cam.trackingState == TrackingState.TRACKING
        if (tracking) { cam.getViewMatrix(viewM, 0); cam.getProjectionMatrix(proj, 0, 0.03f, 100f); Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0) }
        val t = tapAt; tapAt = null

        if (placing) {
            if (!tracking) { hint(H_SEARCH); return false }
            if (t != null) {
                val hit = planeHit(f, t[0], t[1]) ?: planeHit(f, t[0], t[1], inside = false)
                if (pin(hit, cam)) { placing = false; a.onPlaced(); a.diary("placed on the table (Google AR) · ${label(sizeM)}") }
                else a.onMissed()
            }
            if (placing) {
                // the preview lies where the phone points, at the size the fingers set (Six Suns GP's way)
                val hit = planeHit(f, w / 2f, h * 0.55f) ?: planeHit(f, w / 2f, h * 0.55f, inside = false)
                if (hit == null) { hint(H_SEARCH); return false }
                val p = hit.hitPose; val c = cam.pose
                face(c.tx() - p.tx(), c.tz() - p.tz())
                setTable(p.tx(), p.ty(), p.tz())
                hint(H_AIM); return true
            }
        }

        // lost a while: a tap puts the field where you tap
        if (t != null && lostLong && tracking) {
            val hit = planeHit(f, t[0], t[1]) ?: planeHit(f, t[0], t[1], inside = false)
            if (pin(hit, cam)) lostWhy += " · put back by a tap" else a.onMissed()
        }
        // Google AR gave up on this anchor for good (a long loss resets its map): drop it and look for the table again
        anchor?.let { if (it.trackingState == TrackingState.STOPPED) { it.detach(); anchor = null; lostWhy += " · anchor stopped" } }
        val an = anchor
        if (!tracking || an == null || an.trackingState != TrackingState.TRACKING) {
            if (lostSince == 0L) {
                lostSince = now
                lostWhy = "camera ${cam.trackingState}" + (if (!tracking) " (${cam.trackingFailureReason})" else "") + ", anchor ${an?.trackingState ?: "none"}"
            }
            if (!lostLong && now - lostSince > 2500) { lostLong = true; a.diary("Google AR: lost the table: $lostWhy") }
            if (lostLong) hint(H_LOST)
            // the anchor is gone but the camera sees again: put the field back where it was last seen
            val c = lastCenter
            if (anchor == null && c != null && tracking && now - lastFind > 400) {
                lastFind = now
                if (pin(planeHit(f, c[0], c[1]), cam)) lostWhy += " · found again by itself"
            }
            // a short loss (a quick swing): the field stays where it was last seen, no jump
            return haveLast && !lostLong
        }
        if (lostSince != 0L) {
            val ms = now - lostSince
            if (ms > 1000) a.diary("Google AR: table back after ${String.format(Locale.US, "%.1f", ms / 1000f)} s ($lostWhy)")
            lostSince = 0L; lostLong = false; lostWhy = ""
        }
        val p = an.pose
        setTable(p.tx(), p.ty(), p.tz())
        lastCenter = toScreen(p.tx(), p.ty(), p.tz())
        haveLast = true
        hint(H_NONE)
        return true
    }

    private fun planeHit(frame: Frame, x: Float, y: Float, inside: Boolean = true): HitResult? = frame.hitTest(x, y).firstOrNull { r ->
        val tr = r.trackable
        tr is Plane && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING && tr.trackingState == TrackingState.TRACKING && (!inside || tr.isPoseInPolygon(r.hitPose))
    }

    /** ONE anchor holds the whole field, its near end facing the phone. False when there was nothing to pin to. */
    private fun pin(hit: HitResult?, cam: com.google.ar.core.Camera): Boolean {
        val made = hit?.let { h -> runCatching { session?.createAnchor(h.hitPose) }.getOrNull() } ?: return false
        anchor?.detach(); anchor = made
        val p = made.pose; val c = cam.pose
        face(c.tx() - p.tx(), c.tz() - p.tz())
        setTable(p.tx(), p.ty(), p.tz())
        lastCenter = null; haveLast = false
        return true
    }

    private fun face(dx: Float, dz: Float) {
        val l = sqrt(dx * dx + dz * dz)
        if (l < 1e-4f) return
        faceX = dx / l; faceZ = dz / l
    }

    /** The field's own frame on the table: x = right, y = up, z = toward the player. */
    private fun setTable(x: Float, y: Float, z: Float) {
        java.util.Arrays.fill(tableM, 0f)
        tableM[0] = faceZ; tableM[2] = -faceX
        tableM[5] = 1f
        tableM[8] = faceX; tableM[10] = faceZ
        tableM[12] = x; tableM[13] = y; tableM[14] = z; tableM[15] = 1f
    }

    private fun toScreen(x: Float, y: Float, z: Float): FloatArray? {
        v4[0] = x; v4[1] = y; v4[2] = z; v4[3] = 1f
        Matrix.multiplyMV(r4, 0, vp, 0, v4, 0)
        if (r4[3] <= 0.01f) return null
        return floatArrayOf((r4[0] / r4[3] + 1f) / 2f * w, (1f - r4[1] / r4[3]) / 2f * h)
    }

    private fun drawCamera() {
        GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false)
        GLES20.glUseProgram(camProg)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, camTex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(camProg, "s"), 0)
        val ap = GLES20.glGetAttribLocation(camProg, "p"); val at = GLES20.glGetAttribLocation(camProg, "t")
        ndc.position(0); uv.position(0)
        GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 0, ndc); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, uv); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(ap); GLES20.glDisableVertexAttribArray(at)
    }

    // ---------------------------------------------------------------- POCO frame (tap-to-place)
    private fun liteFrame(): Boolean {
        Matrix.perspectiveM(proj, 0, 60f, w / h.toFloat(), 0.02f, 200f)
        // as if the phone is held about 90 cm from the field's middle, looking down at it; the field sits low on the screen
        Matrix.setLookAtM(viewM, 0, 0f, 0.74f, 0.55f, 0f, 0f, -0.14f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
        val t = tapAt; tapAt = null
        if (t != null && placing) {
            onPlane(vp, t[0], t[1])?.let { px = it[0].coerceIn(-1.5f, 1.5f); pz = it[1].coerceIn(-3f, 0.4f) }
            placing = false; a.onPlaced(); a.diary("placed (tap-to-place) · ${label(sizeM)}")
        }
        faceX = 0f; faceZ = 1f
        setTable(px, 0f, pz)
        hint(if (placing) H_TAP else H_NONE)
        return true
    }

    /** Where a point on the screen lands on the table top (y = 0 of this matrix's space); null = above the horizon. */
    private fun onPlane(m: FloatArray, sx: Float, sy: Float): FloatArray? {
        if (!Matrix.invertM(inv, 0, m, 0)) return null
        val nx = 2f * sx / w - 1f; val ny = 1f - 2f * sy / h
        val near = un(nx, ny, -1f) ?: return null; val far = un(nx, ny, 1f) ?: return null
        val dy = far[1] - near[1]
        if (abs(dy) < 1e-7f) return null
        val t = -near[1] / dy
        if (t < 0f) return null
        return floatArrayOf(near[0] + t * (far[0] - near[0]), near[2] + t * (far[2] - near[2]))
    }
    private fun un(x: Float, y: Float, z: Float): FloatArray? {
        v4[0] = x; v4[1] = y; v4[2] = z; v4[3] = 1f
        Matrix.multiplyMV(r4, 0, inv, 0, v4, 0)
        if (abs(r4[3]) < 1e-9f) return null
        return floatArrayOf(r4[0] / r4[3], r4[1] / r4[3], r4[2] / r4[3])
    }

    // ---------------------------------------------------------------- drawing
    private fun trail() {
        if (game.wait <= 0f) {
            ballT[ballHead * 2] = game.bx; ballT[ballHead * 2 + 1] = game.by
            ballHead = (ballHead + 1) % TRAIL; ballN = (ballN + 1).coerceAtMost(TRAIL)
        } else ballN = 0
        for (i in 2 downTo 1) { youT[i * 2] = youT[(i - 1) * 2]; cpuT[i * 2] = cpuT[(i - 1) * 2] }
        youT[0] = game.youX; cpuT[0] = game.cpuX; padN = (padN + 1).coerceAtMost(3)
    }

    private fun draw(now: Long) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false); GLES20.glEnable(GLES20.GL_BLEND)
        val m = mvp
        val cx = Pongar.FW / 2; val cy = Pongar.FH / 2
        if (placing) {
            // the preview: a dim plate with a slowly breathing outline (calm), no pieces yet
            val k = 0.55f + 0.3f * sin(now / 300f)
            Gfx.flat(m, cx, cy, cx + 10f, cy + 10f, Look.VOID and 0xFFFFFF, 0.45f)
            edges(m, 0xF4F7FF, k)
            for (x in 4 until 360 step 20) Gfx.flat(m, x + 5f, cy, 5f, 2f, 0xF4F7FF, k * 0.6f)
            return
        }
        // the dark plate on the table, calm field edges
        Gfx.flat(m, cx, cy, cx + 12f, cy + 12f, Look.VOID and 0xFFFFFF, 0.82f)
        edges(m, EDGE, 1f)
        // the net and the pieces glow
        for (x in 4 until 360 step 20) Gfx.glow(m, x + 5f, cy, 5f, 2f, 7f, HALO_WHITE, 0.5f)
        for (i in 1 until padN) {
            val a = 0.22f / i
            Gfx.glow(m, youT[i * 2], Pongar.YOU_Y, Pongar.PADDLE_W / 2, 5f, 10f, HALO_WHITE, a)
            Gfx.glow(m, cpuT[i * 2], Pongar.CPU_Y, Pongar.PADDLE_W / 2, 5f, 10f, HALO_WHITE, a)
        }
        Gfx.glow(m, game.youX, Pongar.YOU_Y, Pongar.PADDLE_W / 2, 5f, 15f, HALO_WHITE, 1f)
        Gfx.glow(m, game.cpuX, Pongar.CPU_Y, Pongar.PADDLE_W / 2, 5f, 15f, HALO_WHITE, 1f)
        // afterglow: older ball positions fade out
        for (i in 1 until ballN) {
            val idx = ((ballHead - 1 - i) % TRAIL + TRAIL) % TRAIL
            val f = 1f - i / TRAIL.toFloat()
            Gfx.glow(m, ballT[idx * 2], ballT[idx * 2 + 1], 5f * (0.5f + 0.5f * f), 5f * (0.5f + 0.5f * f), 9f, HALO_WHITE, 0.42f * f * f)
        }
        val blinkOff = game.wait > 0f && ((game.wait * 6f).toInt() % 2 == 0)
        if (!blinkOff && !game.over) Gfx.glow(m, game.bx, game.by, 5f, 5f, 17f, HALO_WHITE, 1f)
    }

    private fun edges(m: FloatArray, rgb: Int, a: Float) {
        val W = Pongar.FW; val H = Pongar.FH
        Gfx.flat(m, W / 2, -1f, W / 2 + 1f, 1f, rgb, a)
        Gfx.flat(m, W / 2, H + 1f, W / 2 + 1f, 1f, rgb, a)
        Gfx.flat(m, -1f, H / 2, 1f, H / 2 + 1f, rgb, a)
        Gfx.flat(m, W + 1f, H / 2, 1f, H / 2 + 1f, rgb, a)
    }

    private fun sounds() {
        for (e in game.events) Sfx.play(when (e) {
            Pongar.WALL -> "wall"; Pongar.HIT_YOU -> "you"; Pongar.HIT_CPU -> "cpu"; Pongar.POINT_YOU -> "point"
            Pongar.POINT_CPU -> "miss"; Pongar.WON -> "win"; else -> "lose"
        })
        game.events.clear()
    }

    private fun hint(code: Int) { if (code != sentHint) { sentHint = code; a.onHint(code) } }

    private fun report() {
        val g = game
        if (g.you != sentYou || g.cpu != sentCpu) { sentYou = g.you; sentCpu = g.cpu; a.onScore(g.you, g.cpu) }
        if (g.over && !sentOver) { sentOver = true; a.onOver(g.youWon, g.you, g.cpu, g.longest, playS) }
    }
}
