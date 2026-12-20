package com.ytmrs.android.local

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

/** One song on the phone, from MediaStore or a SAF folder. */
@Entity(tableName = "local_tracks")
data class LocalTrack(
    @PrimaryKey val key: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long,
    val bitrate: Int,
    val codec: String,
    val artPath: String?,
    val folder: String,
    val addedAt: Long,
    val missing: Boolean = false
)

@Dao
interface LocalTrackDao {
    @Query("SELECT * FROM local_tracks WHERE missing = 0 ORDER BY title COLLATE NOCASE")
    suspend fun all(): List<LocalTrack>

    @Query("SELECT * FROM local_tracks")
    suspend fun allWithMissing(): List<LocalTrack>

    @Query("SELECT * FROM local_tracks WHERE key = :key LIMIT 1")
    suspend fun byKey(key: String): LocalTrack?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(track: LocalTrack)

    @Query("UPDATE local_tracks SET missing = 1")
    suspend fun markAllMissing()

    @Query("UPDATE local_tracks SET missing = 0 WHERE key IN (:keys)")
    suspend fun markPresent(keys: List<String>)

    @Query("DELETE FROM local_tracks WHERE missing = 1")
    suspend fun pruneMissing()

    @Query("DELETE FROM local_tracks WHERE key = :key")
    suspend fun delete(key: String)

    @Query("SELECT COUNT(*) FROM local_tracks WHERE missing = 0")
    suspend fun count(): Int
}

@Database(entities = [LocalTrack::class], version = 1, exportSchema = false)
abstract class LocalDb : RoomDatabase() {
    abstract fun tracks(): LocalTrackDao

    companion object {
        @Volatile
        private var instance: LocalDb? = null

        fun get(context: Context): LocalDb =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LocalDb::class.java,
                    "local_music.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
