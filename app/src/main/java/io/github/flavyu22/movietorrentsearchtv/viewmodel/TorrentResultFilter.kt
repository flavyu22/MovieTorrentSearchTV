package io.github.flavyu22.movietorrentsearchtv.viewmodel

import io.github.flavyu22.movietorrentsearchtv.data.scraper.normalizeQualityLabel
import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent
import io.github.flavyu22.movietorrentsearchtv.util.TorrentMatcher
import io.github.flavyu22.movietorrentsearchtv.viewmodel.AggregatedTorrentViewModel.SortOption
import kotlin.math.log2
import kotlin.math.roundToInt

/**
 * Outcome of one filter/sort pass over the accumulated source rows.
 *
 * [totalCount] is deliberately counted *after* the language filter but *before* the
 * quality filter. The details screen renders its "no results match the active filters"
 * state from `visible.isEmpty() && totalCount > 0`, so this is what distinguishes
 * "the sources answered but the filters hid everything" from a genuine zero-result
 * search. It also drives the "+N hidden by filters" count in the summary line.
 */
internal data class FilteredTorrentResults(
    val visible: List<UnifiedTorrent>,
    val totalCount: Int,
    val qualities: List<String>
)

/**
 * Pure filtering/sorting of the aggregated torrent rows.
 *
 * This used to live as a private method on [AggregatedTorrentViewModel], which made it
 * untestable: the method needs an `Application` to read the app-language preference,
 * and the project has no Robolectric dependency. Splitting it out lets JVM unit tests
 * reproduce the filter combinations directly — including the "filters hid every row"
 * state, which is very hard to trigger with live provider data because
 * `TorrentMatcher.matchesAppLanguage` only rejects titles carrying an explicit
 * foreign-language tag.
 */
internal object TorrentResultFilter {

    /**
     * @param appLanguage resolved app language code ("EN", "RO", …). Consulted when
     *   [languageFilter] is `true` and by [SortOption.RECOMMENDED].
     */
    fun filterAndSort(
        baseResults: List<UnifiedTorrent>,
        targetQuality: String,
        sort: SortOption,
        languageFilter: Boolean,
        appLanguage: String
    ): FilteredTorrentResults {
        // Memoize the language lookup: the whole sort/filter pass runs per emission, and
        // each call would otherwise re-read the preference. One read per pass is
        // sufficient because the pass itself is atomic with respect to a single emission.
        val language = if (languageFilter) appLanguage else ""

        // One traversal instead of three. The language filter, the series flag and the quality
        // label of every surviving row are all derived from the same list, and they used to be
        // three separate passes (`filter`, `any`, then `map` for the chip list). The quality
        // label was additionally classified *twice* per row — once by the quality filter and
        // once by the chip list — and each classification runs up to six regex scans. With ~800
        // aggregated rows and one pass per source emission, that dominated the details screen's
        // streaming updates.
        val rows = ArrayList<UnifiedTorrent>(baseResults.size)
        val labels = ArrayList<String>(baseResults.size)
        var seriesMode = false
        for (torrent in baseResults) {
            if (languageFilter && !TorrentMatcher.matchesAppLanguage(torrent.title, language)) continue
            rows += torrent
            labels += normalizeQualityLabel(torrent.quality)
            if (torrent.isSeries) seriesMode = true
        }

        val filtered: List<UnifiedTorrent> = if (targetQuality == "All") {
            rows
        } else {
            val matching = ArrayList<UnifiedTorrent>(rows.size)
            for (index in rows.indices) {
                if (labels[index].equals(targetQuality, ignoreCase = true)) matching += rows[index]
            }
            matching
        }

        val sorted = when (sort) {
            SortOption.RECOMMENDED -> sortByRecommendation(filtered, seriesMode, appLanguage)

            SortOption.QUALITY_DESC ->
                if (seriesMode) filtered.sortedWith(QUALITY_SERIES_COMPARATOR) else filtered.sorted()

            SortOption.SEEDS_DESC -> filtered.sortedWith(
                if (seriesMode) SEEDS_SERIES_COMPARATOR else SEEDS_COMPARATOR
            )

            SortOption.SIZE_ASC -> filtered.sortedWith(SIZE_COMPARATOR)

            SortOption.DATE_DESC -> filtered.sortedWith(DATE_COMPARATOR)

            SortOption.SOURCE -> filtered.sortedWith(SOURCE_COMPARATOR)
        }
        // `labels` already holds one normalized label per surviving row, so the chip list is a
        // de-duplication of that pass rather than a second classification of the whole list.
        val qualities = labels.distinct().sortedByDescending(UnifiedTorrent::qualityScoreFor)
        return FilteredTorrentResults(sorted, rows.size, listOf("All") + qualities)
    }

    /** Scores each row once, then sorts; series keep their episode order first. */
    private fun sortByRecommendation(
        rows: List<UnifiedTorrent>,
        seriesMode: Boolean,
        appLanguage: String,
    ): List<UnifiedTorrent> = rows
        .map { it to recommendationScore(it, appLanguage) }
        .sortedWith { (first, firstScore), (second, secondScore) ->
            val byEpisode = if (seriesMode) {
                (first.seasonEpisode ?: LAST_EPISODE_KEY)
                    .compareTo(second.seasonEpisode ?: LAST_EPISODE_KEY)
            } else {
                0
            }
            when {
                byEpisode != 0 -> byEpisode
                firstScore != secondScore -> secondScore.compareTo(firstScore)
                else -> compareQualityThenSeeds(first, second)
            }
        }
        .map { it.first }

