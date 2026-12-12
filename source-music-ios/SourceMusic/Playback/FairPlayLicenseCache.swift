import AVFoundation
import Foundation

/// FairPlay Streaming key handling with persistable (offline) content keys.
/// Keys are written to app-private Application Support/offline_drm with NSFileProtectionComplete and
/// reused for offline playback; renew() re-requests keys before the 30-day licence window ends.
final class FairPlayLicenseCache: NSObject, AVContentKeySessionDelegate {
    let session: AVContentKeySession
    private let store: OfflineFileStore
    private let certificateURL: URL?
    private let licenseURL: () -> URL?
    private let queue = DispatchQueue(label: "com.sourcemusic.fairplay")

    init(store: OfflineFileStore, certificateURL: URL?, licenseURL: @escaping () -> URL?) {
        self.store = store
        self.certificateURL = certificateURL
        self.licenseURL = licenseURL
        self.session = AVContentKeySession(keySystem: .fairPlayStreaming)
        super.init()
        session.setDelegate(self, queue: queue)
    }

    func attach(_ asset: AVURLAsset) {
        session.addContentKeyRecipient(asset)
    }

    /// Re-requests the key for a saved track; the delegate persists the fresh key.
    func renew(contentIdentifier: String) {
        session.processContentKeyRequest(withIdentifier: contentIdentifier, initializationData: nil, options: nil)
    }

    private static func keyFileName(_ identifier: String) -> String {
        "key-" + PKCE.base64URL(Data(identifier.utf8)) + ".fpk"
    }

    // MARK: AVContentKeySessionDelegate

    func contentKeySession(_ session: AVContentKeySession, didProvide keyRequest: AVContentKeyRequest) {
        let identifier = (keyRequest.identifier as? String) ?? ""
        if let saved = store.read(name: Self.keyFileName(identifier)) {
            keyRequest.processContentKeyResponse(AVContentKeyResponse(fairPlayStreamingKeyResponseData: saved))
            return
        }
        do {
            try keyRequest.respondByRequestingPersistableContentKeyRequestAndReturnError()
        } catch {
            fetchKey(for: keyRequest, identifier: identifier, persist: false)
        }
    }

    func contentKeySession(_ session: AVContentKeySession, didProvide keyRequest: AVPersistableContentKeyRequest) {
        let identifier = (keyRequest.identifier as? String) ?? ""
        fetchKey(for: keyRequest, identifier: identifier, persist: true)
    }

    func contentKeySession(_ session: AVContentKeySession, contentKeyRequest keyRequest: AVContentKeyRequest, didFailWithError err: Error) {
        NSLog("FairPlay key request failed: \(err.localizedDescription)")
    }

    private func fetchKey(for keyRequest: AVContentKeyRequest, identifier: String, persist: Bool) {
        guard let certificateURL = certificateURL, let licenseURL = licenseURL() else {
            keyRequest.processContentKeyResponseError(SevenDigitalError.badResponse)
            return
        }
        URLSession.shared.dataTask(with: certificateURL) { certificate, _, error in
            guard let certificate = certificate, error == nil else {
                keyRequest.processContentKeyResponseError(error ?? SevenDigitalError.badResponse)
                return
            }
            keyRequest.makeStreamingContentKeyRequestData(
                forApp: certificate,
                contentIdentifier: Data(identifier.utf8),
                options: [AVContentKeyRequestProtocolVersionsKey: [1]]
            ) { spc, error in
                guard let spc = spc, error == nil else {
                    keyRequest.processContentKeyResponseError(error ?? SevenDigitalError.badResponse)
                    return
                }
                var request = URLRequest(url: licenseURL)
                request.httpMethod = "POST"
                request.httpBody = spc
                URLSession.shared.dataTask(with: request) { ckc, _, error in
                    guard let ckc = ckc, error == nil else {
                        keyRequest.processContentKeyResponseError(error ?? SevenDigitalError.badResponse)
                        return
                    }
                    var responseData = ckc
                    if persist, let persistable = keyRequest as? AVPersistableContentKeyRequest,
                       let key = try? persistable.persistableContentKey(fromKeyVendorResponse: ckc, options: nil) {
                        _ = try? self.store.write(key, name: Self.keyFileName(identifier))
                        responseData = key
                    }
                    keyRequest.processContentKeyResponse(AVContentKeyResponse(fairPlayStreamingKeyResponseData: responseData))
                }.resume()
            }
        }.resume()
    }
}
