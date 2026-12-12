package com.sourcemusic.app.data.remote

import com.sourcemusic.app.auth.AuthManager
import com.sourcemusic.app.config.AppConfig
import com.sourcemusic.app.data.SevenDigitalRepository
import com.sourcemusic.app.data.model.Artist
import com.sourcemusic.app.data.model.ArtistBio
import com.sourcemusic.app.data.model.Artwork
import com.sourcemusic.app.data.model.DrmInfo
import com.sourcemusic.app.data.model.DrmScheme
import com.sourcemusic.app.data.model.LockerItem
import com.sourcemusic.app.data.model.OfflineManifest
import com.sourcemusic.app.data.model.PREVIEW_LIMIT_MS
import com.sourcemusic.app.data.model.RadioStation
import com.sourcemusic.app.data.model.Release
import com.sourcemusic.app.data.model.ReleaseReview
import com.sourcemusic.app.data.model.SearchItem
import com.sourcemusic.app.data.model.SearchPage
import com.sourcemusic.app.data.model.StreamGrant
import com.sourcemusic.app.data.model.Subscription
import com.sourcemusic.app.data.model.SubscriptionStatus
import com.sourcemusic.app.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class SevenDigitalApiException(val code: Int, message: String) : Exception(message)

/** Live 7digital client. Every request carries the consumer key + shop id; user endpoints add the OAuth bearer token. */
class RemoteSevenDigitalRepository(
    private val config: AppConfig,
    private val client: OkHttpClient,
    private val auth: AuthManager,
) : SevenDigitalRepository {

    override val isSandboxPreview: Boolean = false

    private suspend fun get(path: String, params: Map<String, String> = emptyMap(), user: Boolean = false): JSONObject =
        withContext(Dispatchers.IO) {
            val url = (config.apiBaseUrl.trimEnd('/') + path).toHttpUrl().newBuilder().apply {
                addQueryParameter("oauth_consumer_key", config.consumerKey)
                addQueryParameter("shopId", config.shopId)
                params.forEach { (k, v) -> addQueryParameter(k, v) }
            }.build()
            val builder = Request.Builder().url(url).header("Accept", "application/json")
            if (user) {
                val token = auth.validAccessToken() ?: throw SevenDigitalApiException(401, "Not signed in")
                builder.header("Authorization", "Bearer $token")
            }
            client.newCall(builder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw SevenDigitalApiException(response.code, "7digital $path HTTP ${response.code}")
                JSONObject(body.ifBlank { "{}" })
            }
        }

    override suspend fun search(query: String, page: Int, pageSize: Int): SearchPage {
        val json = get("/search", mapOf("q" to query, "type" to "track,release,artist", "page" to "$page", "pageSize" to "$pageSize"))
        return SevenDigitalParser.searchPage(json, page, pageSize)
    }

    override suspend fun subscription(): Subscription {
        if (auth.validAccessToken() == null) return Subscription(SubscriptionStatus.NONE)
        return SevenDigitalParser.subscription(get("/user/subscription", user = true))
    }

    override suspend fun previewStream(trackId: String): StreamGrant {
        val json = get("/track/preview", mapOf("trackId" to trackId, "format" to "hls-aac-320"))
        val url = json.optJSONObject("preview")?.optString("url").orEmpty().ifBlank { json.optString("url") }
        return StreamGrant(trackId, url, isPreview = true, maxDurationMs = PREVIEW_LIMIT_MS)
    }

    override suspend fun fullStream(trackId: String): StreamGrant {
        val json = get("/track/stream", mapOf("trackId" to trackId, "format" to "hls"), user = true)
        val stream = json.optJSONObject("stream") ?: json
        return StreamGrant(trackId, stream.optString("url"), isPreview = false, drm = SevenDigitalParser.drm(stream))
    }

    override suspend fun offlineManifest(trackId: String): OfflineManifest {
        val json = get("/track/manifest", mapOf("trackId" to trackId, "drm" to "widevine,playready"), user = true)
        val manifest = json.optJSONObject("manifest") ?: json
        return OfflineManifest(
            trackId = trackId,
            manifestUrl = manifest.optString("url"),
            drm = SevenDigitalParser.drm(manifest) ?: DrmInfo(DrmScheme.WIDEVINE, manifest.optString("licenseUrl")),
            licenseDurationDays = manifest.optInt("licenseDurationDays", 30),
        )
    }

    override suspend fun purchases() = SevenDigitalParser.lockerItems(get("/user/purchases", user = true), "purchases")
    override suspend fun locker() = SevenDigitalParser.lockerItems(get("/user/locker", user = true), "locker")

    override suspend fun artistBio(artistId: String): ArtistBio? {
        val json = get("/artist/details", mapOf("artistId" to artistId, "imageSize" to "600"))
        val text = json.optJSONObject("artist")?.optString("bio").orEmpty()
        return text.takeIf { it.isNotBlank() }?.let { ArtistBio(artistId, it) }
    }

    override suspend fun releaseReview(releaseId: String): ReleaseReview? {
        val json = get("/release/details", mapOf("releaseId" to releaseId, "imageSize" to "600"))
        val text = json.optJSONObject("release")?.optString("review").orEmpty()
        return text.takeIf { it.isNotBlank() }?.let { ReleaseReview(releaseId, it) }
    }

    override suspend fun radioStations(): List<RadioStation> = listOf(
        RadioStation("chart", "Chart Radio", "Built from /track/chart"),
        RadioStation("new", "New Releases Radio", "Built from /release/bydate"),
    )

    override suspend fun radioTracks(stationId: String): List<Track> {
        val json = get(if (stationId == "new") "/release/bydate" else "/track/chart", mapOf("pageSize" to "50"))
        return SevenDigitalParser.searchPage(json, 1, 50).items.filterIsInstance<SearchItem.TrackItem>().map { it.track }
    }
}

