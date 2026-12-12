package com.sourcemusic.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import com.sourcemusic.app.compliance.Policy
import com.sourcemusic.app.player.MusicController

/**
 * One WebView hosting the official YouTube IFrame Player, kept alive across screens so playback continues while
 * it moves between the Now Playing card (240dp) and the pinned player (208dp). It is always shown on screen
 * while a YouTube track is current, and paused when the app goes to the background.
 */
class YouTubeHost(context: Context, private val controller: MusicController) {
    private val main = Handler(Looper.getMainLooper())
    private var loadedId: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    val webView: WebView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        webViewClient = WebViewClient()
        webChromeClient = WebChromeClient()
        setBackgroundColor(android.graphics.Color.BLACK)
        addJavascriptInterface(Bridge(), "SourceMusicBridge")
    }

    inner class Bridge {
        @JavascriptInterface
        fun onState(state: Int) {
            main.post {
                when (state) {
                    0 -> controller.onYouTubeState(playing = false, ended = true)
                    1 -> controller.onYouTubeState(playing = true, ended = false)
                    2 -> controller.onYouTubeState(playing = false, ended = false)
                }
            }
        }

        @JavascriptInterface
        fun onProgress(positionMs: Long, durationMs: Long) {
            main.post { controller.onYouTubeProgress(positionMs, durationMs) }
        }
    }

    fun load(videoId: String) {
        if (loadedId == videoId) return
        loadedId = videoId
        webView.loadDataWithBaseURL(Policy.EMBED_ORIGIN, Policy.youTubePlayerHtml(videoId), "text/html", "utf-8", null)
    }

    fun setPlaying(playing: Boolean) {
        webView.evaluateJavascript(if (playing) "smPlay()" else "smPause()", null)
    }

    fun seek(ms: Long) { webView.evaluateJavascript("smSeek($ms)", null) }

    fun detach(): WebView {
        (webView.parent as? ViewGroup)?.removeView(webView)
        return webView
    }

    fun onBackground() {
        webView.evaluateJavascript("smPause()", null)
        webView.onPause()
    }

    fun onForeground() { webView.onResume() }

    fun clear() {
        loadedId = null
        webView.loadUrl("about:blank")
    }

    fun destroy() {
        detach()
        webView.destroy()
    }
}
