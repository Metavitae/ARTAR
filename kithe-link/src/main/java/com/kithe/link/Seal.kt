package com.kithe.link

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A table's lock (Classic Casino, Nov 23 — founder: "would that be a way to hack into the users' devices?").
 * Every game move and the host's join details are sealed with AES-GCM using a key that only travels inside the
 * host's QR code on its screen: a phone that did not scan it can neither read the moves nor make one that opens.
 * Anything that does not open (wrong key, changed on the way, too big) is dropped without a word. Plain Java, so the
 * computer checks it too (SealTest).
 */
class Seal(key: ByteArray) {
    init { require(key.size == 16) { "a table key is 16 bytes" } }
    private val k = SecretKeySpec(key.copyOf(), "AES")
    private val rnd = SecureRandom()

    fun close(plain: ByteArray): ByteArray {
        require(plain.size <= MAX) { "message too big" }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv)) }
        return iv + c.doFinal(plain)
    }

    /** the message, or null if it was not sealed with this table's key (or was changed, or is too big) */
    fun open(sealed: ByteArray): ByteArray? {
        if (sealed.size < 12 + 16 || sealed.size > MAX + 28) return null
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, sealed, 0, 12)) }
            c.doFinal(sealed, 12, sealed.size - 12)
        } catch (_: Exception) { null }
    }

    companion object {
        /** the biggest game message (a link frame must fit in one 2 KB packet) */
        const val MAX = 1800
        fun newKey(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }
    }
}
