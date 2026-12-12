import SwiftUI
import WebKit

/// Receives messages from the IFrame Player page.
final class ScriptBridge: NSObject, WKScriptMessageHandler {
    var onMessage: (([String: Any]) -> Void)?

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let body = message.body as? [String: Any] else { return }
        onMessage?(body)
    }
}

/// One WKWebView hosting the official YouTube IFrame Player, kept alive across screens so playback continues while
/// it moves between the Now Playing card (240pt) and the pinned player (208pt). Always visible while a YouTube track
/// is current; paused when the scene leaves .active.
@MainActor
final class YouTubeHost {
    let webView: WKWebView
    private let bridge: ScriptBridge
    private var loadedId: String?
    private weak var controller: MusicController?

    init(controller: MusicController) {
        self.controller = controller
        let config = WKWebViewConfiguration()
        config.allowsInlineMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        let b = ScriptBridge()
        config.userContentController.add(b, name: "sourceMusic")
        bridge = b
        webView = WKWebView(frame: .zero, configuration: config)
        webView.isOpaque = false
        webView.backgroundColor = .black
        webView.scrollView.isScrollEnabled = false
        bridge.onMessage = { [weak self] body in
            Task { @MainActor in self?.handle(body) }
        }
    }

    private func handle(_ body: [String: Any]) {
        guard let controller else { return }
        let kind = body["kind"] as? String ?? ""
        let a = (body["a"] as? NSNumber)?.doubleValue ?? 0
        let b = (body["b"] as? NSNumber)?.doubleValue ?? 0
        if kind == "state" {
            switch Int(a) {
            case 0: controller.onYouTubeState(playing: false, ended: true)
            case 1: controller.onYouTubeState(playing: true, ended: false)
            case 2: controller.onYouTubeState(playing: false, ended: false)
            default: break
            }
        } else if kind == "progress" {
            controller.onYouTubeProgress(position: a / 1000, duration: b / 1000)
        }
    }

    func load(_ videoId: String) {
        guard loadedId != videoId else { return }
        loadedId = videoId
        webView.loadHTMLString(Policy.youTubePlayerHTML(videoId), baseURL: URL(string: Policy.embedOrigin))
    }

    func setPlaying(_ playing: Bool) {
        webView.evaluateJavaScript(playing ? "smPlay()" : "smPause()", completionHandler: nil)
    }

    func seek(_ seconds: TimeInterval) {
        webView.evaluateJavaScript("smSeek(\(Int(seconds * 1000)))", completionHandler: nil)
    }

    func pause() { setPlaying(false) }

    func clear() {
        loadedId = nil
        webView.loadHTMLString("<html><body style='background:#000'></body></html>", baseURL: nil)
    }
}

/// Places the shared WKWebView inside a container view.
struct YouTubeWebContainer: UIViewRepresentable {
    let host: YouTubeHost

    func makeUIView(context: Context) -> UIView {
        let container = UIView()
        container.backgroundColor = .black
        attach(to: container)
        return container
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        if host.webView.superview !== uiView { attach(to: uiView) }
    }

    private func attach(to container: UIView) {
        host.webView.removeFromSuperview()
        host.webView.frame = container.bounds
        host.webView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        container.addSubview(host.webView)
    }
}

/// The visible player frame. Never smaller than 200 x 200 pt.
struct YouTubeFrame: View {
    let host: YouTubeHost?
    let size: CGFloat

    var body: some View {
        let side = max(size, Policy.youtubeMinPlayerPt)
        ZStack {
            Color.black
            if let host {
                YouTubeWebContainer(host: host)
            } else {
                Text("YouTube IFrame Player").font(.caption).foregroundColor(.white)
            }
        }
        .frame(width: side, height: side)
        .clipShape(RoundedRectangle(cornerRadius: 20))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("YouTube player \(Int(side))pt")
        .accessibilityIdentifier("youtube_player")
    }
}
