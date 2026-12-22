package io.github.flavyu22.movietorrentsearchtv.viewmodel

import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonGroupingTest {

    private fun row(hash: String, se: String?) = UnifiedTorrent(
        infoHash = hash,
        title = "Show $hash",
        magnetUrl = "magnet:?xt=urn:btih:$hash",
        size = "1 GB",
        seeds = 1,
        peers = 0,
        quality = "1080p",
        source = "test",
        seasonEpisode = se,
        isSeries = true,
    )

    // Order as the user's sort produced it (e.g. by date): deliberately not by episode.
    private val rows = listOf(
        row("a", "S01E03"),
        row("b", "S02E01"),
        row("c", "S01E01"),
        row("d", null), // complete series pack
        row("e", "S01E00"), // season 1 pack
        row("f", "S01E03"),
    )

    @Test
    fun parsesNormalizedTags() {
        assertEquals(1 to 3, SeasonGrouping.parse("S01E03"))
        assertEquals(12 to 105, SeasonGrouping.parse("s12e105"))
        assertNull(SeasonGrouping.parse(null))
        assertNull(SeasonGrouping.parse("1x03"))
        for (bad in listOf("", "S", "SE", "S1E", "S001E01", "S01E0001", "SxxE01", "S01E0E")) {
            assertNull(bad, SeasonGrouping.parse(bad))
        }
        assertEquals(1 to 0, SeasonGrouping.parse(" S1E0 "))
        assertNull(SeasonGrouping.parse("S00E01")) // specials go to "Complete series"
    }

    @Test
    fun listsSeasonsAndDefaultsToTheFirst() {
        assertEquals(listOf(1, 2), SeasonGrouping.seasons(rows))
        assertTrue(SeasonGrouping.hasOther(rows))
        assertEquals(SeasonFilter.Season(1), SeasonGrouping.defaultFilter(rows))
        assertEquals(SeasonFilter.All, SeasonGrouping.defaultFilter(listOf(row("x", null))))
    }

    @Test
    fun seasonGroupsByEpisodeWithPackFirstAndKeepsSortInsideGroups() {
        val entries = SeasonGrouping.entries(rows, SeasonFilter.Season(1))
        val rendered = entries.map {
            when (it) {
                is SeasonListEntry.Header -> "E${it.episode}"
                is SeasonListEntry.Row -> it.torrent.infoHash
            }
        }
        assertEquals(listOf("E0", "e", "E1", "c", "E3", "a", "f"), rendered)
    }

    @Test
    fun allIsFlatAndOtherHoldsUntaggedRows() {
        val all = SeasonGrouping.entries(rows, SeasonFilter.All)
        assertEquals(rows.map { it.infoHash }, all.map { it.key })
        assertFalse(all.any { it is SeasonListEntry.Header })

        val other = SeasonGrouping.entries(rows, SeasonFilter.Other)
        assertEquals(listOf("d"), other.map { it.key })
    }

    @Test
    fun multiSeasonPacksGoToCompleteSeries() {
        assertTrue(SeasonGrouping.isMultiSeason("The Mentalist S01-S08 720p 10bit WEB-DL"))
        assertTrue(SeasonGrouping.isMultiSeason("The Mentalist Season 1 2 3 4 5 6 7 - threesixtyp"))
        assertTrue(SeasonGrouping.isMultiSeason("Show Seasons 1-7 1080p"))
        assertTrue(SeasonGrouping.isMultiSeason("Grey s Anatomy 2005 S01 S20 480p"))
        assertFalse(SeasonGrouping.isMultiSeason("Show Season 8 S08 1080p"))
        assertTrue(SeasonGrouping.isMultiSeason("Show Complete Series 720p"))
        assertFalse(SeasonGrouping.isMultiSeason("The Mentalist 2008 Season 1 Complete 720p AMZN"))
        assertFalse(SeasonGrouping.isMultiSeason("The Mentalist S01 1080p BluRay x265"))
        assertFalse(SeasonGrouping.isMultiSeason("Show S01E01-E02 1080p"))

        val pack = row("p", "S01E00").copy(title = "Show S01-S08 720p")
        val entries = SeasonGrouping.entries(rows + pack, SeasonFilter.Season(1))
        assertFalse(entries.any { it.key == "p" })
        assertTrue(SeasonGrouping.entries(rows + pack, SeasonFilter.Other).any { it.key == "p" })
    }

    @Test
    fun vanishedSeasonFallsBackToDefault() {
        val onlySeasonOne = rows.filter { it.seasonEpisode?.startsWith("S01") == true }
        assertEquals(
            SeasonFilter.Season(1),
            SeasonGrouping.resolve(onlySeasonOne, SeasonFilter.Season(2)),
        )
        assertEquals(
            SeasonFilter.Season(1),
            SeasonGrouping.resolve(onlySeasonOne, SeasonFilter.Other),
        )
    }
}
