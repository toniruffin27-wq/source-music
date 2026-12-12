package com.sourcemusic.app.data

import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.settings.InMemoryApiKeyStore
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultKeysTest {
    @Test fun defaultKeysAreUsedOnlyWhenUserKeyIsBlank() {
        val urls = mutableListOf<String>()
        val http = HttpGetter { url, _ -> urls += url; """{"items":[],"results":[]}""" }
        val keys = InMemoryApiKeyStore()
        val catalogs = AppContainer.catalogs(http, keys, AppContainer.DefaultKeys("DEF_YT", "DEF_JM"))
        catalogs.getValue(MusicSource.YOUTUBE).search("a")
        catalogs.getValue(MusicSource.JAMENDO).search("a")
        assertTrue(urls[0].contains("key=DEF_YT"))
        assertTrue(urls[1].contains("client_id=DEF_JM"))
        keys.youTubeApiKey = "MINE"
        catalogs.getValue(MusicSource.YOUTUBE).search("a")
        assertTrue(urls[2].contains("key=MINE"))
    }
}
