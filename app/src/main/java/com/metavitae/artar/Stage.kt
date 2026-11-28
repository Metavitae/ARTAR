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
class Stage(private val a: ArenaActivity, val arOn: Boolean, size: Float, private val gameId: String, @Volatile var best: Int) : GLSurfaceView.Renderer, Screen, android.hardware.SensorEventListener {
    companion object {
        /** Field length in metres (the long side, from you to the machine). */
        const val MIN_M = 0.3f
        const val MAX_M = 20f
        fun round(m: Float): Float = if (m < 3f) (m * 20).roundToInt() / 20f else if (m < 10f) (m * 2).roundToInt() / 2f else m.roundToInt().toFloat()
        fun label(m: Float): String = if (m < 1f) "${(m * 100).roundToInt()} cm" else if (m < 10f) String.format(Locale.US, "%.1f m", m) else String.format(Locale.US, "%.0f m", m)
        const val H_NONE = 0; const val H_SEARCH = 1; const val H_AIM = 2; const val H_TAP = 3; const val H_LOST = 4; const val H_PLAIN = 5
    }

    @Volatile var sizeM = size.coerceIn(MIN_M, MAX_M)
    @Volatile var paused = false
    @Volatile var placing = true; private set
    @Volatile private var tapAt: FloatArray? = null
    @Volatile private var moveAsked = false
    @Volatile private var newAsked = false
    /** finger events for the game: kind, pointer id, x, y (queued from the screen, played on the GL thread) */
    private val touches = java.util.concurrent.ConcurrentLinkedQueue<FloatArray>()
    /** two fingers may resize now */
    @Volatile var pinchOk = true; private set

