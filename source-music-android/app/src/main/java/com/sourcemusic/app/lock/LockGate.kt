package com.sourcemusic.app.lock

import android.content.Context
import java.security.MessageDigest

sealed interface UnlockResult {
    data object Unlocked : UnlockResult
    data class Wrong(val triesLeft: Int) : UnlockResult
    data class LockedOut(val secondsLeft: Long) : UnlockResult
}

/** Persistence boundary for failed attempts and the lockout deadline. */
interface LockStateStore {
    var fails: Int
    var lockUntil: Long
    var lockoutLevel: Int
}

class InMemoryLockStateStore(
    override var fails: Int = 0,
    override var lockUntil: Long = 0L,
    override var lockoutLevel: Int = 0,
) : LockStateStore

class PrefsLockStateStore(context: Context) : LockStateStore {
    private val prefs = context.applicationContext.getSharedPreferences("source_music_lock", Context.MODE_PRIVATE)
    override var fails: Int
        get() = prefs.getInt("fails", 0)
        set(v) { prefs.edit().putInt("fails", v).apply() }
    override var lockUntil: Long
        get() = prefs.getLong("lock_until", 0L)
        set(v) { prefs.edit().putLong("lock_until", v).apply() }
    override var lockoutLevel: Int
        get() = prefs.getInt("lockout_level", 0)
        set(v) { prefs.edit().putInt("lockout_level", v).apply() }
}

/**
 * Launch / "Lock App" code gate. Only SHA-256(salt + code) ships. Failed attempts and the lockout
 * deadline survive process death and reboot; lockout grows 30s, 60s, 120s ... capped at 15 minutes.
 * The app always starts locked. Saved music is never touched by this gate.
 */
class LockGate(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val store: LockStateStore = InMemoryLockStateStore(),
) {
    var isLocked: Boolean = true
        private set

    fun lock() { isLocked = true }

    /** Seconds left on the current lockout, or 0. Used to show status as soon as the lock screen opens. */
    fun lockoutSecondsLeft(now: Long = clock()): Long =
        if (now < store.lockUntil) (store.lockUntil - now + 999) / 1000 else 0L

    fun submit(code: String): UnlockResult {
        val now = clock()
        if (now < store.lockUntil) return UnlockResult.LockedOut((store.lockUntil - now + 999) / 1000)
        if (check(code)) {
            store.fails = 0
            store.lockUntil = 0L
            store.lockoutLevel = 0
            isLocked = false
            return UnlockResult.Unlocked
        }
        val fails = store.fails + 1
        if (fails >= MAX_TRIES) {
            val level = store.lockoutLevel + 1
            val wait = lockoutMs(level)
            store.fails = 0
            store.lockoutLevel = level
            store.lockUntil = now + wait
            return UnlockResult.LockedOut(wait / 1000)
        }
        store.fails = fails
        return UnlockResult.Wrong(MAX_TRIES - fails)
    }

    companion object {
        const val CODE_LENGTH = 4
        const val MAX_TRIES = 5
        const val LOCKOUT_MS = 30_000L
        const val MAX_LOCKOUT_MS = 900_000L
        const val SALT = "sm-lock-v1-4b8e21d0"
        const val HASH = "5b919ae048ed03b1e24dafc6dd8bc6c5578c7e56fed7357df3b442c124434676"

        /** 30s, 60s, 120s, 240s, 480s, then capped at 900s. */
        fun lockoutMs(level: Int): Long {
            val shift = (level - 1).coerceIn(0, 5)
            return (LOCKOUT_MS shl shift).coerceAtMost(MAX_LOCKOUT_MS)
        }

        fun hash(salt: String, code: String): String =
            MessageDigest.getInstance("SHA-256").digest((salt + code).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        fun check(code: String): Boolean =
            MessageDigest.isEqual(hash(SALT, code).toByteArray(), HASH.toByteArray())
    }
}
