package com.metavitae.artar

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.ar.core.ArCoreApk
import com.metavitae.artar.Look.say
import kotlin.math.hypot

/**
 * A game on the table (step 1: PONGAR against the machine).
 * Calm screen parts here (back, help, score, hints, size, move table); the table and the pieces are in Stage.
 * exported so CC can open it over adb: am start -n com.metavitae.artar/.ArenaActivity
 */
class ArenaActivity : ComponentActivity() {
    private lateinit var root: FrameLayout
    private var preview: PreviewView? = null
    private var gl: GLSurfaceView? = null
    private var stage: Stage? = null
    private val gameId by lazy { intent.getStringExtra("game")?.takeIf { it in TableGame.ALL } ?: "pongar" }
    /** the same game, for its words only (help card) */
    private val words by lazy { TableGame.make(gameId, 0) }
    private lateinit var gust: Gust
    private lateinit var hint: TextView
    private lateinit var sizeLbl: TextView
    private lateinit var bottom: LinearLayout
    private lateinit var overBox: LinearLayout; private lateinit var overTitle: TextView; private lateinit var overSub: TextView
    private var card: View? = null
    private val ui = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("artar", MODE_PRIVATE) }
    private var arOn = false
    private var built = false
    private var hintCode = Stage.H_NONE
    private var tempMsg: String? = null; private var tempUntil = 0L

    private var duo: DuoLink? = null
    private val askNearby = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        diary("nearby devices " + if (ok) "allowed" else "refused (room Wi-Fi only)"); duo?.start(); decide(0)
    }
    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { removeCard(); camReady() } else { diary("camera refused"); intent.putExtra("noCam", true).putExtra("noAr", true); recreate() }
    }

    private fun dp(v: Float) = Look.dp(this, v)
    fun diary(line: String) = Diary.write(this, gameId, line)
    private fun hasCam() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Sfx.init()
        root = FrameLayout(this).apply { setBackgroundColor(Look.VOID) }
        setContentView(root)
        hideBars()
        // two phones (PONGAR): host = shows a QR code, join = came from scanning one
        val join = intent.getStringExtra("join")
        Duo.now?.close()
        Duo.now = when {
            gameId != "pongar" -> null
            intent.getBooleanExtra("host", false) -> DuoLink.host(this, Build.MODEL)
            join != null -> DuoLink.guest(this, join, Build.MODEL)
            else -> null
        }
        duo = Duo.now
        val d = duo
        d?.onNote = { line -> runOnUiThread { diary(line) } }
        if (d == null) decide(0)
        else {
            diary("two phones: " + (if (d.host) "this phone hosts" else "joined a friend's table"))
            // Wi-Fi Direct (the quickest link between two phones) needs Android's "Nearby devices"; without it the room's Wi-Fi still works
            val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
            if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) { d.start(); decide(0) } else askNearby.launch(perm)
        }
    }

    /** Google AR on phones that have it (8T); tap-to-place on the others (POCO). It may answer "still checking" at first. */
    private fun decide(tries: Int) {
        val st = runCatching { ArCoreApk.getInstance().checkAvailability(this) }.getOrDefault(ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE)
        if (st.isTransient && tries < 15) { ui.postDelayed({ decide(tries + 1) }, 200); return }
        arOn = st == ArCoreApk.Availability.SUPPORTED_INSTALLED && !intent.getBooleanExtra("noAr", false)
        diary("${TableGame.name(gameId)} ${BuildConfig.VERSION_NAME} on ${Build.MODEL}: " + if (arOn) "Google AR" else "tap-to-place (Google AR: $st)")
        build()
    }

    private fun build() {
        val noCam = intent.getBooleanExtra("noCam", false)
        if (!arOn && !noCam) {
            preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.PERFORMANCE }
            root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        }
        val st = Stage(this, arOn, prefs.getFloat("size.$gameId", TableGame.defaultSize(gameId)), gameId, prefs.getInt("best.$gameId", 0)); stage = st
        gl = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            if (!arOn) { holder.setFormat(PixelFormat.TRANSLUCENT); setZOrderMediaOverlay(true) }
            preserveEGLContextOnPause = true
            setRenderer(st); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { _, e -> touch(e); true }
        }
        root.addView(gl, FrameLayout.LayoutParams(-1, -1))
        hud()
        built = true
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) st.resumeSensor()
        Music.play(this, Music.forGame(gameId), true, 0.3f)
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) gl?.onResume()
        when {
            noCam -> { Toast.makeText(this, say("No camera: the field shows on its own", "Sin cámara: el campo se muestra solo"), Toast.LENGTH_LONG).show(); firstHelp() }
            hasCam() -> camReady()
            else -> cameraCard()
        }
    }

    private fun camReady() {
        if (arOn) { if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && stage?.resumeAr() == false) arFailed() }
        else startCamera()
        firstHelp()
    }

    private fun arFailed() {
        diary("Google AR could not start: ${stage?.failed} · tap-to-place instead")
        intent.putExtra("noAr", true); recreate()
    }

    private fun startCamera() {
        val pv = preview ?: return
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            runCatching {
                val pro = f.get()
                val pre = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                pro.unbindAll(); pro.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pre)
            }.onFailure { diary("camera would not start: ${it.javaClass.simpleName}") }
        }, mainExecutor)
    }

    override fun onResume() {
        super.onResume(); hideBars()
        if (!built) return
        stage?.resumeSensor()
        if (overBox.visibility != View.VISIBLE) Music.play(this, Music.forGame(gameId), true, 0.3f)
        gl?.onResume()
        if (arOn && hasCam() && stage?.resumeAr() == false) arFailed()
    }
    override fun onPause() { super.onPause(); Music.stop(); stage?.pauseSensor(); if (built) { gl?.onPause(); stage?.pauseAr() } }
    override fun onDestroy() {
        super.onDestroy(); stage?.closeAr()
        duo?.let { it.close(); if (Duo.now === it) Duo.now = null }
    }

    @Suppress("DEPRECATION")
    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        } else window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    // ---------------------------------------------------------------- calm screen parts
    private fun hud() {
        val m = dp(14f)
        root.addView(Look.chip(this, "←") { finish() }, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.START).apply { setMargins(m, m + dp(10f), m, m) })
        if (duo?.host == true) root.addView(Look.chip(this, "👥") { friendsCard() }, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.END).apply { setMargins(m, m + dp(10f), m + dp(58f), m) })
        root.addView(Look.chip(this, "?") { help() }, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.TOP or Gravity.END).apply { setMargins(m, m + dp(10f), m, m) })

        // the score is not here: each game shows it on its own screen of pixel cubes, on the table
        hint = Look.text(this, "", 14f).apply {
            gravity = Gravity.CENTER; background = Look.box(this@ArenaActivity, Look.PANEL, Look.LINE, 3f)
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f)); visibility = View.GONE
        }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(104f); leftMargin = dp(24f); rightMargin = dp(24f) })

        bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        sizeLbl = Look.text(this, "", 22f, Look.DIM, digits = true).apply { setPadding(0, 0, dp(14f), 0) }
        bottom.addView(sizeLbl)
        if (!arOn) sizeLbl.visibility = View.GONE   // the POCO's field always fits the screen: no size to show
        bottom.addView(Look.chip(this, say("Move table", "Mover mesa")) { diary("move table asked"); stage?.moveTable() })
        root.addView(bottom, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(28f) })
        showSize(false)

        overBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE
            background = Look.box(this@ArenaActivity, Look.PANEL, Look.LINE, 3f); setPadding(dp(24f), dp(20f), dp(24f), dp(20f))
        }
        overTitle = Look.text(this, "", 48f, Look.INK, digits = true).apply { gravity = Gravity.CENTER }
        overSub = Look.text(this, "", 14f, Look.DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(4f), 0, dp(16f)) }
        overBox.addView(overTitle); overBox.addView(overSub)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(Look.chip(this, say("Play again", "Otra vez"), strong = true) { overBox.visibility = View.GONE; if (duo?.host == false) { stage?.again(); message(say("Asked your friend for another match", "Le pediste otra partida a tu amigo"), 2500) } else { stage?.newMatch(); Music.play(this, Music.forGame(gameId), true, 0.3f) } })
        row.addView(View(this), LinearLayout.LayoutParams(dp(10f), 1))
        row.addView(Look.chip(this, say("Menu", "Menú")) { finish() })
        overBox.addView(row)
        root.addView(overBox, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        gust = Gust.on(root)
        gust.reveal(bottom, delayMs = 250)
    }

    private fun blowIn(v: View, delay: Long = 0) { gust.bringToFront(); gust.reveal(v, delayMs = delay) }

    private fun showSize(flash: Boolean) {
        val m = stage?.sizeM ?: return
        sizeLbl.text = say("Field ", "Campo ") + Stage.label(Stage.round(m))
        if (flash) message(say("Field ", "Campo ") + Stage.label(Stage.round(m)) + say(" long", " de largo"), 900)
    }

    private fun message(s: String, ms: Long) { tempMsg = s; tempUntil = System.currentTimeMillis() + ms; showHint(); ui.postDelayed({ showHint() }, ms + 30) }

    private fun showHint() {
        val temp = if (System.currentTimeMillis() < tempUntil) tempMsg else null
        val s = temp ?: when (hintCode) {
            Stage.H_SEARCH -> say("Move the phone slowly over the table", "Mueve el teléfono despacio sobre la mesa")
            Stage.H_AIM -> say("Tap the table to lay the field there.\nTwo fingers change its size.", "Toca la mesa para poner el campo ahí.\nDos dedos cambian su tamaño.")
            Stage.H_TAP -> say("Point at the table and tap: the field lies there.", "Apunta a la mesa y toca: el campo queda ahí.")
            Stage.H_PLAIN -> say("The table is too plain for the camera.\nPut a napkin, a coaster or a phone near the field,\nor tap to put the field here.", "La mesa es muy lisa para la cámara.\nPon una servilleta, un posavasos o un teléfono cerca del campo,\no toca para poner el campo aquí.")
            Stage.H_LOST -> say("Lost the table. Point at it again,\nor tap to put the field here.", "Perdí la mesa. Apunta otra vez,\no toca para poner el campo aquí.")
            else -> prompt
        }
        val was = hint.visibility == View.VISIBLE
        hint.text = s ?: ""; hint.visibility = if (s == null) View.GONE else View.VISIBLE
        if (!was && s != null && ::gust.isInitialized) blowIn(hint)
    }

    // ---------------------------------------------------------------- from the table (GL thread)
    fun onHint(code: Int) = runOnUiThread { hintCode = code; showHint() }
    /** two phones: the host started the next match */
    fun onRestarted() = runOnUiThread { overBox.visibility = View.GONE; Music.play(this, Music.forGame(gameId), true, 0.3f) }
    fun onPlacing() = runOnUiThread { bottom.visibility = View.VISIBLE }
    fun onPlaced() = runOnUiThread {
        Sfx.play("place")
        words.helpSteps.firstOrNull()?.let { message(it, 4000) }
    }
    fun onMissed() = runOnUiThread {
        Toast.makeText(this, say("Can't see the table yet. Move the phone slowly over it, then tap.", "Aún no veo la mesa. Mueve el teléfono despacio sobre ella y toca."), Toast.LENGTH_SHORT).show()
    }
    /** the game's own hint (e.g. "Tap to launch"), shown on the calm hint line when nothing else is */
    private var prompt: String? = null
    fun onPrompt(p: String?) = runOnUiThread { prompt = p; showHint() }
    fun onOver(title: String, sub: String, line: String, score: Int, seconds: Float, won: Boolean) = runOnUiThread {
        val t = seconds.toInt()
        // the score screen: real instruments (a rising phrase for a win or a new best, a gentle one otherwise)
        val glad = won || (score > 0 && score > prefs.getInt("best.$gameId", 0))
        ui.postDelayed({ Music.play(this, if (glad) R.raw.music_win else R.raw.music_end, false, 0.7f) }, 450)
        Music.stop()
        diary(line + ", ${t / 60} min ${t % 60} s of play, field ${Stage.label(Stage.round(stage?.sizeM ?: 0f))}, " + if (arOn) "Google AR" else "tap-to-place")
        if (score > prefs.getInt("best.$gameId", 0)) { prefs.edit().putInt("best.$gameId", score).apply(); stage?.best = score }
        overTitle.text = title; overSub.text = sub
        overBox.visibility = View.VISIBLE
        blowIn(overBox, 700)
    }

    // ---------------------------------------------------------------- touch
    private var pinch = 0f; private var pinched = false
    private var downX = 0f; private var downY = 0f; private var downT = 0L

    /** Two fingers anywhere change the field's size, before and after placing; they never move the paddle (Six Suns GP's way). */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val st = stage
        if (st == null || !arOn || card != null || overBox.visibility == View.VISIBLE || ev.pointerCount < 2 || (!st.pinchOk && pinch == 0f)) return super.dispatchTouchEvent(ev)
        val d = hypot(ev.getX(1) - ev.getX(0), ev.getY(1) - ev.getY(0))
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> { pinch = d; pinched = true; st.cancelTouches() }
            MotionEvent.ACTION_MOVE -> if (pinch > 30f && d > 30f) {
                st.sizeM = (st.sizeM * d / pinch).coerceIn(Stage.MIN_M, Stage.MAX_M); pinch = d; showSize(true)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                pinch = 0f; val r = Stage.round(st.sizeM); st.sizeM = r
                prefs.edit().putFloat("size.$gameId", r).apply(); showSize(false); diary("field size ${Stage.label(r)}")
            }
        }
        return true
    }

    /** Every finger goes to the game (pinball needs both thumbs); a short still tap also places the field. */
    private fun touch(e: MotionEvent) {
        val st = stage ?: return
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pinched = false; downX = e.x; downY = e.y; downT = e.eventTime; st.touch(TableGame.DOWN, e.getPointerId(0), e.x, e.y) }
            MotionEvent.ACTION_POINTER_DOWN -> st.touch(TableGame.DOWN, e.getPointerId(i), e.getX(i), e.getY(i))
            MotionEvent.ACTION_MOVE -> if (!pinched) for (k in 0 until e.pointerCount) st.touch(TableGame.MOVE, e.getPointerId(k), e.getX(k), e.getY(k))
            MotionEvent.ACTION_POINTER_UP -> st.touch(TableGame.UP, e.getPointerId(i), e.getX(i), e.getY(i))
            MotionEvent.ACTION_UP -> {
                st.touch(TableGame.UP, e.getPointerId(0), e.x, e.y)
                if (!pinched && hypot(e.x - downX, e.y - downY) < dp(18f) && e.eventTime - downT < 600) st.tap(e.x, e.y)
            }
            MotionEvent.ACTION_CANCEL -> st.cancelTouches()
        }
    }

    // ---------------------------------------------------------------- cards (first run, help)
    private fun firstHelp() {
        if (duo?.host == true) { friendsCard(); return }
        if (!prefs.getBoolean("help.$gameId", false)) { prefs.edit().putBoolean("help.$gameId", true).apply(); help() }
    }

    private fun help() {
        val place = if (arOn) say("Point the phone at a table, move it slowly, then tap the table: the field lies there.", "Apunta el teléfono a una mesa, muévelo despacio y toca la mesa: el campo queda ahí.")
                    else say("Point the phone at a table and tap where the field goes.", "Apunta el teléfono a una mesa y toca donde va el campo.")
        showCard(TableGame.name(gameId), if (duo != null) say("1970s · you against your friend · first to 11", "Años 70 · tú contra tu amigo · gana quien llega a 11") else words.helpSub,
            listOfNotNull(place, if (arOn) say("Two fingers make the field bigger or smaller.", "Dos dedos hacen el campo más grande o más chico.") else null) + words.helpSteps +
            say("\"Move table\" lays the field somewhere else.", "\"Mover mesa\" pone el campo en otro lugar."),
            say("Got it", "Entendido")) { removeCard() }
    }

    private fun cameraCard() {
        showCard(say("Your table, through the camera", "Tu mesa, a través de la cámara"),
            say("The game lies on your real table", "El juego queda sobre tu mesa de verdad"),
            listOf(say("ARTAR.io needs the camera to show your table.", "ARTAR.io necesita la cámara para mostrar tu mesa."),
                say("The picture stays on the phone: nothing is recorded or sent.", "La imagen se queda en el teléfono: nada se graba ni se envía.")),
            say("Allow camera", "Permitir cámara")) { askCam.launch(Manifest.permission.CAMERA) }
    }

    private fun showCard(title: String, sub: String, steps: List<String>, button: String, onTap: () -> Unit) {
        removeCard()
        val dim = FrameLayout(this).apply { setBackgroundColor(0xCC04050D.toInt()); isClickable = true }
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = Look.box(this@ArenaActivity, Look.PANEL, Look.LINE, 3f)
            setPadding(dp(22f), dp(20f), dp(22f), dp(20f))
        }
        p.addView(Look.text(this, title, 34f, Look.INK, digits = true))
        p.addView(Look.text(this, sub, 13f, Look.DIM).apply { setPadding(0, 0, 0, dp(14f)) })
        steps.forEachIndexed { i, s ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(10f)) }
            row.addView(Look.text(this, "${i + 1}", 22f, Look.CYAN, digits = true), LinearLayout.LayoutParams(dp(26f), -2))
            row.addView(Look.text(this, s, 15f, Look.INK).apply { setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(0, -2, 1f))
            p.addView(row)
        }
        p.addView(Look.chip(this, button, strong = true) { onTap() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) })
        dim.addView(p, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(24f); rightMargin = dp(24f) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        card = dim; stage?.paused = true
        if (::gust.isInitialized) blowIn(p)
    }

    /** two phones, the host: its QR code (the only way in) and who has joined */
    private fun friendsCard() {
        val d = duo ?: return
        removeCard()
        val dim = FrameLayout(this).apply { setBackgroundColor(0xCC04050D.toInt()); isClickable = true }
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = Look.box(this@ArenaActivity, Look.PANEL, Look.LINE, 3f)
            setPadding(dp(22f), dp(20f), dp(22f), dp(20f))
        }
        p.addView(Look.text(this, say("PLAY A FRIEND", "JUEGA CON UN AMIGO"), 30f, Look.INK, digits = true))
        p.addView(android.widget.ImageView(this).apply { setImageBitmap(DuoLink.qrBitmap(d.qrText(), 600)); setPadding(dp(8f), dp(8f), dp(8f), dp(8f)); background = Look.box(this@ArenaActivity, Look.INK, Look.LINE, 3f) },
            LinearLayout.LayoutParams(dp(220f), dp(220f)).apply { topMargin = dp(10f) })
        p.addView(Look.text(this, say("On your friend's phone: ARTAR.io → PONGAR → Join a friend → scan this.\nSame Wi-Fi, close by. Lay both fields on the same table, at opposite ends.",
            "En el teléfono de tu amigo: ARTAR.io → PONGAR → Unirse a un amigo → escanea esto.\nMisma Wi-Fi, cerca. Pongan los dos campos en la misma mesa, en lados opuestos."), 13f, Look.DIM).apply { gravity = Gravity.CENTER; setPadding(0, dp(12f), 0, dp(6f)) })
        val who = Look.text(this, "", 15f, Look.CYAN).apply { gravity = Gravity.CENTER; setPadding(0, dp(6f), 0, dp(12f)) }
        p.addView(who)
        p.addView(Look.chip(this, say("Back to the table", "Volver a la mesa"), strong = true) { removeCard() }, LinearLayout.LayoutParams(-1, -2))
        dim.addView(p, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER).apply { leftMargin = dp(24f); rightMargin = dp(24f) })
        root.addView(dim, FrameLayout.LayoutParams(-1, -1))
        card = dim
        if (::gust.isInitialized) blowIn(p)
        // says who joined; closes by itself a moment after the friend's phone is heard
        val tick = object : Runnable { override fun run() {
            if (card !== dim) return
            if (d.heard()) { who.text = say("Joined: ", "Se unió: ") + d.friendName.ifEmpty { say("your friend", "tu amigo") }; ui.postDelayed({ if (card === dim) removeCard() }, 1500) }
            else { who.text = say("Nobody has joined yet", "Aún no se une nadie"); ui.postDelayed(this, 400) }
        } }
        tick.run()
    }

    private fun removeCard() { card?.let { root.removeView(it) }; card = null; stage?.paused = false }

    @Deprecated("Back closes a card first")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (card != null && hasCam()) removeCard() else super.onBackPressed() }
}
