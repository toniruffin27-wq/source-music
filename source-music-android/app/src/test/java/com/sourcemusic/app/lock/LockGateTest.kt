package com.sourcemusic.app.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockGateTest {
    @Test fun unlocksWith0110() {
        val g = LockGate()
        assertTrue(g.isLocked)
        assertEquals(UnlockResult.Unlocked, g.submit("0110"))
        assertFalse(g.isLocked)
        g.lock()
        assertTrue(g.isLocked)
    }

    @Test fun rejectsWrongCodes() {
        for (code in listOf("0000", "1100", "0111", "1234", "011", "01100", "")) {
            val g = LockGate()
            assertTrue(code, g.submit(code) is UnlockResult.Wrong)
            assertTrue(g.isLocked)
        }
    }

    @Test fun fiveWrongTriesLockOutFor30Seconds() {
        var now = 1_000_000L
        val g = LockGate { now }
        repeat(4) { assertTrue(g.submit("9999") is UnlockResult.Wrong) }
        assertEquals(UnlockResult.LockedOut(30), g.submit("9999"))
        assertTrue(g.submit("0110") is UnlockResult.LockedOut)
        now += 30_001L
        assertEquals(UnlockResult.Unlocked, g.submit("0110"))
    }

    @Test fun onlyTheHashShips() {
        assertEquals(LockGate.HASH, LockGate.hash(LockGate.SALT, "0110"))
        assertEquals(4, LockGate.CODE_LENGTH)
    }
}
