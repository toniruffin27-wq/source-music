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
        val g = LockGate({ now })
        repeat(4) { assertTrue(g.submit("9999") is UnlockResult.Wrong) }
        assertEquals(UnlockResult.LockedOut(30), g.submit("9999"))
        assertEquals(30L, g.lockoutSecondsLeft())
        assertTrue(g.submit("0110") is UnlockResult.LockedOut)
        now += 30_001L
        assertEquals(UnlockResult.Unlocked, g.submit("0110"))
    }

    @Test fun lockoutGrowsExponentiallyAndResetsAfterUnlock() {
        var now = 1_000_000L
        val g = LockGate({ now })
        repeat(5) { g.submit("9999") }
        assertEquals(UnlockResult.LockedOut(30), g.submit("0110"))
        now += 30_001L
        repeat(4) { g.submit("9999") }
        assertEquals(UnlockResult.LockedOut(60), g.submit("9999"))
        now += 60_001L
        repeat(4) { g.submit("9999") }
        assertEquals(UnlockResult.LockedOut(120), g.submit("9999"))
        now += 120_001L
        assertEquals(UnlockResult.Unlocked, g.submit("0110"))
        assertEquals(30_000L, LockGate.lockoutMs(1))
        assertEquals(60_000L, LockGate.lockoutMs(2))
        assertEquals(LockGate.MAX_LOCKOUT_MS, LockGate.lockoutMs(20))
    }

    @Test fun failedAttemptsAndDeadlinePersistAcrossRestart() {
        var now = 2_000_000L
        val store = InMemoryLockStateStore()
        val first = LockGate({ now }, store)
        repeat(2) { first.submit("9999") }
        val reopened = LockGate({ now }, store)
        assertTrue("app must start locked after restart", reopened.isLocked)
        repeat(2) { assertTrue(reopened.submit("9999") is UnlockResult.Wrong) }
        assertEquals(UnlockResult.LockedOut(30), reopened.submit("9999"))

        val afterRestart = LockGate({ now }, store)
        assertTrue(afterRestart.submit("0110") is UnlockResult.LockedOut)
        assertEquals(30L, afterRestart.lockoutSecondsLeft())
        now += 30_001L
        assertEquals(UnlockResult.Unlocked, afterRestart.submit("0110"))
    }

    @Test fun onlyTheHashShips() {
        assertEquals(LockGate.HASH, LockGate.hash(LockGate.SALT, "0110"))
        assertEquals(4, LockGate.CODE_LENGTH)
    }
}
