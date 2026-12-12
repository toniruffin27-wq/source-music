package com.sourcemusic.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "artist_bios")
data class ArtistBioEntity(@PrimaryKey val artistId: String, val text: String, val cachedAtEpochMs: Long)

@Entity(tableName = "release_reviews")
data class ReleaseReviewEntity(@PrimaryKey val releaseId: String, val text: String, val cachedAtEpochMs: Long)

/** 600x600 and 1200x1200 artwork URLs; Coil caches the bitmaps themselves. */
@Entity(tableName = "artwork")
data class ArtworkEntity(@PrimaryKey val ownerId: String, val url600: String, val url1200: String, val cachedAtEpochMs: Long)

/** Offline catalog state for Save for Offline. Files live in app-private filesDir/offline_drm only. */
@Entity(tableName = "offline_tracks")
data class OfflineTrackEntity(
    @PrimaryKey val trackId: String,
    val title: String,
    val artistName: String,
    val artworkUrl600: String,
    val manifestUrl: String,
    val drmScheme: String,
    val licenseUrl: String,
    val keySetIdBase64: String?,
    val licenseExpiresAtEpochMs: Long,
    val localPath: String,
    val drmFreeOwned: Boolean,
    val savedAtEpochMs: Long,
)

@Dao
interface MetadataDao {
    @Query("SELECT * FROM artist_bios WHERE artistId = :id") suspend fun artistBio(id: String): ArtistBioEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertArtistBio(e: ArtistBioEntity)
    @Query("SELECT * FROM release_reviews WHERE releaseId = :id") suspend fun releaseReview(id: String): ReleaseReviewEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReleaseReview(e: ReleaseReviewEntity)
    @Query("SELECT * FROM artwork WHERE ownerId = :id") suspend fun artwork(id: String): ArtworkEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertArtwork(e: ArtworkEntity)
}

@Dao
interface OfflineDao {
    @Query("SELECT * FROM offline_tracks ORDER BY savedAtEpochMs DESC") fun observeAll(): Flow<List<OfflineTrackEntity>>
    @Query("SELECT * FROM offline_tracks") suspend fun all(): List<OfflineTrackEntity>
    @Query("SELECT * FROM offline_tracks WHERE trackId = :id") suspend fun byId(id: String): OfflineTrackEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(e: OfflineTrackEntity)
    @Query("DELETE FROM offline_tracks WHERE trackId = :id") suspend fun delete(id: String)
}

@Database(
    entities = [ArtistBioEntity::class, ReleaseReviewEntity::class, ArtworkEntity::class, OfflineTrackEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun metadataDao(): MetadataDao
    abstract fun offlineDao(): OfflineDao

    companion object {
        fun create(context: Context, inMemory: Boolean = false): AppDatabase =
            if (inMemory) {
                Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            } else {
                Room.databaseBuilder(context, AppDatabase::class.java, "source_music.db").build()
            }
    }
}
