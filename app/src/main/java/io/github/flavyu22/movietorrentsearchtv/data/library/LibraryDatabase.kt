package io.github.flavyu22.movietorrentsearchtv.data.library

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One title of a list. The title itself is JSON: it is only ever read back whole. */
@Entity(tableName = "library_entry", primaryKeys = ["collection", "contentId"])
data class LibraryEntry(
    val collection: String,
    val contentId: Long,
    /** Order in the list, newest first. Not a timestamp: a TV clock can jump back. */
    val position: Int,
    val movieJson: String,
)

@Entity(tableName = "library_meta")
data class LibraryMeta(@PrimaryKey val name: String, val value: String)

@Dao
abstract class LibraryDao {
    @Query("SELECT * FROM library_entry WHERE collection = :collection ORDER BY position")
    abstract fun observe(collection: String): Flow<List<LibraryEntry>>

    @Query("SELECT * FROM library_entry WHERE collection = :collection ORDER BY position")
    abstract suspend fun entries(collection: String): List<LibraryEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insert(entries: List<LibraryEntry>)

    @Query("DELETE FROM library_entry WHERE collection = :collection")
    abstract suspend fun clear(collection: String)

    @Transaction
    open suspend fun replace(collection: String, entries: List<LibraryEntry>) {
        clear(collection)
        insert(entries)
    }

    @Query("SELECT * FROM playback_progress WHERE contentId = :contentId")
    abstract fun observeProgress(contentId: Long): Flow<List<PlaybackProgress>>

    @Query("SELECT * FROM playback_progress WHERE contentId = :contentId AND itemKey = :itemKey")
    abstract suspend fun progress(contentId: Long, itemKey: String): PlaybackProgress?

    @Query("SELECT * FROM playback_progress ORDER BY updatedAt DESC")
    abstract suspend fun allProgress(): List<PlaybackProgress>

    @Query("SELECT * FROM playback_progress")
    abstract fun observeAllProgress(): Flow<List<PlaybackProgress>>

    @Upsert
    abstract suspend fun upsertProgress(rows: List<PlaybackProgress>)

    @Query("SELECT MAX(updatedAt) FROM playback_progress")
    abstract suspend fun latestProgressTime(): Long?

    @Query("DELETE FROM playback_progress")
    abstract suspend fun clearProgress()

    @Query(
        "DELETE FROM playback_progress WHERE updatedAt <= " +
            "(SELECT updatedAt FROM playback_progress ORDER BY updatedAt DESC LIMIT 1 OFFSET :keep)",
    )
    abstract suspend fun trimProgress(keep: Int)

    @Query("SELECT value FROM library_meta WHERE name = :name")
    abstract suspend fun meta(name: String): String?

    @Upsert
    abstract suspend fun setMeta(meta: LibraryMeta)
}

@Database(
    entities = [LibraryEntry::class, PlaybackProgress::class, LibraryMeta::class],
    version = 1,
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}
