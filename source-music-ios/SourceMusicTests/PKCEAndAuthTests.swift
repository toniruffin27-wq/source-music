import XCTest
@testable import SourceMusic

final class PKCETests: XCTestCase {
    func testChallengeMatchesRFC7636AppendixB() {
        XCTAssertEqual(PKCE.challengeS256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
                       "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
    }

    func testVerifierIsURLSafe43Chars() {
        let v = PKCE.generateVerifier()
        XCTAssertEqual(v.count, 43)
        XCTAssertNil(v.range(of: "[^A-Za-z0-9_-]", options: .regularExpression))
        XCTAssertNotEqual(v, PKCE.generateVerifier())
        XCTAssertEqual(PKCE.method, "S256")
    }
}

private final class FakeTokenEndpoint: TokenEndpoint {
    var refreshCalls = 0
    var lastVerifier: String?
    var failRefresh = false

    func exchange(code: String, verifier: String, redirectURI: String) async throws -> TokenSet {
        lastVerifier = verifier
        return TokenSet(accessToken: "access-1", refreshToken: "refresh-1", expiresAt: Date().addingTimeInterval(3600))
    }

    func refresh(refreshToken: String) async throws -> TokenSet {
        refreshCalls += 1
        try await Task.sleep(nanoseconds: 100_000_000)
        if failRefresh { throw AuthError.tokenEndpoint(401) }
        return TokenSet(accessToken: "access-refreshed", refreshToken: nil, expiresAt: Date().addingTimeInterval(3600))
    }
}

final class AuthManagerTests: XCTestCase {
    private func makeAuth(store: TokenStore, endpoint: TokenEndpoint) -> AuthManager {
        AuthManager(authorizeEndpoint: URL(string: "https://account.example/oauth2/authorize")!,
                    clientId: "key", redirectURI: "sourcemusic://oauth/callback", store: store, endpoint: endpoint)
    }

    func testAuthorizationURLUsesPKCES256AndExchangeSendsVerifier() async throws {
        let endpoint = FakeTokenEndpoint()
        let store = InMemoryTokenStore()
        let auth = makeAuth(store: store, endpoint: endpoint)
        let request = await auth.beginAuthorization()
        let items = URLComponents(url: request.url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func value(_ name: String) -> String? { items.first(where: { $0.name == name })?.value }
        XCTAssertEqual(value("response_type"), "code")
        XCTAssertEqual(value("code_challenge_method"), "S256")
        XCTAssertEqual(value("code_challenge"), PKCE.challengeS256(request.verifier))
        try await auth.completeAuthorization(callbackURL: URL(string: "sourcemusic://oauth/callback?code=abc&state=\(request.state)")!)
        XCTAssertEqual(endpoint.lastVerifier, request.verifier)
        let signedIn = await auth.isSignedIn
        XCTAssertTrue(signedIn)
    }

    func testStateMismatchRejected() async {
        let auth = makeAuth(store: InMemoryTokenStore(), endpoint: FakeTokenEndpoint())
        _ = await auth.beginAuthorization()
        do {
            try await auth.completeAuthorization(code: "abc", state: "forged")
            XCTFail("expected stateMismatch")
        } catch {
            XCTAssertEqual(error as? AuthError, .stateMismatch)
        }
    }

    func testSilentRefreshHappensOnceForConcurrentCallers() async {
        let endpoint = FakeTokenEndpoint()
        let store = InMemoryTokenStore(TokenSet(accessToken: "old", refreshToken: "refresh-1", expiresAt: Date().addingTimeInterval(10)))
        let auth = makeAuth(store: store, endpoint: endpoint)
        async let a = auth.validAccessToken()
        async let b = auth.validAccessToken()
        async let c = auth.validAccessToken()
        let tokens = await [a, b, c]
        XCTAssertEqual(tokens, ["access-refreshed", "access-refreshed", "access-refreshed"])
        XCTAssertEqual(endpoint.refreshCalls, 1)
        XCTAssertEqual(store.load()?.refreshToken, "refresh-1")
    }

    func testFailedRefreshSignsOut() async {
        let endpoint = FakeTokenEndpoint()
        endpoint.failRefresh = true
        let store = InMemoryTokenStore(TokenSet(accessToken: "old", refreshToken: "r", expiresAt: Date.distantPast))
        let auth = makeAuth(store: store, endpoint: endpoint)
        let token = await auth.validAccessToken()
        XCTAssertNil(token)
        XCTAssertNil(store.load())
    }

    func testKeychainRoundTrip() throws {
        let store = KeychainTokenStore(service: "com.sourcemusic.app.tests.\(UUID().uuidString)")
        let tokens = TokenSet(accessToken: "a", refreshToken: "r", expiresAt: Date(timeIntervalSince1970: 1_000))
        do {
            try store.save(tokens)
        } catch KeychainError.status(let status) where status == errSecMissingEntitlement {
            throw XCTSkip("Keychain unavailable for unsigned simulator host")
        }
        XCTAssertEqual(store.load(), tokens)
        store.clear()
        XCTAssertNil(store.load())
    }
}
