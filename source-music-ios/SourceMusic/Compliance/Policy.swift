import CoreGraphics
import Foundation

/// Source rules, enforced in code and shown in the UI.
enum Policy {
    static let youtubeNotice = "YouTube policy: video must stay visible (min 200×200), no background audio, no offline downloads, ads untouched."
    static let soundcloudNotice = "SoundCloud policy: streaming only — offline downloads disabled."
    static let jamendoBadge = "Offline Ready • Indie / Creative Commons"
    static let jamendoNotAllowed = "This Jamendo artist has not allowed downloads for this track (audiodownload_allowed = false)."

    /// YouTube embedded player must never be smaller than 200 x 200 pt.
    static let youtubeMinPlayerPt: CGFloat = 200
    /// Size used in the album-art card on Now Playing.
    static let youtubePlayerPt: CGFloat = 240
    /// Size used in the pinned player on every other screen.
    static let youtubePinnedPlayerPt: CGFloat = 208
    /// No audio-only background play: YouTube pauses when the scene is not active or the app locks.
    static let youtubePauseInBackground = true
    static let youtubeOfflineAllowed = false
    static let soundcloudOfflineAllowed = false
    static let embedOrigin = "https://com.sourcemusic.app"

    static func canSaveOffline(_ t: Track) -> Bool {
        t.source == .jamendo && t.downloadAllowed && !(t.downloadURL ?? "").isEmpty
    }

    /// Why a track cannot be saved, or nil when it can.
    static func offlineRefusal(_ t: Track) -> String? {
        switch t.source {
        case .youtube: return youtubeNotice
        case .soundcloud: return soundcloudNotice
        case .jamendo: return canSaveOffline(t) ? nil : jamendoNotAllowed
        }
    }

    static func youTubeEmbedURL(_ videoId: String) -> String {
        "https://www.youtube.com/embed/" + videoId + "?enablejsapi=1&playsinline=1"
    }

    static func safeVideoId(_ id: String) -> String {
        String(id.filter { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") })
    }

    /// Official IFrame Player page: the standard embed iframe driven by https://www.youtube.com/iframe_api.
    /// No overlays, no ad scripts, no stream extraction.
    static func youTubePlayerHTML(_ videoId: String) -> String {
        let src = youTubeEmbedURL(safeVideoId(videoId)) + "&autoplay=1&rel=0&origin=" + embedOrigin
        return """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <style>html,body{margin:0;padding:0;background:#000;height:100%;overflow:hidden}iframe{border:0;width:100%;height:100%}</style></head>
        <body><iframe id="player" src="\(src)" allow="autoplay; encrypted-media; picture-in-picture" allowfullscreen></iframe>
        <script src="https://www.youtube.com/iframe_api"><\/script>
        <script>
        var player;
        function smSend(kind,a,b){
          if(window.SourceMusicBridge){ if(kind==='state'){SourceMusicBridge.onState(a);} else {SourceMusicBridge.onProgress(a,b);} }
          else if(window.webkit&&window.webkit.messageHandlers&&window.webkit.messageHandlers.sourceMusic){ window.webkit.messageHandlers.sourceMusic.postMessage({kind:kind,a:a,b:b}); }
        }
        function onYouTubeIframeAPIReady(){
          player=new YT.Player('player',{events:{ onStateChange:function(e){ smSend('state',e.data,0); } }});
          setInterval(function(){
            if(player&&player.getCurrentTime){ smSend('progress',Math.floor(player.getCurrentTime()*1000),Math.floor((player.getDuration()||0)*1000)); }
          },500);
        }
        function smPlay(){ if(player&&player.playVideo){player.playVideo();} }
        function smPause(){ if(player&&player.pauseVideo){player.pauseVideo();} }
        function smSeek(ms){ if(player&&player.seekTo){player.seekTo(ms/1000,true);} }
        <\/script></body></html>
        """
    }

    static func note(for t: Track, saved: Bool) -> String {
        switch t.source {
        case .youtube: return youtubeNotice
        case .soundcloud: return soundcloudNotice
        case .jamendo: return (t.canSaveOffline || saved) ? jamendoBadge : jamendoNotAllowed
        }
    }
}
