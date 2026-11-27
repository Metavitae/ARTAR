package com.metavitae.artar

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.exp
import kotlin.math.pow

/**
 * Original arcade sounds, made on the phone from square, triangle and noise waves (no samples, nothing from any old game).
 * 0.3.0: louder, with pitch slides, a second voice an octave up and a short echo, so hits feel bright.
 */
object Sfx {
    private const val RATE = 44100
    private val tracks = HashMap<String, AudioTrack>()
    @Volatile private var ready = false
    private const val SQ = 0; private const val TRI = 1; private const val NZ = 2

    /** One tone: hz, seconds, wave, loudness 0..1, slide in semitones over the tone, square duty. */
    private class Tone(val hz: Float, val s: Float, val wave: Int = SQ, val v: Float = 0.4f, val slide: Float = 0f, val duty: Float = 0.5f)

    private fun make(name: String, echo: Float, vararg tones: Tone) {
        val body = tones.sumOf { (it.s * RATE).toInt() }
        val echoN = (0.085f * RATE).toInt()
        val total = (body + if (echo > 0f) echoN * 2 else 0).coerceAtLeast(64)
        val mix = FloatArray(total); var i = 0
        val rnd = java.util.Random(name.hashCode().toLong()); var held = 0f
        for (t in tones) {
            val n = (t.s * RATE).toInt(); var ph = 0f; var ph2 = 0f
            for (k in 0 until n) {
                val f = t.hz * 2f.pow(t.slide * k / n / 12f)
                ph = (ph + f / RATE) % 1f; ph2 = (ph2 + 2f * f / RATE) % 1f
                val w = when (t.wave) {
                    SQ -> (if (ph < t.duty) 1f else -1f) + 0.25f * (if (ph2 < 0.5f) 1f else -1f)
                    TRI -> (4f * kotlin.math.abs(ph - 0.5f) - 1f) * 1.15f
                    else -> { if (k % (1 + (8000f / t.hz).toInt()) == 0) held = rnd.nextFloat() * 2f - 1f; held }
                }
                // quick fade in, smooth fade out: no clicks
                val env = (k / 50f).coerceAtMost(1f) * exp(-4f * k / n.toFloat())
                mix[i++] += w * env * t.v
            }
        }
        if (echo > 0f) for (k in 0 until body) { mix[k + echoN] += mix[k] * echo; }
        if (echo > 0f) for (k in 0 until body) { mix[k + echoN * 2] += mix[k] * echo * echo }
        val pcm = ShortArray(total) { (mix[it].coerceIn(-1f, 1f) * 32000f).toInt().toShort() }
        val tr = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        tr.write(pcm, 0, pcm.size)
        tracks[name] = tr
    }

    fun init() {
        if (ready) return
        Thread {
            runCatching {
                make("wall", 0f, Tone(260f, 0.04f, SQ, 0.32f, -3f, 0.25f))
                make("you", 0.25f, Tone(520f, 0.07f, SQ, 0.45f, 2f, 0.25f))
                make("cpu", 0.25f, Tone(440f, 0.07f, SQ, 0.42f, -2f, 0.25f))
                make("point", 0.35f, Tone(880f, 0.08f, SQ, 0.4f, 0f, 0.25f), Tone(1320f, 0.08f, SQ, 0.4f), Tone(1760f, 0.22f, TRI, 0.55f, 2f))
                make("miss", 0.3f, Tone(330f, 0.35f, SQ, 0.42f, -12f, 0.5f), Tone(120f, 0.12f, NZ, 0.35f))
                make("place", 0.3f, Tone(660f, 0.07f, TRI, 0.5f), Tone(990f, 0.14f, TRI, 0.5f, 1f))
                make("tick", 0f, Tone(1500f, 0.02f, TRI, 0.25f))
                make("win", 0.3f, Tone(523f, 0.1f, SQ, 0.4f, 0f, 0.25f), Tone(659f, 0.1f, SQ, 0.4f, 0f, 0.25f), Tone(784f, 0.1f, SQ, 0.4f, 0f, 0.25f), Tone(1047f, 0.45f, TRI, 0.6f, 0.5f))
                make("lose", 0.3f, Tone(392f, 0.15f, SQ, 0.36f), Tone(330f, 0.15f, SQ, 0.36f), Tone(262f, 0.5f, SQ, 0.36f, -2f))
                make("launch", 0.2f, Tone(220f, 0.12f, SQ, 0.42f, 12f, 0.25f))
                make("brick", 0.2f, Tone(760f, 0.05f, SQ, 0.38f, 3f, 0.25f), Tone(2400f, 0.04f, NZ, 0.18f))
                make("hard", 0.15f, Tone(200f, 0.06f, SQ, 0.42f, -2f), Tone(1200f, 0.04f, NZ, 0.2f))
                make("cap", 0.3f, Tone(990f, 0.06f, TRI, 0.5f), Tone(1480f, 0.14f, TRI, 0.5f, 3f))
                make("level", 0.35f, Tone(660f, 0.1f, SQ, 0.4f, 0f, 0.25f), Tone(880f, 0.1f, SQ, 0.4f, 0f, 0.25f), Tone(1320f, 0.3f, TRI, 0.55f, 2f))
                make("turn", 0f, Tone(620f, 0.035f, TRI, 0.42f, 3f))
                make("lock", 0.15f, Tone(180f, 0.06f, SQ, 0.4f, -4f), Tone(600f, 0.03f, NZ, 0.22f))
                make("row", 0.35f, Tone(880f, 0.07f, SQ, 0.4f, 0f, 0.25f), Tone(1175f, 0.07f, SQ, 0.4f, 0f, 0.25f), Tone(1568f, 0.2f, TRI, 0.55f, 3f), Tone(3000f, 0.1f, NZ, 0.18f))
                make("flip", 0f, Tone(240f, 0.045f, SQ, 0.36f, 4f, 0.25f), Tone(900f, 0.02f, NZ, 0.2f))
                make("bump", 0.25f, Tone(820f, 0.07f, SQ, 0.42f, -5f, 0.25f), Tone(2000f, 0.03f, NZ, 0.2f))
                make("target", 0.25f, Tone(1100f, 0.06f, TRI, 0.55f, 4f))
                make("all", 0.35f, Tone(880f, 0.1f, SQ, 0.4f, 0f, 0.25f), Tone(1320f, 0.1f, SQ, 0.4f, 0f, 0.25f), Tone(1760f, 0.25f, TRI, 0.55f, 2f))
                make("ramp", 0.3f, Tone(330f, 0.25f, SQ, 0.4f, 19f, 0.25f), Tone(1320f, 0.12f, TRI, 0.5f))
                ready = true
            }
        }.start()
    }

    fun play(name: String) {
        if (!ready) return
        val t = tracks[name] ?: return
        runCatching { if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop(); t.reloadStaticData(); t.play() }
    }
    fun tick() = play("tick")
}
