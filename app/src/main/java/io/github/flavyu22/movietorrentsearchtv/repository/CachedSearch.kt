package io.github.flavyu22.movietorrentsearchtv.repository

import io.github.flavyu22.movietorrentsearchtv.data.scraper.SourceSearchResult

/**
 * What is known about one torrent search. [pending] names the sources that still have to be
 * asked: they failed, or the user left before they answered.
 */
internal data class CachedSearch(
    val outcomes: List<SourceSearchResult>,
    val pending: Set<String>,
    val timestamp: Long,
) {
    companion object {
        /**
         * Adds the [fresh] answers to [previous]. [expected] holds how many answers each source
         * asked this time owed (an IMDb and a title lookup make two). Returns null when there
         * is nothing worth keeping.
         */
        fun combine(
            previous: CachedSearch?,
            fresh: List<SourceSearchResult>,
            expected: Map<String, Int>,
            nowMs: Long,
        ): CachedSearch? {
            val answers = fresh.filter(SourceSearchResult::isSuccessful).groupBy { it.source }
            val pending = expected.filter { (source, count) ->
                answers[source].orEmpty().size < count
            }.keys
            val known = previous?.outcomes.orEmpty().groupBy { it.source }

            val outcomes = (known.keys + answers.keys).flatMap { source ->
                val old = known[source].orEmpty()
                val new = answers[source].orEmpty()
                // A half-answered source must not lose rows an earlier attempt found.
                if (source in pending && old.rowCount() > new.rowCount()) old
                else new.ifEmpty { old }
            }
            if (outcomes.isEmpty()) return null
            return CachedSearch(outcomes, pending, previous?.timestamp ?: nowMs)
        }

        private fun List<SourceSearchResult>.rowCount() = sumOf { it.torrents.size }
    }
}
