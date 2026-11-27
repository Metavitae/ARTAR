package com.metavitae.artar

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A plain .txt per game on the phone (what happened, never the camera picture). CC reads it over adb:
 * adb shell run-as com.metavitae.artar cat files/diary-pongar.txt
 */
object Diary {
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    fun file(c: Context, name: String) = File(c.filesDir, "diary-$name.txt")
    fun write(c: Context, name: String, line: String) {
        runCatching {
            val f = file(c, name)
            if (f.length() > 400_000) f.writeText(f.readLines().takeLast(1500).joinToString("\n") + "\n")
            f.appendText(fmt.format(Date()) + "  " + line + "\n")
        }
    }
    fun tail(c: Context, name: String, n: Int): List<String> = runCatching { file(c, name).readLines().takeLast(n) }.getOrDefault(emptyList())
}
