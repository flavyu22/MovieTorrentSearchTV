package io.github.flavyu22.movietorrentsearchtv.data.library

import com.google.gson.JsonParseException
import io.github.flavyu22.movietorrentsearchtv.api.AppGson
import io.github.flavyu22.movietorrentsearchtv.model.BackupProgress
import io.github.flavyu22.movietorrentsearchtv.model.LibraryBackup
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.util.CatalogueSanitizer
import java.util.Locale

/** What a backup holds. Passwords, server addresses and API keys are never part of it. */
data class LibrarySnapshot(
    val myList: List<Movie>,
    val history: List<Movie>,
    val progress: List<PlaybackProgress>,
    val searches: List<String>,
)

/** Writes backups, and reads them as untrusted input. */
internal object LibraryBackupCodec {
    const val MAX_BACKUP_BYTES = 8 * 1024 * 1024
    private const val FORMAT = "movietorrentsearchtv-backup"
    private const val VERSION = 1
    private const val MAX_KEY_CHARS = 210
    private const val MAX_POSITION_MS = 48L * 60L * 60L * 1_000L
    private val INFO_HASH = Regex("[a-f0-9]{40}|[a-z2-7]{32}")

    fun encode(snapshot: LibrarySnapshot, nowMs: Long): String = AppGson.instance.toJson(
        LibraryBackup(
            format = FORMAT,
            version = VERSION,
            createdAt = nowMs,
            myList = snapshot.myList,
            history = snapshot.history,
            progress = snapshot.progress.map {
                BackupProgress(
                    contentId = it.contentId,
                    itemKey = it.itemKey,
                    infoHash = it.infoHash,
                    fileId = it.fileId,
                    fileName = it.fileName,
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    finished = it.finished,
                    updatedAt = it.updatedAt,
                )
            },
            searches = snapshot.searches,
        ),
    )

    /** Null when [json] is not a backup this version can read. */
    fun decode(json: String, nowMs: Long): LibrarySnapshot? {
        val backup = try {
            AppGson.instance.fromJson(json, LibraryBackup::class.java)
        } catch (_: JsonParseException) {
            null
        } ?: return null
        if (backup.format != FORMAT || backup.version !in 1..VERSION) return null
        return LibrarySnapshot(
            myList = movies(backup.myList, LibraryRepository.MAX_MY_LIST_ITEMS),
            history = movies(backup.history, LibraryRepository.MAX_HISTORY_ITEMS),
            progress = backup.progress.orEmpty()
                .asSequence()
                .filterNotNull()
                .mapNotNull { progress(it, nowMs) }
                .take(LibraryRepository.MAX_PROGRESS_ROWS)
                .toList(),
            searches = backup.searches.orEmpty().filterNotNull(),
        )
    }

    private fun movies(source: List<Movie?>?, maxItems: Int): List<Movie> = source.orEmpty()
        .asSequence()
        .mapNotNull { CatalogueSanitizer.movie(it)?.copy(torrents = null) }
        .distinctBy(Movie::id)
        .take(maxItems)
        .toList()

    private fun progress(row: BackupProgress, nowMs: Long): PlaybackProgress? {
        val contentId = row.contentId?.takeIf { it != 0L } ?: return null
        val itemKey = row.itemKey?.takeIf { it.length <= MAX_KEY_CHARS } ?: return null
        val infoHash = row.infoHash?.lowercase(Locale.ROOT)?.takeIf(INFO_HASH::matches) ?: return null
        val durationMs = (row.durationMs ?: 0L).coerceIn(0L, MAX_POSITION_MS)
        return PlaybackProgress(
            contentId = contentId,
            itemKey = itemKey,
            infoHash = infoHash,
            fileId = row.fileId?.coerceAtLeast(0) ?: 0,
            fileName = CatalogueSanitizer.text(row.fileName, CatalogueSanitizer.MAX_TITLE_CHARS).orEmpty(),
            positionMs = (row.positionMs ?: 0L)
                .coerceIn(0L, if (durationMs > 0L) durationMs else MAX_POSITION_MS),
            durationMs = durationMs,
            finished = row.finished == true,
            // A later time would win over everything watched from now on.
            updatedAt = (row.updatedAt ?: 0L).coerceIn(0L, nowMs),
        )
    }
}
