package com.kithe.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SealTest {
    @Test fun opensWithTheSameKey() {
        val key = Seal.newKey(); val msg = "bet 100 on red".toByteArray()
        assertArrayEquals(msg, Seal(key).open(Seal(key).close(msg)))
    }
    @Test fun wrongKeyOpensNothing() { assertNull(Seal(Seal.newKey()).open(Seal(Seal.newKey()).close("hit".toByteArray()))) }
    @Test fun changedOnTheWayOpensNothing() {
        val s = Seal(Seal.newKey()); val b = s.close("stand".toByteArray()); b[b.size - 1] = (b[b.size - 1].toInt() xor 1).toByte()
        assertNull(s.open(b))
    }
    @Test fun junkOpensNothing() { val s = Seal(Seal.newKey()); assertNull(s.open(ByteArray(5))); assertNull(s.open(ByteArray(4000))) }
}
