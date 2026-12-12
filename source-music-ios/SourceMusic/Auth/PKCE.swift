import CryptoKit
import Foundation
import Security

/// RFC 7636 Proof Key for Code Exchange, S256 only.
enum PKCE {
    static let method = "S256"

    static func generateVerifier() -> String { randomURLSafe(byteCount: 32) }
    static func generateState() -> String { randomURLSafe(byteCount: 16) }

    static func challengeS256(_ verifier: String) -> String {
        let digest = SHA256.hash(data: Data(verifier.utf8))
        return base64URL(Data(digest))
    }

    static func base64URL(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private static func randomURLSafe(byteCount: Int) -> String {
        var bytes = [UInt8](repeating: 0, count: byteCount)
        let status = SecRandomCopyBytes(kSecRandomDefault, byteCount, &bytes)
        precondition(status == errSecSuccess, "SecRandomCopyBytes failed")
        return base64URL(Data(bytes))
    }
}
