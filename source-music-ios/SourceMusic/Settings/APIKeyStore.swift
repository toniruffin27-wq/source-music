import Foundation
import Security

/// On-device secrets: an optional YouTube Data API key for search, and an optional fine-grained
/// GitHub PAT used only to send IssueEvents to the Source Hub issues queue. Stored in the Keychain; never logged.
protocol APIKeyStore: AnyObject {
    var youTubeAPIKey: String { get set }
    var githubPat: String { get set }
}

final class InMemoryAPIKeyStore: APIKeyStore {
    var youTubeAPIKey = ""
    var githubPat = ""
}

final class KeychainAPIKeyStore: APIKeyStore {
    private let service = "com.sourcemusic.app.apikeys"

    var youTubeAPIKey: String {
        get { read("youtube_api_key") }
        set { write("youtube_api_key", newValue) }
    }
    var githubPat: String {
        get { read("github_pat") }
        set { write("github_pat", newValue) }
    }

    private func base(_ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account]
    }

    private func read(_ account: String) -> String {
        var q = base(account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return "" }
        return String(data: data, encoding: .utf8) ?? ""
    }

    private func write(_ account: String, _ value: String) {
        SecItemDelete(base(account) as CFDictionary)
        let v = value.trimmingCharacters(in: .whitespacesAndNewlines)
        if v.isEmpty { return }
        var q = base(account)
        q[kSecValueData as String] = Data(v.utf8)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }
}
