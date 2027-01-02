package com.sourcemusic.app.compliance

import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.model.Track

/** Source rules, enforced in code and shown in the UI. */
object Policy {
    const val YOUTUBE_NOTICE =
        "YouTube playback uses native audio when available and the official embedded YouTube player as fallback. Respect YouTube's Terms and creators' rights."
    const val YOUTUBE_EMPTY =
        "No saved songs yet. Save a song for offline listening."
    const val SAVED_IN_LIBRARY = "Saved for offline"
    const val SAVE_FOR_OFFLINE = "Save for offline"
    const val SAVE_OFFLINE_OFF = "Save for offline is off in Settings."
    const val LEGACY_OFFLINE_NOTE = "Legacy offline file stored in app-private storage."
    const val DOWNLOADED_NOTE = "Offline file stored in app-private storage. Plays without a network."
    const val CLOUD_NOTE = "Offline file on this device and included in your cloud backup."

    /** YouTube embedded player must never be smaller than 200 x 200 dp. */
    const val YOUTUBE_MIN_PLAYER_DP = 200
    /** Size used in the album-art card on Now Playing. */
    const val YOUTUBE_PLAYER_DP = 240
    /** Size used in the pinned player on every other screen. */
    const val YOUTUBE_PINNED_PLAYER_DP = 208
    /** Legacy flag retained for older callers; background behavior follows the Play in background setting. */
    const val YOUTUBE_PAUSE_IN_BACKGROUND = false
    const val YOUTUBE_OFFLINE_ALLOWED = true
    /** Origin passed to the embedded player (also the WebView base URL). */
    const val EMBED_ORIGIN = "https://com.sourcemusic.app"

    /** YouTube Music tracks may be downloaded for personal offline listening. */
    fun canSaveToLibrary(t: Track): Boolean = t.source == MusicSource.YOUTUBE

    fun offlineRefusal(@Suppress("UNUSED_PARAMETER") t: Track): String = YOUTUBE_NOTICE

    fun youTubeEmbedUrl(videoId: String): String =
        "https://www.youtube.com/embed/" + videoId + "?enablejsapi=1&playsinline=1"

    /**
     * Official IFrame Player page: the standard embed iframe driven by https://www.youtube.com/iframe_api.
     * It is used when native audio is unavailable or when the user chooses to watch the music video.
     */
    fun youTubePlayerHtml(videoId: String): String {
        val safeId = videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        val src = youTubeEmbedUrl(safeId) + "&autoplay=1&rel=0&origin=" + EMBED_ORIGIN
        return """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;padding:0;background:#000;height:100%;overflow:hidden}iframe{border:0;width:100%;height:100%}</style></head>
<body><iframe id="player" src="$src" allow="autoplay; encrypted-media; picture-in-picture" allowfullscreen></iframe>
<script src="https://www.youtube.com/iframe_api"></script>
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
</script></body></html>"""
    }

    fun note(t: Track, saved: Boolean): String = when {
        t.isLocalAudioFile && t.cloudBacked -> CLOUD_NOTE
        t.isLocalAudioFile -> DOWNLOADED_NOTE
        saved -> "Saved in library. Tap Save for offline to download the audio."
        else -> YOUTUBE_NOTICE
    }
}
