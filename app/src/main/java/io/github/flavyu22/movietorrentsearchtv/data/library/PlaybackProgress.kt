package io.github.flavyu22.movietorrentsearchtv.data.library

import androidx.room.Entity
import io.github.flavyu22.movietorrentsearchtv.playback.EpisodeFileMatcher
import io.github.flavyu22.movietorrentsearchtv.playback.TorrentVideoFile
import java.util.Locale

/**
 * How far a film or one episode was watched. Keyed by title and episode, not by torrent, so
 * another release of the same episode continues from the same place.
 */
@Entity(tableName = "playback_progress", primaryKeys = ["contentId", "itemKey"])
data class PlaybackProgress(
    val contentId: Long,
    /** See [itemKey]; blank for a film. */
    val itemKey: String,
    /** The torrent and file last played. */
    val infoHash: String,
    val fileId: Int,
    val fileName: String,
    /** Zero until a player reports a position; many never do. */
    val positionMs: Long,
    val durationMs: Long,
    val finished: Boolean,
    val updatedAt: Long,
) {
    /** Where to continue from; null when nothing worth continuing was reported. */
    val resumePositionMs: Long?
        get() = positionMs.takeIf { !finished && it >= MIN_RESUME_MS }

    val watchedFraction: Float
        get() = when {
            finished -> 1f
            durationMs <= 0L -> 0f
            else -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        }

    /** Season and episode, when [itemKey] names them. */
    val episode: Pair<Int, Int>?
        get() = EPISODE_KEY.matchEntire(itemKey)?.destructured
            ?.let { (season, number) -> season.toInt() to number.toInt() }

    companion object {
        private val EPISODE_KEY = Regex("s(\\d{1,4})e(\\d{1,4})")
        const val MIN_RESUME_MS = 60_000L
        private const val FINISHED_FRACTION = 0.95
        private const val MAX_NAME_CHARS = 200

        /** The last 5% is credits. */
        fun isFinished(positionMs: Long, durationMs: Long): Boolean =
            durationMs > 0L && positionMs >= durationMs * FINISHED_FRACTION

        fun itemKey(file: TorrentVideoFile, isSeries: Boolean): String {
            file.episode?.let { return episodeKey(it) }
            return if (isSeries) "file:" + file.name.lowercase(Locale.ROOT).take(MAX_NAME_CHARS) else ""
        }

        /** The key a torrent will play, when its title already tells; null otherwise. */
        fun itemKey(torrentTitle: String, isSeries: Boolean): String? =
            EpisodeFileMatcher.parseSingle(torrentTitle)?.let(::episodeKey) ?: "".takeUnless { isSeries }

        private fun episodeKey(episode: Pair<Int, Int>) = "s${episode.first}e${episode.second}"
    }
}
