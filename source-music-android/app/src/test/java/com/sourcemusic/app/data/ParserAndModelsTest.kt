package com.sourcemusic.app.data

import com.sourcemusic.app.data.model.Artwork
import com.sourcemusic.app.data.model.SearchItem
import com.sourcemusic.app.data.model.SubscriptionStatus
import com.sourcemusic.app.data.model.formatDuration
import com.sourcemusic.app.data.remote.SevenDigitalParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ParserAndModelsTest {
    @Test
    fun artworkSizesDerivedFrom200() {
        val a = Artwork.fromAnySize("https://img.example/sleeve/0012345_200.jpg")
        assertEquals("https://img.example/sleeve/0012345_200.jpg", a.small200)
        assertEquals("https://img.example/sleeve/0012345_600.jpg", a.large600)
        assertEquals("https://img.example/sleeve/0012345_1200.jpg", a.xl1200)
    }

    @Test
    fun durationFormatting() {
        assertEquals("3:05", formatDuration(185))
        assertEquals("1:02:03", formatDuration(3723))
    }

    @Test
    fun parsesSearchResults() {
        val json = JSONObject(
            """
            {"searchResults":{"page":1,"pageSize":50,"totalItems":120,"searchResult":[
              {"type":"track","track":{"id":"11","title":"Song","duration":185,"explicitContent":true,
                "artist":{"id":"a1","name":"Band"},"release":{"id":"r1","title":"LP","image":"https://img/x_50.jpg"},
                "price":{"priceTier":"Tier A"}}},
              {"type":"release","release":{"id":"r2","title":"EP","artist":{"name":"Band"},"image":"https://img/y_200.jpg"}},
              {"type":"artist","artist":{"id":"a2","name":"Other"}}
            ]}}
            """.trimIndent(),
        )
        val page = SevenDigitalParser.searchPage(json, 1, 50)
        assertEquals(3, page.items.size)
        assertTrue(page.hasMore)
        val t = (page.items[0] as SearchItem.TrackItem).track
        assertTrue(t.explicit)
        assertEquals("Tier A", t.priceTier)
        assertEquals("https://img/x_600.jpg", t.artwork.large600)
        assertTrue(page.items[1] is SearchItem.ReleaseItem)
        assertTrue(page.items[2] is SearchItem.ArtistItem)
    }

    @Test
    fun parsesSubscriptionStatus() {
        assertEquals(SubscriptionStatus.ACTIVE, SevenDigitalParser.subscription(JSONObject("""{"subscription":{"status":"active"}}""")).status)
        assertEquals(SubscriptionStatus.LAPSED, SevenDigitalParser.subscription(JSONObject("""{"subscription":{"status":"expired"}}""")).status)
        assertEquals(SubscriptionStatus.NONE, SevenDigitalParser.subscription(JSONObject("{}")).status)
    }
}