    fun tap(x: Float, y: Float) { tapAt = floatArrayOf(x, y) }
    fun touch(kind: Int, pid: Int, x: Float, y: Float) { touches.add(floatArrayOf(kind.toFloat(), pid.toFloat(), x, y)) }
    fun cancelTouches() { touches.add(floatArrayOf(-1f, 0f, 0f, 0f)) }
    fun moveTable() { moveAsked = true }
    fun newMatch() { newAsked = true }
    /** two phones, the friend's "Play again": ask the host (the match itself stays the host's) */
    @Volatile private var againTap = false
    fun again() { againTap = true }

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
                    // smoother picture: ask the camera for 60 frames a second when the phone offers it (8T)
                    runCatching {
                        val fl = com.google.ar.core.CameraConfigFilter(s).setTargetFps(java.util.EnumSet.of(com.google.ar.core.CameraConfig.TargetFps.TARGET_FPS_60))
                        val cc = s.getSupportedCameraConfigs(fl).firstOrNull()
                        if (cc != null) { s.cameraConfig = cc; s.configure(c) }
                        a.diary("camera " + (if (cc != null) "60" else "30") + " frames a second")
                    }
                }
            } catch (e: Exception) { failed = e.javaClass.simpleName; return false }
            geoSet = false
        }
        return try { session?.resume(); true } catch (e: Exception) { failed = e.javaClass.simpleName; false }
    }
    fun pauseAr() { runCatching { session?.pause() } }
    fun closeAr() { runCatching { session?.close() }; session = null }

    // ---------------------------------------------------------------- picture
    override var w = 1; private set
    override var h = 1; private set
    override val density = a.resources.displayMetrics.density
    override fun project(x: Float, h: Float, y: Float): FloatArray? {
        v4[0] = x; v4[1] = h; v4[2] = y; v4[3] = 1f
        Matrix.multiplyMV(r4, 0, mvp, 0, v4, 0)
        if (r4[3] <= 0.01f) return null
        return floatArrayOf((r4[0] / r4[3] + 1f) / 2f * w, (1f - r4[1] / r4[3]) / 2f * this.h)
    }
    private val viewM = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private val tableM = FloatArray(16); private val model = FloatArray(16); private val mvp = FloatArray(16)
    private val inv = FloatArray(16); private val v4 = FloatArray(4); private val r4 = FloatArray(4)

    // ---------------------------------------------------------------- play
    private var game: TableGame = newGame()
    private fun newGame() = TableGame.make(gameId, best).also { it.screen = this; it.board.motion = android.animation.ValueAnimator.areAnimatorsEnabled() }
    private var lastMs = 0L; private var playS = 0f
    /** play runs in steady 1/120 s steps whatever the picture's frame rate (0.3.0: steadier ball and paddles) */
    private var acc = 0f
    private val STEP = 1f / 120f
    private var sentOver = false; private var sentHint = -1; private var sentPrompt: String? = "-"
    private val held = HashSet<Int>()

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
        GLES20.glDepthMask(true)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (game.wantsNew) newAsked = true
        if (againTap) { againTap = false; game.again() }
        if (newAsked) { newAsked = false; game = newGame(); playS = 0f; sentOver = false; held.clear() }
        if (moveAsked) {
            moveAsked = false
            anchor?.detach(); anchor = null; lastCenter = null; haveLast = false; lostSince = 0L; lostLong = false; smoothOk = false
            placing = true; a.onPlacing()
        }
        val show = try { if (arOn) arFrame(now) else liteFrame() } catch (e: Exception) { false }
        pinchOk = placing || game.pinchOk || game.over
        report()
        if (!show) { touches.clear(); return }

        // field units (360 x 640, you at y = 640, h up) onto the table, ${sizeM} m along the 640 side
        val s = sizeM / 640f
        System.arraycopy(tableM, 0, model, 0, 16)
        Matrix.scaleM(model, 0, s, s, s)
        Matrix.translateM(model, 0, -180f, 0f, -320f)
        if (game.tilt != 0f) { Matrix.translateM(model, 0, 0f, 0f, 640f); Matrix.rotateM(model, 0, game.tilt, 1f, 0f, 0f); Matrix.translateM(model, 0, 0f, 0f, -640f) }
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        System.arraycopy(mvp, 0, Gfx.base, 0, 16)

        val live = !placing && !paused && !lostLong && !game.over
        while (true) {
            val t = touches.poll() ?: break
            val kind = t[0].toInt(); val pid = t[1].toInt()
            if (kind < 0) { for (p in held) game.touch(TableGame.UP, p, null, 0f, 0f, now); held.clear(); continue }
            if (!live && kind == TableGame.DOWN) continue
            if (kind == TableGame.DOWN) held.add(pid)
            if (kind != TableGame.DOWN && pid !in held) continue
            if (kind == TableGame.UP) held.remove(pid)
            game.touch(kind, pid, onPlane(mvp, t[2], t[3]), t[2], t[3], now)
        }
        // two phones keep talking even under a card or after the end (the next match comes from the host)
        val run = !placing && !lostLong && (if (Duo.now != null) true else live)
        if (run) {
            acc += dt; var n = 0
            while (acc >= STEP && n < 8) { game.step(STEP, now); acc -= STEP; n++ }
            if (n == 8) acc = 0f
            playS += dt
            for (n in game.sounds()) Sfx.play(n)
        }
        if (placing) drawPreview(now) else { game.draw(now); game.drawFx(now); Gfx.modeFlat() }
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
            // Nov 27 on the 8T: lost 33 s on a plain table (INSUFFICIENT_FEATURES): say what helps
            if (lostLong) hint(if (lostWhy.contains("INSUFFICIENT_FEATURES")) H_PLAIN else H_LOST)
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
        steady(p.tx(), p.ty(), p.tz())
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
        lastCenter = null; haveLast = false; smoothOk = false
        return true
    }

    /** 0.3.0: Google AR nudges its anchor by a few millimetres every frame; glide toward it instead of shaking.
     *  A real jump (more than 4 cm, or 8 % of the field) is taken at once. */
    private var smX = 0f; private var smY = 0f; private var smZ = 0f; private var smoothOk = false
    private fun steady(x: Float, y: Float, z: Float) {
        val dx = x - smX; val dy = y - smY; val dz = z - smZ
        val far = sqrt(dx * dx + dy * dy + dz * dz) > maxOf(0.04f, sizeM * 0.08f)
        if (!smoothOk || far) { smX = x; smY = y; smZ = z; smoothOk = true }
        else { val k = 0.18f; smX += dx * k; smY += dy * k; smZ += dz * k }
        setTable(smX, smY, smZ)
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
        // 0.4.0 (founder: on the POCO the field got stuck near or past the navigation buttons): Classic Casino's way.
        // The field always fits on the screen, between the top buttons and the bottom ones; a tap just lays it there.
        val key = "$w|$h|$sizeM|${game.id}"
        if (key != fitKey) { fitKey = key; fitK = fit() }
        look(fitK)
        val t = tapAt; tapAt = null
        // while placing, the field follows the phone; the tap pins it to how the phone is held right then
        if (placing) resetTurn()
        if (t != null && placing) { placing = false; resetTurn(); a.onPlaced(); a.diary("placed (tap-to-place) · fits the screen" + if (gyroOn) " · held by the gyroscope" else " · no gyroscope") }
        if (!placing && gyroOn) hold()
        faceX = 0f; faceZ = 1f
        setTable(0f, 0f, 0f)
        hint(if (placing) H_TAP else H_NONE)
        return true
    }
    private var fitKey = ""; private var fitK = 1f

    // ---------------------------------------------------------------- POCO: the motion sensor holds the field (founder, Nov 27, route 1)
    // Rumble's way on the POCO: turning or tilting the phone turns the pretend view the other way, so the field seems
    // to stay on the table. Sliding the phone is not felt (no camera tracking), so the field slides with it.
    // 0.4.2 (founder: "it shakes even when I hold still"): the POCO's ready-made rotation sensor (MediaTek's) jitters,
    // so the raw gyroscope (ST lsm6dso, 200 Hz) is added up here instead: smooth, and tiny turns below the hand's
    // stillness are ignored, so a still phone keeps a still field.
    private val turn = FloatArray(16).also { Matrix.setIdentityM(it, 0) }   // how the view turned since the tap
    private val turnTmp = FloatArray(16); private val turnStep = FloatArray(16); private val turnCopy = FloatArray(16)
    private val lock = Any()
    @Volatile private var gyroOn = false
    private var lastGyroNs = 0L
    private val held2 = FloatArray(16)
    fun resumeSensor() {
        if (arOn) return
        val sm = a.getSystemService(android.hardware.SensorManager::class.java) ?: return
        val s = sm.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) ?: return
        lastGyroNs = 0L
        gyroOn = sm.registerListener(this, s, android.hardware.SensorManager.SENSOR_DELAY_GAME)
    }
    fun pauseSensor() { gyroOn = false; runCatching { a.getSystemService(android.hardware.SensorManager::class.java)?.unregisterListener(this) } }
    override fun onAccuracyChanged(s: android.hardware.Sensor?, acc: Int) {}
    override fun onSensorChanged(e: android.hardware.SensorEvent) {
        val ns = e.timestamp; val last = lastGyroNs; lastGyroNs = ns
        if (last == 0L) return
        val dt = ((ns - last) / 1e9f).coerceIn(0f, 0.05f)
        val wx = e.values[0]; val wy = e.values[1]; val wz = e.values[2]
        val w = sqrt(wx * wx + wy * wy + wz * wz)
        if (w < 0.02f) return                       // a still hand (and the sensor's own noise): no turn
        // the world, seen from the phone, turns the other way: turn = R(-w dt) x turn
        val deg = -Math.toDegrees((w * dt).toDouble()).toFloat()
        synchronized(lock) {
            Matrix.setRotateM(turnStep, 0, deg, wx / w, wy / w, wz / w)
            Matrix.multiplyMM(turnTmp, 0, turnStep, 0, turn, 0)
            System.arraycopy(turnTmp, 0, turn, 0, 16)
        }
    }
    private fun resetTurn() { synchronized(lock) { Matrix.setIdentityM(turn, 0) } }
    /** the view now = (how the phone turned since the tap) applied to the view at the tap */
    private fun hold() {
        synchronized(lock) { System.arraycopy(turn, 0, turnCopy, 0, 16) }
        Matrix.multiplyMM(held2, 0, turnCopy, 0, viewM, 0)
        System.arraycopy(held2, 0, viewM, 0, 16)
        Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
    }

    /** the pretend phone: above and behind your end of the field, looking down at it; k = how far back */
    private fun look(k: Float) {
        val L = sizeM; val up = game.tall / 640f * L
        Matrix.setLookAtM(viewM, 0, 0f, (0.95f * L + up * 0.4f) * k, 0.85f * L * k, 0f, up * 0.3f, -0.08f * L, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
    }
    /** the nearest view that shows the whole game (plate corners, and its tallest part) inside the safe part of the screen */
    private fun fit(): Float {
        faceX = 0f; faceZ = 1f; setTable(0f, 0f, 0f)
        val s = sizeM / 640f; val m = FloatArray(16); val mm = FloatArray(16)
        System.arraycopy(tableM, 0, m, 0, 16)
        Matrix.scaleM(m, 0, s, s, s); Matrix.translateM(m, 0, -180f, 0f, -320f)
        if (game.tilt != 0f) { Matrix.translateM(m, 0, 0f, 0f, 640f); Matrix.rotateM(m, 0, game.tilt, 1f, 0f, 0f); Matrix.translateM(m, 0, 0f, 0f, -640f) }
        val p = game.fitPlate
        val pts = arrayOf(floatArrayOf(p[0] - p[2], 0f, p[1] - p[3]), floatArrayOf(p[0] + p[2], 0f, p[1] - p[3]), floatArrayOf(p[0] - p[2], 0f, p[1] + p[3]), floatArrayOf(p[0] + p[2], 0f, p[1] + p[3]),
            floatArrayOf(p[0] - p[2], game.tall, p[1] - p[3] - 40f), floatArrayOf(p[0] + p[2], game.tall, p[1] - p[3] - 40f))
        val left = w * 0.03f; val right = w * 0.97f; val top = 112f * density; val bottom = h - 120f * density
        var k = 0.5f
        while (k < 6f) {
            look(k); Matrix.multiplyMM(mm, 0, vp, 0, m, 0)
            var ok = true
            for (q in pts) {
                v4[0] = q[0]; v4[1] = q[1]; v4[2] = q[2]; v4[3] = 1f
                Matrix.multiplyMV(r4, 0, mm, 0, v4, 0)
                if (r4[3] <= 0.01f) { ok = false; break }
                val x = (r4[0] / r4[3] + 1f) / 2f * w; val y = (1f - r4[1] / r4[3]) / 2f * h
                if (x < left || x > right || y < top || y > bottom) { ok = false; break }
            }
            if (ok) return k
            k *= 1.04f
        }
        return k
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
    /** While placing: the game's footprint as a dim plate with a slowly breathing outline (calm), no pieces yet. */
    private fun drawPreview(now: Long) {
        val p = game.plate; val k = 0.55f + 0.3f * sin(now / 300f)
        Gfx.modeFlat()
        Gfx.plate(p[0], p[1], p[2], p[3], 0x04050D, 0.45f)
        Gfx.plate(p[0], p[1] - p[3], p[2], 1.2f, 0xF4F7FF, k); Gfx.plate(p[0], p[1] + p[3], p[2], 1.2f, 0xF4F7FF, k)
        Gfx.plate(p[0] - p[2], p[1], 1.2f, p[3], 0xF4F7FF, k); Gfx.plate(p[0] + p[2], p[1], 1.2f, p[3], 0xF4F7FF, k)
    }

    private fun hint(code: Int) { if (code != sentHint) { sentHint = code; a.onHint(code) } }

    private fun report() {
        val g = game
        val pr = if (placing || lostLong) null else g.prompt()
        if (pr != sentPrompt) { sentPrompt = pr; a.onPrompt(pr) }
        if (!g.over && sentOver) { sentOver = false; a.onRestarted() }
        if (g.over && !sentOver) { sentOver = true; a.onOver(g.overTitle(), g.overSub(), g.diaryLine(), g.score, playS, g.won) }
    }
}
