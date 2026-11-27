package com.metavitae.artar

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Original blips, made on the phone from square and triangle waves (no samples, nothing from any old game).
 */
object Sfx {
    private const val RATE = 44100
    private val tracks = HashMap<String, AudioTrack>()
    @Volatile private var ready = false

    /** One tone: hz, seconds, square or triangle, loudness 0..1. */
    private class Tone(val hz: Float, val s: Float, val square: Boolean = true, val v: Float = 0.22f)

    private fun make(name: String, vararg tones: Tone) {
        val total = tones.sumOf { (it.s * RATE).toInt() }
        val pcm = ShortArray(total.coerceAtLeast(64)); var i = 0
        for (t in tones) {
            val n = (t.s * RATE).toInt()
            for (k in 0 until n) {
                val ph = (k * t.hz / RATE) % 1f
                val w = if (t.square) (if (ph < 0.5f) 1f else -1f) else (4f * kotlin.math.abs(ph - 0.5f) - 1f)
                // quick fade in, smooth fade out: no clicks
                val env = (k / 60f).coerceAtMost(1f) * exp(-4.5f * k / n.toFloat())
                pcm[i++] = (w * env * t.v * 32767f).toInt().toShort()
            }
        }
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
                make("wall", Tone(240f, 0.035f))
                make("you", Tone(480f, 0.055f))
                make("cpu", Tone(420f, 0.055f))
                make("point", Tone(880f, 0.09f, true, 0.18f), Tone(1320f, 0.16f, false, 0.25f))
                make("miss", Tone(180f, 0.28f, true, 0.18f))
                make("place", Tone(660f, 0.07f, false, 0.3f), Tone(990f, 0.12f, false, 0.3f))
                make("tick", Tone(1500f, 0.018f, false, 0.12f))
                make("win", Tone(523f, 0.1f, false, 0.3f), Tone(659f, 0.1f, false, 0.3f), Tone(784f, 0.1f, false, 0.3f), Tone(1047f, 0.35f, false, 0.3f))
                make("lose", Tone(392f, 0.14f, true, 0.16f), Tone(330f, 0.14f, true, 0.16f), Tone(262f, 0.4f, true, 0.16f))
                make("launch", Tone(330f, 0.05f, false, 0.3f), Tone(660f, 0.08f, false, 0.3f))
                make("brick", Tone(720f, 0.05f, true, 0.18f))
                make("hard", Tone(200f, 0.05f, true, 0.2f))
                make("cap", Tone(990f, 0.06f, false, 0.3f), Tone(1480f, 0.1f, false, 0.3f))
                make("level", Tone(660f, 0.1f, false, 0.3f), Tone(990f, 0.18f, false, 0.3f))
                make("turn", Tone(600f, 0.03f, false, 0.25f))
                make("lock", Tone(220f, 0.05f, true, 0.18f))
                make("row", Tone(880f, 0.07f, false, 0.3f), Tone(1175f, 0.07f, false, 0.3f), Tone(1568f, 0.14f, false, 0.3f))
                make("flip", Tone(300f, 0.04f, true, 0.14f))
                make("bump", Tone(780f, 0.06f, true, 0.18f))
                make("target", Tone(1100f, 0.05f, false, 0.3f))
                make("all", Tone(880f, 0.1f, false, 0.3f), Tone(1320f, 0.18f, false, 0.3f))
                make("ramp", Tone(523f, 0.06f, false, 0.3f), Tone(784f, 0.06f, false, 0.3f), Tone(1047f, 0.12f, false, 0.3f))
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