/** Defensive JSON mapping for 7digital responses (Accept: application/json). */
object SevenDigitalParser {
    fun track(o: JSONObject): Track {
        val release = o.optJSONObject("release") ?: JSONObject()
        val artist = o.optJSONObject("artist") ?: release.optJSONObject("artist") ?: JSONObject()
        return Track(
            id = o.optString("id"),
            title = o.optString("title"),
            artistId = artist.optString("id"),
            artistName = artist.optString("name"),
            releaseId = release.optString("id"),
            releaseTitle = release.optString("title"),
            durationSec = o.optInt("duration"),
            explicit = o.optBoolean("explicitContent", false),
            priceTier = price(o),
            artwork = Artwork.fromAnySize(release.optString("image").ifBlank { o.optString("image") }),
        )
    }

    private fun price(o: JSONObject): String {
        val p = o.optJSONObject("price") ?: o.optJSONObject("download")?.optJSONObject("price") ?: return ""
        return p.optString("priceTier").ifBlank { p.optString("formattedPrice") }
    }

    fun searchPage(json: JSONObject, page: Int, pageSize: Int): SearchPage {
        val root = json.optJSONObject("searchResults") ?: json.optJSONObject("chart") ?: json.optJSONObject("releases") ?: json
        val arr: JSONArray = root.optJSONArray("searchResult") ?: root.optJSONArray("chartItem") ?: root.optJSONArray("release") ?: JSONArray()
        val items = (0 until arr.length()).mapNotNull { i ->
            val entry = arr.optJSONObject(i) ?: return@mapNotNull null
            when {
                entry.has("track") -> SearchItem.TrackItem(track(entry.getJSONObject("track")))
                entry.has("release") -> entry.getJSONObject("release").let { r ->
                    SearchItem.ReleaseItem(
                        Release(
                            id = r.optString("id"),
                            title = r.optString("title"),
                            artistName = r.optJSONObject("artist")?.optString("name").orEmpty(),
                            year = r.optString("year"),
                            explicit = r.optBoolean("explicitContent", false),
                            priceTier = price(r),
                            artwork = Artwork.fromAnySize(r.optString("image")),
                        ),
                    )
                }
                entry.has("artist") -> entry.getJSONObject("artist").let { a ->
                    SearchItem.ArtistItem(Artist(a.optString("id"), a.optString("name"), Artwork.fromAnySize(a.optString("image"))))
                }
                else -> null
            }
        }
        return SearchPage(
            items = items,
            page = root.optInt("page", page),
            pageSize = root.optInt("pageSize", pageSize),
            totalItems = root.optInt("totalItems", items.size),
        )
    }

    fun subscription(json: JSONObject): Subscription {
        val s = json.optJSONObject("subscription") ?: json
        val status = when (s.optString("status").lowercase()) {
            "active", "trial" -> SubscriptionStatus.ACTIVE
            "lapsed", "expired", "cancelled", "suspended" -> SubscriptionStatus.LAPSED
            else -> SubscriptionStatus.NONE
        }
        return Subscription(status, s.optString("planName"), s.optLong("expiresAt").takeIf { it > 0 })
    }

    fun drm(o: JSONObject): DrmInfo? {
        val d = o.optJSONObject("drm") ?: return null
        val scheme = when (d.optString("scheme").lowercase()) {
            "widevine" -> DrmScheme.WIDEVINE
            "playready" -> DrmScheme.PLAYREADY
            else -> DrmScheme.NONE
        }
        return DrmInfo(scheme, d.optString("licenseUrl"))
    }

    fun lockerItems(json: JSONObject, rootKey: String): List<LockerItem> {
        val root = json.optJSONObject(rootKey) ?: json
        val arr = root.optJSONArray("lockerRelease") ?: root.optJSONArray("purchase") ?: root.optJSONArray("items") ?: JSONArray()
        val out = mutableListOf<LockerItem>()
        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            val tracks = entry.optJSONArray("lockerTracks") ?: JSONArray().put(entry)
            for (j in 0 until tracks.length()) {
                val t = tracks.optJSONObject(j) ?: continue
                val trackJson = t.optJSONObject("track") ?: t
                val formats = mutableListOf<String>()
                var drmFree: String? = null
                val fileList = t.optJSONArray("downloadUrls") ?: JSONArray()
                for (k in 0 until fileList.length()) {
                    val file = fileList.optJSONObject(k) ?: continue
                    val fmt = file.optJSONObject("format")?.optString("fileFormat").orEmpty()
                    formats += fmt
                    if (drmFree == null && (fmt.equals("MP3", true) || fmt.equals("FLAC", true))) drmFree = file.optString("url")
                }
                out += LockerItem(track(trackJson), formats, drmFree)
            }
        }
        return out
    }
}