    /**
     * What is most likely to play well on a TV. Seeders count logarithmically (going from 2 to
     * 20 matters, from 500 to 900 does not); 1080p and 2160p are worth the same, so the better
     * seeded one wins; very large files are pushed down because they rarely stream smoothly.
     */
    internal fun recommendationScore(torrent: UnifiedTorrent, appLanguage: String): Int {
        val seeds = torrent.seeds.coerceIn(0, MAX_SCORED_SEEDS)
        val health = if (seeds == 0) -80 else (12 * log2(seeds + 1.0)).roundToInt()
        val quality = when (normalizeQualityLabel(torrent.quality)) {
            "CAM" -> -150
            "4320p" -> 20
            "2160p", "1080p" -> 60
            "720p" -> 40
            "480p" -> 10
            else -> 15
        }
        val size = torrent.sizeInBytes
        val sizePenalty = when {
            size > 60 * GIB -> 60
            size > 25 * GIB -> 30
            else -> 0
        }
        val language = if (appLanguage.isNotBlank() &&
            TorrentMatcher.isInAppLanguage(torrent.title, appLanguage)
        ) 30 else 0
        return health + quality + language - sizePenalty
    }

    private const val MAX_SCORED_SEEDS = 1_000
    private const val GIB = 1024L * 1024L * 1024L

    // ─── Precompiled, allocation-free comparators ─────────────────────────────────────────
    //
    // `compareBy { … }.thenByDescending { … }` reads as free, but every level's `compare` ends
    // up in `compareValuesBy(a, b, selector)`, whose `vararg selectors` parameter allocates a
    // fresh Object[] on *each* comparison. A three-level chain therefore allocated three arrays
    // per comparison — ~24k throw-away arrays for a single 800-row sort, repeated on every
    // emission of a multi-source search and on every filter/sort change. The ladders below
    // compare the (already memoized) keys directly and allocate nothing.
    //
    // Rows without season/episode metadata sort last, matching the previous `"ZZZ"` sentinel.
    private const val LAST_EPISODE_KEY = "ZZZ"

    /** Descending quality score, then descending seeds — the shared tail of most orders. */
    private fun compareQualityThenSeeds(first: UnifiedTorrent, second: UnifiedTorrent): Int {
        val byQuality = second.qualityScore.compareTo(first.qualityScore)
        return if (byQuality != 0) byQuality else second.seeds.compareTo(first.seeds)
    }

    private val QUALITY_SERIES_COMPARATOR = Comparator { first: UnifiedTorrent, second: UnifiedTorrent ->
        val byEpisode = (first.seasonEpisode ?: LAST_EPISODE_KEY)
            .compareTo(second.seasonEpisode ?: LAST_EPISODE_KEY)
        if (byEpisode != 0) byEpisode else compareQualityThenSeeds(first, second)
    }

    private val SEEDS_COMPARATOR = Comparator { first: UnifiedTorrent, second: UnifiedTorrent ->
        val bySeeds = second.seeds.compareTo(first.seeds)
        if (bySeeds != 0) bySeeds else second.qualityScore.compareTo(first.qualityScore)
    }

    private val SEEDS_SERIES_COMPARATOR = Comparator { first: UnifiedTorrent, second: UnifiedTorrent ->
        val byEpisode = (first.seasonEpisode ?: LAST_EPISODE_KEY)
            .compareTo(second.seasonEpisode ?: LAST_EPISODE_KEY)
        if (byEpisode != 0) byEpisode else SEEDS_COMPARATOR.compare(first, second)
    }

    private val SIZE_COMPARATOR = Comparator { first: UnifiedTorrent, second: UnifiedTorrent ->
        val bySize = sizeSortKey(first).compareTo(sizeSortKey(second))
        if (bySize != 0) bySize else compareQualityThenSeeds(first, second)
    }

    private val DATE_COMPARATOR = Comparator { first: UnifiedTorrent, second: UnifiedTorrent ->
        val byDate = second.uploadTimeMillis.compareTo(first.uploadTimeMillis)
        if (byDate != 0) byDate else compareQualityThenSeeds(first, second)
    }

    private val SOURCE_COMPARATOR = Comparator { first: UnifiedTorrent, second: UnifiedTorrent ->
        // `sourceSortKey` is memoized per instance; the previous `source.lowercase(Locale.ROOT)`
        // selector allocated a String on every comparison instead.
        val bySource = first.sourceSortKey.compareTo(second.sourceSortKey)
        if (bySource != 0) bySource else compareQualityThenSeeds(first, second)
    }

    /** Unparsable sizes sort last, exactly as the previous `?: Long.MAX_VALUE` fallback did. */
    private fun sizeSortKey(torrent: UnifiedTorrent): Long {
        val size = torrent.sizeInBytes
        return if (size > 0L) size else Long.MAX_VALUE
    }

}