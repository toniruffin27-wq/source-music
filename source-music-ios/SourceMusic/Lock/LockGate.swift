import CryptoKit
import Foundation

enum UnlockResult: Equatable {
    case unlocked
    case wrong(triesLeft: Int)
    case lockedOut(secondsLeft: Int)
}

/// Launch / "Lock App" code gate, same as SourceBots, Great Source and Sevz: the 0110 code ships only as
/// SHA-256(salt + code). 5 wrong tries = 30 s wait.
final class LockGate {
    static let codeLength = 4
    static let maxTries = 5
    static let lockoutSeconds: TimeInterval = 30
    static let salt = "sm-lock-v1-4b8e21d0"
    static let hash = "5b919ae048ed03b1e24dafc6dd8bc6c5578c7e56fed7357df3b442c124434676"

    private(set) var isLocked = true
    private var fails = 0
    private var lockUntil = Date.distantPast
    private let clock: () -> Date

    init(clock: @escaping () -> Date = { Date() }) {
        self.clock = clock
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

    func lock() { isLocked = true }

    func submit(_ code: String) -> UnlockResult {
        let now = clock()
        if now < lockUntil { return .lockedOut(secondsLeft: Int(ceil(lockUntil.timeIntervalSince(now)))) }
        if Self.check(code) {
            fails = 0
            lockUntil = .distantPast
            isLocked = false
            return .unlocked
        }
        fails += 1
        if fails >= Self.maxTries {
            fails = 0
            lockUntil = now.addingTimeInterval(Self.lockoutSeconds)
            return .lockedOut(secondsLeft: Int(Self.lockoutSeconds))
        }
        return .wrong(triesLeft: Self.maxTries - fails)
    }
}
