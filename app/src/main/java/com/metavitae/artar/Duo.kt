package com.metavitae.artar

import android.content.Context
import android.os.SystemClock
import com.kithe.link.KitheLink
import com.kithe.link.LinkKind
import com.kithe.link.Role
import com.kithe.link.Seal
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue

/** The two-phone match running now (null = playing alone). Set by the game screen before the table is made. */
object Duo { @Volatile var now: DuoLink? = null }

/**
 * Two phones, one PONGAR match (step 5), on Kithe Link (copied from Classic Casino: Wi-Fi + Wi-Fi Direct, sealed).
 * - The HOST phone runs the match: ball, scores, rules. The FRIEND's phone sends only where its paddle is.
 *   Both paddles are applied from the same moment, at the host's next step (Rumble's lesson: nobody moves first).
 * - Each phone lays its own copy of the field on the same real table, seen from its own end (Six Suns GP's way);
 *   the friend's copy is turned round, so each player's own paddle is the near one.
 * - Nobody joins by accident: the host's QR code carries the room and the key; everything travels sealed (AES-GCM).
 * - Same Wi-Fi (or Wi-Fi Direct), no internet. The link stops when the game screen closes.
 * Kithe Link calls back on its own thread; the table reads the @Volatile fields on the GL thread.
 */
class DuoLink private constructor(ctx: Context, val host: Boolean, val game: String, val room: Int, private val key: ByteArray, name: String) {
    /** races and turns (BLOCK BREAKAR, TETRAR, PINGBAR): every message that is not PONGAR's own, oldest first */
    val inbox = ConcurrentLinkedQueue<String>()
    /** host: the friend's paddle, in the host's field units */
    @Volatile var friendX = 180f
    /** both: last time the other phone was heard (elapsedRealtime), 0 = never */
    @Volatile var heardAt = 0L
    @Volatile var friendName = ""
    /** host: the friend asked for another match */
    @Volatile var againAsked = false
    /** a line for the diary: the friend's phone joined, changed link, or was lost */
    @Volatile var onNote: ((String) -> Unit)? = null
    private var noted = false
    /** friend: the host's newest picture of the match (see [sendState]) */
    @Volatile var state: FloatArray? = null
    /** friend: what just happened at the host (sounds, sparks), in order */
    val events = ConcurrentLinkedQueue<Int>()
    private var seenEv = 0
    @Volatile private var hostPeer = 0L
    @Volatile private var closed = false

    private val link = KitheLink(ctx, if (host) Role.HOST else Role.GUEST, name.take(14).ifEmpty { "Player" },
        setOf(LinkKind.VENUE_WIFI, LinkKind.WIFI_DIRECT), LinkKind.DEFAULT_ORDER,
        object : KitheLink.Listener {
            override fun onMessage(from: Long, via: LinkKind, payload: ByteArray) {
                if (closed) return
                read(from, String(payload, Charsets.US_ASCII))
                if (!noted && heardAt != 0L) { noted = true; onNote?.invoke("two phones: the match is linked (" + via.title + ")") }
            }
            override fun onPeerVia(peer: Long, name: String, old: LinkKind?, new: LinkKind?) {
                if (new != null) friendName = name
                onNote?.invoke("friend's phone (" + name + "): " + (old?.title ?: "-") + " -> " + (new?.title ?: "lost"))
            }
        }, joinRoom = room, seal = Seal(key))

    fun heard(): Boolean = heardAt != 0L && SystemClock.elapsedRealtime() - heardAt < 2500
    fun everHeard() = heardAt != 0L

    private fun read(from: Long, s: String) {
        if (s.length > 1500) return
        if (!host) { if (hostPeer == 0L) hostPeer = from; if (from != hostPeer) return }   // the friend listens only to its host
        if (game != GAME) { heardAt = SystemClock.elapsedRealtime(); inbox.add(s); while (inbox.size > 64) inbox.poll(); return }
        val p = s.split('|')
        if (host) {
            when (p[0]) {
                "P" -> p.getOrNull(1)?.toFloatOrNull()?.let { if (it.isFinite()) { friendX = it.coerceIn(0f, 360f); heardAt = SystemClock.elapsedRealtime() } }
                "R" -> { againAsked = true; heardAt = SystemClock.elapsedRealtime() }
            }
        } else {
            if (p[0] != "S" || p.size < 13) return
            val f = FloatArray(11)
            for (i in 0 until 11) f[i] = p[i + 1].toFloatOrNull() ?: return
            state = f; heardAt = SystemClock.elapsedRealtime()
            // the last few events, numbered: play the ones not played yet (a lost message loses no sound)
            val first = p[12].substringBefore(':').toIntOrNull() ?: return
            val list = p[12].substringAfter(':', "").split(',').mapNotNull { it.toIntOrNull() }
            for ((i, e) in list.withIndex()) { val n = first + i; if (n > seenEv) { seenEv = n; events.add(e) } }
        }
    }

