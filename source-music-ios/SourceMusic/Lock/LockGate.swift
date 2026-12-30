import CryptoKit
import Foundation

enum UnlockResult: Equatable {
    case unlocked
    case wrong(triesLeft: Int)
    case lockedOut(secondsLeft: Int)
}

/// Persistence boundary for failed attempts and the lockout deadline.
protocol LockStateStore: AnyObject {
    var fails: Int { get set }
    var lockUntil: TimeInterval { get set }
    var lockoutLevel: Int { get set }
}

final class InMemoryLockStateStore: LockStateStore {
    var fails = 0
    var lockUntil: TimeInterval = 0
    var lockoutLevel = 0
}

final class UserDefaultsLockStateStore: LockStateStore {
    private let defaults: UserDefaults
    private let prefix = "source_music_lock."
    init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    var fails: Int {
        get { defaults.integer(forKey: prefix + "fails") }
        set { defaults.set(newValue, forKey: prefix + "fails") }
    }
    var lockUntil: TimeInterval {
        get { defaults.double(forKey: prefix + "lock_until") }
        set { defaults.set(newValue, forKey: prefix + "lock_until") }
    }
    var lockoutLevel: Int {
        get { defaults.integer(forKey: prefix + "lockout_level") }
        set { defaults.set(newValue, forKey: prefix + "lockout_level") }
    }
}

/// Launch / "Lock App" code gate. Only SHA-256(salt + code) ships. Failed attempts and the lockout
/// deadline survive process death and reboot; lockout grows 30s, 60s, 120s ... capped at 15 minutes.
/// The app always starts locked. Saved music is never touched by this gate.
final class LockGate {
    static let codeLength = 4
    static let maxTries = 5
    static let lockoutSeconds: TimeInterval = 30
    static let maxLockoutSeconds: TimeInterval = 900
    static let salt = "sm-lock-v1-4b8e21d0"
    static let hash = "5b919ae048ed03b1e24dafc6dd8bc6c5578c7e56fed7357df3b442c124434676"

    private(set) var isLocked = true
    private let clock: () -> Date
    private let store: LockStateStore

    init(clock: @escaping () -> Date = { Date() }, store: LockStateStore = InMemoryLockStateStore()) {
        self.clock = clock
        self.store = store
    }

    static func sha256(_ salt: String, _ code: String) -> String {
        SHA256.hash(data: Data((salt + code).utf8)).map { String(format: "%02x", $0) }.joined()
    }

    static func check(_ code: String) -> Bool {
        let a = Array(sha256(salt, code).utf8), b = Array(hash.utf8)
        guard a.count == b.count else { return false }
        var diff: UInt8 = 0
        for i in 0..<a.count { diff |= a[i] ^ b[i] }
        return diff == 0
    }

    /// 30s, 60s, 120s, 240s, 480s, then capped at 900s.
    static func lockoutWait(level: Int) -> TimeInterval {
        let shift = min(max(level - 1, 0), 5)
        return min(lockoutSeconds * pow(2, Double(shift)), maxLockoutSeconds)
    }

    func lockoutSecondsLeft(now: Date? = nil) -> Int {
        let t = (now ?? clock()).timeIntervalSince1970
        return t < store.lockUntil ? Int(ceil(store.lockUntil - t)) : 0
    }

    func lock() { isLocked = true }

    func submit(_ code: String) -> UnlockResult {
        let now = clock()
        let t = now.timeIntervalSince1970
        if t < store.lockUntil { return .lockedOut(secondsLeft: Int(ceil(store.lockUntil - t))) }
        if Self.check(code) {
            store.fails = 0
            store.lockUntil = 0
            store.lockoutLevel = 0
            isLocked = false
            return .unlocked
        }
        let fails = store.fails + 1
        if fails >= Self.maxTries {
            let level = store.lockoutLevel + 1
            let wait = Self.lockoutWait(level: level)
            store.fails = 0
            store.lockoutLevel = level
            store.lockUntil = t + wait
            return .lockedOut(secondsLeft: Int(wait))
        }
        store.fails = fails
        return .wrong(triesLeft: Self.maxTries - fails)
    }
}
