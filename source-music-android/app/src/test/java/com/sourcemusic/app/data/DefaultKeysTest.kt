package com.sourcemusic.app.data

import com.sourcemusic.app.AppContainer
import com.sourcemusic.app.model.MusicSource
import com.sourcemusic.app.settings.InMemoryApiKeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultKeysTest {
    @Test fun onlyYouTubeCatalogExistsAndDefaultKeyIsUsedOnlyWhenUserKeyIsBlank() {
        val urls = mutableListOf<String>()
        val http = HttpGetter { url, _ -> urls += url; """{"items":[]}""" }
        val keys = InMemoryApiKeyStore()
        val catalogs = AppContainer.catalogs(http, keys, AppContainer.DefaultKeys("DEF_YT"))
        assertEquals(setOf(MusicSource.YOUTUBE), catalogs.keys)
        catalogs.getValue(MusicSource.YOUTUBE).search("a")
        assertTrue(urls[0].contains("key=DEF_YT"))
        keys.youTubeApiKey = "MINE"
        catalogs.getValue(MusicSource.YOUTUBE).search("a")
        assertTrue(urls[1].contains("key=MINE"))
    }
}