    // ---------------------------------------------------------------- host
    private val ring = IntArray(12); private var evCount = 0
    fun hostEvent(e: Int) { ring[evCount % ring.size] = e; evCount++ }
    /** host -> friend, ~30 times a second: ball, its speed, both paddles, both scores, serve wait, over, events */
    fun sendState(bx: Float, by: Float, vx: Float, vy: Float, youX: Float, cpuX: Float, you: Int, cpu: Int, wait: Float, over: Boolean, rally: Int) {
        val n = minOf(evCount, ring.size); val first = evCount - n + 1
        val ev = (0 until n).joinToString(",") { ring[(evCount - n + it) % ring.size].toString() }
        val msg = String.format(Locale.US, "S|%.1f|%.1f|%.0f|%.0f|%.1f|%.1f|%d|%d|%.2f|%d|%d|%d:%s", bx, by, vx, vy, youX, cpuX, you, cpu, wait, if (over) 1 else 0, rally, first, ev)
        runCatching { link.send(msg.toByteArray(Charsets.US_ASCII)) }
    }

    // ---------------------------------------------------------------- friend
    fun sendPaddle(xHost: Float) { runCatching { link.send(String.format(Locale.US, "P|%.1f", xHost).toByteArray(Charsets.US_ASCII), hostPeer.takeIf { it != 0L }) } }
    /** races and turns: one line to the other phone */
    fun send(msg: String) { runCatching { link.send(msg.toByteArray(Charsets.US_ASCII), if (host) null else hostPeer.takeIf { it != 0L }) } }
    fun sendAgain() { runCatching { link.send("R".toByteArray(Charsets.US_ASCII), hostPeer.takeIf { it != 0L }) } }

    fun start() = link.start()
    fun close() { if (closed) return; closed = true; runCatching { link.stop() } }
    fun qrText() = "$PREFIX$game:${Integer.toHexString(room)}:${key.joinToString("") { "%02x".format(it) }}"
    fun warnings() = runCatching { link.warnings() }.getOrDefault(emptyList())

    companion object {
        const val PREFIX = "kithe-artar:1:"
        const val GAME = "pongar"
        val GAMES = setOf("pongar", "breakar", "tetrar", "pingbar")
        fun host(ctx: Context, game: String, name: String): DuoLink {
            var room = 0; while (room == 0) room = java.security.SecureRandom().nextInt() or 1
            return DuoLink(ctx, true, game, room, Seal.newKey(), name)
        }
        /** the friend's phone, from the code it scanned; null when it is not an ARTAR.io table */
        fun guest(ctx: Context, qr: String?, name: String): DuoLink? {
            if (qr == null || qr.length > 120 || !qr.startsWith(PREFIX)) return null
            val p = qr.removePrefix(PREFIX).split(':')
            if (p.size != 3 || p[0] !in GAMES || !p[2].matches(Regex("[0-9a-f]{32}"))) return null
            val room = p[1].toLongOrNull(16)?.toInt() ?: return null
            if (room == 0) return null
            return DuoLink(ctx, false, p[0], room, ByteArray(16) { p[2].substring(it * 2, it * 2 + 2).toInt(16).toByte() }, name)
        }
        /** the game a scanned code is for, or null when it is not an ARTAR.io table */
        fun gameOf(qr: String?): String? = qr?.takeIf { it.startsWith(PREFIX) && it.length <= 120 }?.removePrefix(PREFIX)?.substringBefore(':')?.takeIf { it in GAMES }

        fun qrBitmap(text: String, size: Int): android.graphics.Bitmap? = try {
            val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, mapOf(com.google.zxing.EncodeHintType.MARGIN to 1))
            val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF04050D.toInt() else 0xFFF4F7FF.toInt() }
            android.graphics.Bitmap.createBitmap(px, size, size, android.graphics.Bitmap.Config.ARGB_8888)
        } catch (_: Exception) { null }
    }
}
