package com.metavitae.artar

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/**
 * Music (founder, Nov 27, pick C): real recorded instruments (CC0 VSCO-2-CE / FreePats samples, the same set as
 * The Sound Portrait) on Home and the score screens; original 8-bit chip loops while you play. Made by CC from
 * those samples and from square/triangle/noise waves; nothing from any old game. One player at a time.
 * 0.3.1 (founder: "sad", TETRAR "repetitive and annoying", PINGBAR closest): all major keys, 4-part songs of 32 bars
 * (about a minute each) whose tune comes back with new notes, a soft triangle lead for TETRAR.
 */
object Music {
    private var mp: MediaPlayer? = null
    private var cur = 0
    private val ui = Handler(Looper.getMainLooper())

    fun isOn(c: Context) = c.getSharedPreferences("artar", Context.MODE_PRIVATE).getBoolean("music", true)
    fun setOn(c: Context, on: Boolean) { c.getSharedPreferences("artar", Context.MODE_PRIVATE).edit().putBoolean("music", on).apply(); if (!on) stop() }

    fun forGame(id: String) = when (id) { "breakar" -> R.raw.music_breakar; "tetrar" -> R.raw.music_tetrar; "pingbar" -> R.raw.music_pingbar; else -> R.raw.music_pongar }

    /** Start a track (loop = keeps going); the same looping track already playing is left alone. */
    fun play(c: Context, res: Int, loop: Boolean, vol: Float) {
        if (!isOn(c)) return
        if (loop && res == cur && mp?.isPlaying == true) return
        stop()
        val p = runCatching { MediaPlayer.create(c.applicationContext, res, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(), 0) }.getOrNull() ?: return
        p.isLooping = loop; p.setVolume(vol, vol)
        if (!loop) p.setOnCompletionListener { if (mp === it) { it.release(); mp = null; cur = 0 } }
        mp = p; cur = res
        runCatching { p.start() }
    }

    fun stop() {
        ui.removeCallbacksAndMessages(null)
        val p = mp ?: return
        mp = null; cur = 0
        runCatching { p.stop() }; runCatching { p.release() }
    }
}
