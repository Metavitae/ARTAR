package com.metavitae.artar.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class ChecksTest {
    @Test fun allRulesChecks() {
        val res = Checks.all()
        res.forEach { println((if (it.ok) "PASS " else "FAIL ") + it.name + " · " + it.detail) }
        assertTrue(res.filter { !it.ok }.joinToString("\n") { it.name + ": " + it.detail }, res.all { it.ok })
    }
}
