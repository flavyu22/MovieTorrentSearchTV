package io.github.flavyu22.movietorrentsearchtv.data.library

import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TitleInfo

/** One title worth continuing, with the film or episode last played. */
data class ContinueItem(val movie: Movie, val last: PlaybackProgress) {
    /** The episode was finished, so the one after it is what to offer. */
    val needsNextEpisode: Boolean get() = last.finished
}

/** Which titles to offer again, and from where. */
internal object ContinueWatching {
    /**
     * Newest first. Titles whose player never reported a position are left out: whether they were
     * watched to the end is not known.
     */
    fun items(history: List<Movie>, progress: List<PlaybackProgress>): List<ContinueItem> {
        val lastPlayed = progress.groupBy { it.contentId }
            .mapValues { (_, rows) -> rows.maxBy { it.updatedAt } }
        return history.mapNotNull { movie ->
            val last = lastPlayed[movie.id] ?: return@mapNotNull null
            val nextMayExist = last.finished && movie.isSeries && last.episode != null
            if (last.resumePositionMs != null || nextMayExist) ContinueItem(movie, last) else null
        }.sortedByDescending { it.last.updatedAt }
    }

    /** The film or episode to continue from its saved position, when it was the last one played. */
    fun resumable(progress: List<PlaybackProgress>): PlaybackProgress? =
        progress.maxByOrNull { it.updatedAt }?.takeIf { it.resumePositionMs != null }

    /** The season a series page opens on; null when nothing was watched. */
    fun currentSeason(progress: List<PlaybackProgress>, info: TitleInfo?): Int? {
        val last = progress.filter { it.episode != null }.maxByOrNull { it.updatedAt } ?: return null
        val episode = last.episode ?: return null
        val next = if (last.finished) info?.episodeAfter(episode) else null
        return (next ?: episode).first
    }
}
