import Foundation

protocol TokenEndpoint: AnyObject {
    func exchange(code: String, verifier: String, redirectURI: String) async throws -> TokenSet
    func refresh(refreshToken: String) async throws -> TokenSet
}

struct AuthorizationRequest {
    let url: URL
    let state: String
    let verifier: String
}

enum AuthError: Error, Equatable {
    case noPendingAuthorization
    case stateMismatch
    case missingCode
    case tokenEndpoint(Int)
    case cancelled
}

/// OAuth 2.0 Authorization Code + PKCE (S256). validAccessToken() refreshes silently;
/// concurrent callers share a single in-flight refresh.
actor AuthManager {
    private let authorizeEndpoint: URL
    private let clientId: String
    private let redirectURI: String
    private let store: TokenStore
    private let endpoint: TokenEndpoint
    private let now: () -> Date
    private let refreshSkew: TimeInterval
    private var pending: AuthorizationRequest?
    private var refreshTask: Task<TokenSet?, Never>?

    init(
        authorizeEndpoint: URL,
        clientId: String,
        redirectURI: String,
        store: TokenStore,
        endpoint: TokenEndpoint,
        now: @escaping () -> Date = { Date() },
        refreshSkew: TimeInterval = 60
    ) {
        self.authorizeEndpoint = authorizeEndpoint
        self.clientId = clientId
        self.redirectURI = redirectURI
        self.store = store
        self.endpoint = endpoint
        self.now = now
        self.refreshSkew = refreshSkew
    }

    var isSignedIn: Bool { store.load() != nil }

    func beginAuthorization(scope: String = "catalogue user locker subscription stream") -> AuthorizationRequest {
        let verifier = PKCE.generateVerifier()
        let state = PKCE.generateState()
        var components = URLComponents(url: authorizeEndpoint, resolvingAgainstBaseURL: false) ?? URLComponents()
        components.queryItems = [
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "client_id", value: clientId),
            URLQueryItem(name: "redirect_uri", value: redirectURI),
            URLQueryItem(name: "scope", value: scope),
            URLQueryItem(name: "state", value: state),
            URLQueryItem(name: "code_challenge", value: PKCE.challengeS256(verifier)),
            URLQueryItem(name: "code_challenge_method", value: PKCE.method),
        ]
        let request = AuthorizationRequest(url: components.url ?? authorizeEndpoint, state: state, verifier: verifier)
        pending = request
        return request
    }

    func completeAuthorization(callbackURL: URL) async throws {
        let items = URLComponents(url: callbackURL, resolvingAgainstBaseURL: false)?.queryItems ?? []
        guard let code = items.first(where: { $0.name == "code" })?.value else { throw AuthError.missingCode }
        let state = items.first(where: { $0.name == "state" })?.value ?? ""
        try await completeAuthorization(code: code, state: state)
    }

    func completeAuthorization(code: String, state: String) async throws {
        guard let request = pending else { throw AuthError.noPendingAuthorization }
        guard request.state == state else { throw AuthError.stateMismatch }
        let tokens = try await endpoint.exchange(code: code, verifier: request.verifier, redirectURI: redirectURI)
        try store.save(tokens)
        pending = nil
    }

    func validAccessToken() async -> String? {
        if let inFlight = refreshTask {
            return await inFlight.value?.accessToken
        }
        guard let current = store.load() else { return nil }
        if current.expiresAt.timeIntervalSince(now()) > refreshSkew {
            return current.accessToken
        }
        guard let refreshToken = current.refreshToken else {
            store.clear()
            return nil
        }
        let endpoint = self.endpoint
        let task = Task<TokenSet?, Never> {
            try? await endpoint.refresh(refreshToken: refreshToken)
        }
        refreshTask = task
        let result = await task.value
        refreshTask = nil
        guard var fresh = result else {
            store.clear()
            return nil
        }
        if fresh.refreshToken == nil { fresh.refreshToken = refreshToken }
        try? store.save(fresh)
        return fresh.accessToken
    }

    func signOut() {
        store.clear()
    }
}

final class HTTPTokenEndpoint: TokenEndpoint {
    private let tokenURL: URL
    private let clientId: String
    private let session: URLSession

    init(tokenURL: URL, clientId: String, session: URLSession = .shared) {
        self.tokenURL = tokenURL
        self.clientId = clientId
        self.session = session
    }

    func exchange(code: String, verifier: String, redirectURI: String) async throws -> TokenSet {
        try await post([
            "grant_type": "authorization_code",
            "code": code,
            "code_verifier": verifier,
            "redirect_uri": redirectURI,
            "client_id": clientId,
        ])
    }

    func refresh(refreshToken: String) async throws -> TokenSet {
        try await post(["grant_type": "refresh_token", "refresh_token": refreshToken, "client_id": clientId])
    }

    private func post(_ form: [String: String]) async throws -> TokenSet {
        var request = URLRequest(url: tokenURL)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        var components = URLComponents()
        components.queryItems = form.map { URLQueryItem(name: $0.key, value: $0.value) }
        request.httpBody = (components.percentEncodedQuery ?? "").data(using: .utf8)
        let (data, response) = try await session.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else { throw AuthError.tokenEndpoint(status) }
        let json = (try JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        guard let access = json["access_token"] as? String else { throw AuthError.tokenEndpoint(status) }
        let expiresIn = (json["expires_in"] as? NSNumber)?.doubleValue ?? 3600
        return TokenSet(
            accessToken: access,
            refreshToken: json["refresh_token"] as? String,
            expiresAt: Date().addingTimeInterval(expiresIn)
        )
    }
}
