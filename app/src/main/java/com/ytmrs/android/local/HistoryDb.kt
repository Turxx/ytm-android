package com.ytmrs.android.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.ytmrs.android.TrackJson
import com.ytmrs.core.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One play or skip event, used for autoplay and smart recommendations. */
@Entity(tableName = "play_history")
data class PlayRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: String,
    val trackJson: String,
    val playedAt: Long,
    val skipped: Boolean = false
)

data class PlayRow(
    val trackJson: String,
    val skipped: Boolean
)

@Dao
interface HistoryDao {
    @Insert
    suspend fun insert(record: PlayRecord): Long

    @Query("UPDATE play_history SET skipped = 1 WHERE id = :id")
    suspend fun markSkipped(id: Long)

    @Query("SELECT trackId FROM play_history ORDER BY playedAt DESC LIMIT :limit")
    suspend fun recentIds(limit: Int): List<String>

    @Query("SELECT trackJson, skipped FROM play_history ORDER BY playedAt DESC LIMIT :limit")
    suspend fun recentRows(limit: Int): List<PlayRow>

    @Query("DELETE FROM play_history WHERE id NOT IN (SELECT id FROM play_history ORDER BY playedAt DESC LIMIT 500)")
    suspend fun prune()
}

@Database(entities = [PlayRecord::class], version = 1, exportSchema = false)
abstract class HistoryDb : RoomDatabase() {
    abstract fun dao(): HistoryDao

    companion object {
        @Volatile
        private var instance: HistoryDb? = null

        fun get(context: Context): HistoryDb =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HistoryDb::class.java,
                    "play_history.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}

object HistoryStore {
    suspend fun recordPlay(context: Context, track: Track): Long = withContext(Dispatchers.IO) {
        val dao = HistoryDb.get(context).dao()
        val id = dao.insert(
            PlayRecord(
                trackId = track.id,
                trackJson = TrackJson.toJson(track).toString(),
                playedAt = System.currentTimeMillis(),
                skipped = false
            )
        )
        runCatching { dao.prune() }
        id
    }

    suspend fun markSkipped(context: Context, id: Long) {
        withContext(Dispatchers.IO) {
            runCatching { HistoryDb.get(context).dao().markSkipped(id) }
        }
    }
}
