import Foundation
import Security

struct TokenSet: Codable, Equatable {
    var accessToken: String
    var refreshToken: String?
    var expiresAt: Date
}

protocol TokenStore: AnyObject {
    func load() -> TokenSet?
    func save(_ tokens: TokenSet) throws
    func clear()
}

enum KeychainError: Error, Equatable {
    case status(OSStatus)
}

/// Refresh/access tokens in the Keychain, readable only on this device after first unlock.
final class KeychainTokenStore: TokenStore {
    private let service: String
    private let account = "oauth-tokens"

    init(service: String = "com.sourcemusic.app.tokens") {
        self.service = service
    }

    private func baseQuery() -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
    }

    func load() -> TokenSet? {
        var query = baseQuery()
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return nil }
        return try? JSONDecoder().decode(TokenSet.self, from: data)
    }

    func save(_ tokens: TokenSet) throws {
        let data = try JSONEncoder().encode(tokens)
        SecItemDelete(baseQuery() as CFDictionary)
        var attributes = baseQuery()
        attributes[kSecValueData as String] = data
        attributes[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = SecItemAdd(attributes as CFDictionary, nil)
        guard status == errSecSuccess else { throw KeychainError.status(status) }
    }

    func clear() {
        SecItemDelete(baseQuery() as CFDictionary)
    }
}

final class InMemoryTokenStore: TokenStore {
    private var tokens: TokenSet?
    init(_ tokens: TokenSet? = nil) { self.tokens = tokens }
    func load() -> TokenSet? { tokens }
    func save(_ tokens: TokenSet) throws { self.tokens = tokens }
    func clear() { tokens = nil }
}
