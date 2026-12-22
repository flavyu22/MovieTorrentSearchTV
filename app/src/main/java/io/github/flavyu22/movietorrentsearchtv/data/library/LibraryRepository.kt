package io.github.flavyu22.movietorrentsearchtv.data.library

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import androidx.room.Room
import androidx.room.withTransaction
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import io.github.flavyu22.movietorrentsearchtv.api.AppGson
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** My List, the viewing history and the watching progress. */
class LibraryRepository @VisibleForTesting internal constructor(
    context: Context,
    private val database: LibraryDatabase,
) {
    private val dao = database.dao()
    private val gson = AppGson.instance
    private val legacyHistory = context.getSharedPreferences("history_prefs", Context.MODE_PRIVATE)
    private val legacyMyList = context.getSharedPreferences("favorites_prefs", Context.MODE_PRIVATE)

    // Writes outlive the screen that asked for them: a title is added to the history right
    // before the external player covers the app.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writes = Mutex()
    private val prepareLock = Mutex()
    private var prepared = false

    val history: Flow<List<Movie>> = observe(HISTORY)
    val myList: Flow<List<Movie>> = observe(MY_LIST)
    val allProgress: Flow<List<PlaybackProgress>> = prepared { dao.observeAllProgress() }

    fun progress(contentId: Long): Flow<List<PlaybackProgress>> =
        prepared { dao.observeProgress(contentId) }

    fun addToHistory(movie: Movie) = write { update(HISTORY) { LibraryRules.add(it, movie, MAX_HISTORY_ITEMS) } }

    fun toggleMyList(movie: Movie) = write { update(MY_LIST) { LibraryRules.toggle(it, movie, MAX_MY_LIST_ITEMS) } }

    fun clearMyList() = write {
        dao.clear(MY_LIST)
        legacyMyList.edit { remove(LEGACY_MY_LIST) }
    }

    /** What was watched is history too, so the progress goes with it. */
    fun clearHistory() = write {
        dao.clear(HISTORY)
        dao.clearProgress()
        legacyHistory.edit { remove(LEGACY_HISTORY) }
    }

    /** Remembers which file was opened. [startMs] is where the player was told to begin. */
    fun recordStart(started: PlaybackProgress, startMs: Long) = write {
        val previous = dao.progress(started.contentId, started.itemKey)
        saveProgress(
            started.copy(
                positionMs = startMs,
                durationMs = previous?.durationMs ?: 0L,
                // Reopening a finished episode does not make it unwatched.
                finished = previous?.finished == true,
            ),
        )
    }

    /** Stores what the player reported when it closed; [positionMs] is null at the very end. */
    suspend fun recordStop(contentId: Long, itemKey: String, positionMs: Long?, durationMs: Long) = writeNow {
        val started = dao.progress(contentId, itemKey) ?: return@writeNow
        val finished = positionMs == null || PlaybackProgress.isFinished(positionMs, durationMs)
        saveProgress(
            started.copy(
                positionMs = if (finished) 0L else positionMs,
                durationMs = if (durationMs > 0L) durationMs else started.durationMs,
                finished = finished,
            ),
        )
    }

    private suspend fun saveProgress(row: PlaybackProgress) {
        // Strictly increasing even when the TV clock was reset, so "last watched" stays true.
        val time = maxOf(System.currentTimeMillis(), (dao.latestProgressTime() ?: 0L) + 1L)
        dao.upsertProgress(listOf(row.copy(updatedAt = time)))
        dao.trimProgress(MAX_PROGRESS_ROWS)
    }

    suspend fun snapshot(searches: List<String>): LibrarySnapshot {
        prepare()
        return database.withTransaction {
            LibrarySnapshot(movies(MY_LIST), movies(HISTORY), dao.allProgress(), searches)
        }
    }

    /** Adds the content of a backup to what is already here. */
    suspend fun restore(snapshot: LibrarySnapshot) = writeNow {
        update(MY_LIST) { LibraryRules.merge(it, snapshot.myList, MAX_MY_LIST_ITEMS) }
        update(HISTORY) { LibraryRules.merge(it, snapshot.history, MAX_HISTORY_ITEMS) }
        dao.upsertProgress(LibraryRules.newerProgress(dao.allProgress(), snapshot.progress))
        dao.trimProgress(MAX_PROGRESS_ROWS)
    }

    private fun observe(collection: String): Flow<List<Movie>> =
        prepared { dao.observe(collection).map(::decode) }

    /** A database that cannot be read shows an empty list instead of closing the app. */
    private fun <T> prepared(source: () -> Flow<List<T>>): Flow<List<T>> = flow {
        prepare()
        emitAll(source())
    }.catch { failure ->
        Log.e(TAG, "The library cannot be read", failure)
        emit(emptyList())
    }.flowOn(Dispatchers.IO)

    private fun write(block: suspend () -> Unit) {
        scope.launch {
            try {
                transaction(block)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e(TAG, "The library cannot be written", failure)
            }
        }
    }

    private suspend fun writeNow(block: suspend () -> Unit) = scope.async { transaction(block) }.await()

    // The mutex is fair, so writes land in the order they were asked for.
    private suspend fun transaction(block: suspend () -> Unit) = writes.withLock {
        prepare()
        database.withTransaction { block() }
    }

    private suspend fun update(collection: String, change: (List<Movie>) -> List<Movie>) =
        store(collection, change(movies(collection)))

    private suspend fun store(collection: String, movies: List<Movie>) = dao.replace(
        collection,
        movies.mapIndexed { index, movie -> LibraryEntry(collection, movie.id, index, gson.toJson(movie)) },
    )

    private suspend fun movies(collection: String) = decode(dao.entries(collection))

    private fun decode(entries: List<LibraryEntry>): List<Movie> = entries.mapNotNull { entry ->
        runCatching { gson.fromJson(entry.movieJson, Movie::class.java) }.getOrNull()
            ?.let(CatalogueSanitizer::movie)
    }

    /**
     * Moves the lists of versions up to 2.1.1 out of the preferences. The old copy is removed
     * only on a later start, once the database is known to have kept them, and stays for good
     * if it could not be read.
     */
    private suspend fun prepare() = prepareLock.withLock {
        if (prepared) return@withLock
        val migrated = dao.meta(MIGRATED)
        if (migrated == null) {
            val history = legacyMovies(legacyHistory.getString(LEGACY_HISTORY, null), MAX_HISTORY_ITEMS)
            val myList = legacyMovies(legacyMyList.getString(LEGACY_MY_LIST, null), MAX_MY_LIST_ITEMS)
            database.withTransaction {
                store(HISTORY, history.orEmpty())
                store(MY_LIST, myList.orEmpty())
                val complete = history != null && myList != null
                dao.setMeta(LibraryMeta(MIGRATED, if (complete) COMPLETE else "partial"))
            }
        } else if (migrated == COMPLETE) {
            if (legacyHistory.contains(LEGACY_HISTORY)) legacyHistory.edit { remove(LEGACY_HISTORY) }
            if (legacyMyList.contains(LEGACY_MY_LIST)) legacyMyList.edit { remove(LEGACY_MY_LIST) }
        }
        prepared = true
    }

    /** Null when there is a list but it cannot be read. */
    private fun legacyMovies(json: String?, maxItems: Int): List<Movie>? {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            requireNotNull(gson.fromJson(json, LegacyEnvelope::class.java).movies)
        }.recoverCatching {
            gson.fromJson<List<Movie?>>(json, object : TypeToken<List<Movie?>>() {}.type).orEmpty()
        }.getOrNull()
            ?.mapNotNull { CatalogueSanitizer.movie(it)?.copy(torrents = null) }
            ?.distinctBy(Movie::id)
            ?.take(maxItems)
    }

    private class LegacyEnvelope(@SerializedName("movies") val movies: List<Movie?>?)

    companion object {
        const val MAX_HISTORY_ITEMS = 100
        const val MAX_MY_LIST_ITEMS = 200
        const val MAX_PROGRESS_ROWS = 2_000
        private const val TAG = "LibraryRepository"
        private const val HISTORY = "history"
        private const val MY_LIST = "my_list"
        private const val MIGRATED = "preferences_migrated"
        private const val COMPLETE = "1"
        private const val LEGACY_HISTORY = "history_movies_json"
        private const val LEGACY_MY_LIST = "favorite_movies_json"

        @Volatile
        private var instance: LibraryRepository? = null

        fun get(context: Context): LibraryRepository = instance ?: synchronized(this) {
            instance ?: LibraryRepository(
                context.applicationContext,
                Room.databaseBuilder(
                    context.applicationContext,
                    LibraryDatabase::class.java,
                    "library.db",
                ).build(),
            ).also { instance = it }
        }
    }
}
