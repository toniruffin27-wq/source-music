package com.sourcemusic.app.lock

import java.security.MessageDigest

sealed interface UnlockResult {
    data object Unlocked : UnlockResult
    data class Wrong(val triesLeft: Int) : UnlockResult
    data class LockedOut(val secondsLeft: Long) : UnlockResult
}

/**
 * Launch / "Lock App" code gate, same as SourceBots, Great Source and Sevz: the 0110 code is shipped only as
 * SHA-256(salt + code). 5 wrong tries = 30 s wait.
 */
class LockGate(private val clock: () -> Long = { System.currentTimeMillis() }) {
    var isLocked: Boolean = true
        private set
    private var fails = 0
    private var lockUntil = 0L

    fun lock() { isLocked = true }

    fun submit(code: String): UnlockResult {
        val now = clock()
        if (now < lockUntil) return UnlockResult.LockedOut((lockUntil - now + 999) / 1000)
        if (check(code)) {
            fails = 0; lockUntil = 0L; isLocked = false
            return UnlockResult.Unlocked
        }
        fails++
        if (fails >= MAX_TRIES) {
            fails = 0
            lockUntil = now + LOCKOUT_MS
            return UnlockResult.LockedOut(LOCKOUT_MS / 1000)
        }
        return UnlockResult.Wrong(MAX_TRIES - fails)
    }

    companion object {
        const val CODE_LENGTH = 4
        const val MAX_TRIES = 5
        const val LOCKOUT_MS = 30_000L
        const val SALT = "sm-lock-v1-4b8e21d0"
        const val HASH = "5b919ae048ed03b1e24dafc6dd8bc6c5578c7e56fed7357df3b442c124434676"

        fun hash(salt: String, code: String): String =
            MessageDigest.getInstance("SHA-256").digest((salt + code).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        fun check(code: String): Boolean =
            MessageDigest.isEqual(hash(SALT, code).toByteArray(), HASH.toByteArray())
    }
}
