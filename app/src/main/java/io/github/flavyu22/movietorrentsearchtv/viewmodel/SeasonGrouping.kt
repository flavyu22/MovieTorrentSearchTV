package io.github.flavyu22.movietorrentsearchtv.viewmodel

import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent

/** Which slice of a series' releases the details screen shows. */
sealed interface SeasonFilter {
    /** Every release, flat, in the user's sort order. */
    data object All : SeasonFilter

    /** One season, grouped by episode (season packs first). */
    data class Season(val number: Int) : SeasonFilter

    /** Releases without a season tag: complete-series packs, specials, untagged rows. */
    data object Other : SeasonFilter
}

/** One line of the series list: an episode header or a release row. */
sealed interface SeasonListEntry {
    val key: String

    /** [episode] 0 is the "full season" group (season packs, tagged `SxxE00`). */
    data class Header(val episode: Int, override val key: String) : SeasonListEntry

    data class Row(val torrent: UnifiedTorrent) : SeasonListEntry {
        override val key: String get() = torrent.infoHash
    }
}

/**
 * Turns the flat, already filtered and sorted release list of a series into seasons and
 * episodes. Pure and allocation-light so it can run on every result emission.
 *
 * Scrapers normalize the tag to `SxxEyy` (see `extractSeasonEpisode`); a season pack is
 * `SxxE00`, and a release with no tag (complete series, "The Mentalist (2008)") has none.
 */
object SeasonGrouping {
    /** (season, episode) of a release, or null when it carries no usable tag. */
    fun parse(seasonEpisode: String?): Pair<Int, Int>? {
        // Hand-parsed: this runs on the main thread several times per row and emission, and a
        // long-running series now brings well over a thousand rows.
        val tag = seasonEpisode?.trim() ?: return null
        val split = tag.indexOf('E', ignoreCase = true)
        if (!tag.startsWith('S', ignoreCase = true) || split !in 2..3 ||
            tag.length - split - 1 !in 1..3
        ) return null
        for (index in 1 until tag.length) {
            if (index != split && tag[index] !in '0'..'9') return null
        }
        val season = tag.substring(1, split).toInt()
        val episode = tag.substring(split + 1).toInt()
        // Season 0 is "specials"; it has no natural place among numbered seasons.
        return if (season >= 1) season to episode else null
    }

    /**
     * Packs spanning several seasons ("S01-S08", "Season 1 2 3 4 5 6 7", "Seasons 1-7",
     * "Complete Series"). The scrapers tag them with their *first* season (`S01E00`), which
     * filed an 8-season, 38 GB pack under "Season 1 > Full season".
     */
    private val MULTI_SEASON = listOf(
        Regex("""\bS\d{1,2}\s*[-–]\s*S?\d{1,2}\b(?!\s*E)""", RegexOption.IGNORE_CASE),
        // Indexes that strip punctuation: "S01 S20".
        Regex("""\bS\d{1,2}\s+S\d{1,2}\b""", RegexOption.IGNORE_CASE),
        Regex("""\bseasons?\s*\d{1,2}\s*(?:[-–&,]|to|and)?\s*\d{1,2}\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcomplete\s+series\b""", RegexOption.IGNORE_CASE),
    )

    fun isMultiSeason(title: String): Boolean = MULTI_SEASON.any { it.containsMatchIn(title) }

    /** (season, episode) used for grouping, or null for "Complete series". */
    private fun slot(torrent: UnifiedTorrent): Pair<Int, Int>? {
        val parsed = parse(torrent.seasonEpisode) ?: return null
        return if (parsed.second == 0 && isMultiSeason(torrent.title)) null else parsed
    }

    /** Numbered seasons present in [rows], ascending. */
    fun seasons(rows: List<UnifiedTorrent>): List<Int> =
        rows.mapNotNullTo(sortedSetOf()) { slot(it)?.first }.toList()

    /** True when some releases belong to no numbered season. */
    fun hasOther(rows: List<UnifiedTorrent>): Boolean =
        rows.any { slot(it) == null }

    /** Lands on the season being watched ([current]) or the first; falls back to everything. */
    fun defaultFilter(rows: List<UnifiedTorrent>, current: Int? = null): SeasonFilter {
        val seasons = seasons(rows)
        val season = current?.takeIf { it in seasons } ?: seasons.firstOrNull()
        return season?.let(SeasonFilter::Season) ?: SeasonFilter.All
    }

    /**
     * The entries to render for [filter]. A season that disappeared (filters changed) is
     * resolved to the default instead of showing an empty list.
     */
    fun entries(rows: List<UnifiedTorrent>, filter: SeasonFilter): List<SeasonListEntry> {
        val effective = resolve(rows, filter)
        return when (effective) {
            SeasonFilter.All -> rows.map(SeasonListEntry::Row)
            SeasonFilter.Other -> rows.filter { slot(it) == null }
                .map(SeasonListEntry::Row)
            is SeasonFilter.Season -> {
                // Group by episode, keeping the user's sort order inside each group.
                val byEpisode = sortedMapOf<Int, MutableList<UnifiedTorrent>>()
                rows.forEach { torrent ->
                    val (season, episode) = slot(torrent) ?: return@forEach
                    if (season == effective.number) {
                        byEpisode.getOrPut(episode) { ArrayList() }.add(torrent)
                    }
                }
                buildList {
                    byEpisode.forEach { (episode, torrents) ->
                        add(SeasonListEntry.Header(episode, "h_${effective.number}_$episode"))
                        torrents.forEach { add(SeasonListEntry.Row(it)) }
                    }
                }
            }
        }
    }

    /** [filter] if it still has rows in [rows], otherwise the default. */
    fun resolve(rows: List<UnifiedTorrent>, filter: SeasonFilter): SeasonFilter = when (filter) {
        SeasonFilter.All -> filter
        SeasonFilter.Other -> if (hasOther(rows)) filter else defaultFilter(rows)
        is SeasonFilter.Season -> if (filter.number in seasons(rows)) filter else defaultFilter(rows)
    }
}
