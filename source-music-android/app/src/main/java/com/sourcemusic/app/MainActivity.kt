package com.sourcemusic.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.sourcemusic.app.ui.SourceMusicApp

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as SourceMusicApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SourceMusicApp(container) }
    }
}
