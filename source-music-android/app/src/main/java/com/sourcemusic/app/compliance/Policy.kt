package com.sourcemusic.app.compliance

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track

/** Source rules, enforced in code and shown in the UI. */
object Policy {
    const val YOUTUBE_NOTICE =
        "YouTube policy: video must stay visible (min 200×200), no background audio, no offline downloads, ads untouched."
    const val SOUNDCLOUD_NOTICE = "SoundCloud policy: streaming only — offline downloads disabled."
    const val JAMENDO_BADGE = "Offline Ready • Indie / Creative Commons"
    const val JAMENDO_NOT_ALLOWED = "This Jamendo artist has not allowed downloads for this track (audiodownload_allowed = false)."

    /** YouTube embedded player must never be smaller than 200 x 200 dp. */
    const val YOUTUBE_MIN_PLAYER_DP = 200
    /** Size used in the album-art card on Now Playing. */
    const val YOUTUBE_PLAYER_DP = 240
    /** Size used in the pinned player on every other screen. */
    const val YOUTUBE_PINNED_PLAYER_DP = 208
    /** No audio-only background play: YouTube pauses when the app leaves the foreground or locks. */
    const val YOUTUBE_PAUSE_IN_BACKGROUND = true
    const val YOUTUBE_OFFLINE_ALLOWED = false
    const val SOUNDCLOUD_OFFLINE_ALLOWED = false
    /** Origin passed to the embedded player (also the WebView base URL). */
    const val EMBED_ORIGIN = "https://com.sourcemusic.app"

    fun canSaveOffline(t: Track): Boolean =
        t.source == MusicSource.JAMENDO && t.downloadAllowed && !t.downloadUrl.isNullOrBlank()

    /** Why a track cannot be saved, or null when it can. */
    fun offlineRefusal(t: Track): String? = when {
        t.source == MusicSource.YOUTUBE -> YOUTUBE_NOTICE
        t.source == MusicSource.SOUNDCLOUD -> SOUNDCLOUD_NOTICE
        !canSaveOffline(t) -> JAMENDO_NOT_ALLOWED
        else -> null
    }

    fun youTubeEmbedUrl(videoId: String): String =
        "https://www.youtube.com/embed/" + videoId + "?enablejsapi=1&playsinline=1"

    /**
     * Official IFrame Player page: the standard embed iframe driven by https://www.youtube.com/iframe_api.
     * No overlays, no ad scripts, no stream extraction; the player itself is what shows on screen.
     */
    fun youTubePlayerHtml(videoId: String): String {
        val safeId = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        val src = youTubeEmbedUrl(safeId) + "&autoplay=1&rel=0&origin=" + EMBED_ORIGIN
        return """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;padding:0;background:#000;height:100%;overflow:hidden}iframe{border:0;width:100%;height:100%}</style></head>
<body><iframe id="player" src="$src" allow="autoplay; encrypted-media; picture-in-picture" allowfullscreen></iframe>
<script src="https://www.youtube.com/iframe_api"><\/script>
<script>
var player;
function onYouTubeIframeAPIReady(){
  player=new YT.Player('player',{events:{
    onStateChange:function(e){ if(window.SourceMusicBridge){SourceMusicBridge.onState(e.data);} }
  }});
  setInterval(function(){
    if(player&&player.getCurrentTime&&window.SourceMusicBridge){
      SourceMusicBridge.onProgress(Math.floor(player.getCurrentTime()*1000), Math.floor((player.getDuration()||0)*1000));
    }
  },500);
}
function smPlay(){ if(player&&player.playVideo){player.playVideo();} }
function smPause(){ if(player&&player.pauseVideo){player.pauseVideo();} }
function smSeek(ms){ if(player&&player.seekTo){player.seekTo(ms/1000,true);} }
<\/script></body></html>"""
    }
}
