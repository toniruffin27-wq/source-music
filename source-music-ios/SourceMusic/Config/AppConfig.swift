import Foundation

/// Values come from Info.plist, which is filled from Config/Base.xcconfig (+ optional Secrets.xcconfig).
struct AppConfig {
    let authBaseURL: URL
    let apiBaseURL: URL
    let consumerKey: String
    let shopId: String
    let redirectURI: String
    let fairPlayCertificateURL: URL?
    let sentryDSN: String

    /// Blank consumer key => Sandbox Preview provider.
    var useSandboxPreview: Bool { consumerKey.isEmpty }
    var authorizeEndpoint: URL { authBaseURL.appendingPathComponent("oauth2/authorize") }
    var tokenEndpoint: URL { authBaseURL.appendingPathComponent("oauth2/token") }
    static let callbackScheme = "sourcemusic"

    static func fromBundle(_ bundle: Bundle = .main) -> AppConfig {
        func value(_ key: String, _ fallback: String) -> String {
            let raw = (bundle.object(forInfoDictionaryKey: key) as? String)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return (raw.isEmpty || raw.hasPrefix("$(")) ? fallback : raw
        }
        let defaultAuth = URL(string: "https://account.7digital.com")!
        let defaultAPI = URL(string: "https://api.7digital.com/1.2")!
        return AppConfig(
            authBaseURL: URL(string: value("SevenDigitalAuthURL", defaultAuth.absoluteString)) ?? defaultAuth,
            apiBaseURL: URL(string: value("SevenDigitalAPIURL", defaultAPI.absoluteString)) ?? defaultAPI,
            consumerKey: value("SevenDigitalConsumerKey", ""),
            shopId: value("SevenDigitalShopID", "34"),
            redirectURI: "sourcemusic://oauth/callback",
            fairPlayCertificateURL: URL(string: value("SevenDigitalFairPlayCertificateURL", "")),
            sentryDSN: value("SentryDSN", "")
        )
    }
}
