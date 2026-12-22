package io.github.flavyu22.movietorrentsearchtv.util

import io.github.flavyu22.movietorrentsearchtv.model.TmdbSeries
import org.junit.Assert.assertEquals
import org.junit.Test

/** Rows, order and numbers are real TMDB answers for a Romanian app language (2026-12-22). */
class CatalogueSearchRankingTest {

    private fun item(name: String, original: String, votes: Int?, popularity: Double?) = TmdbSeries(
        id = (name + votes).hashCode().toLong(), name = name, originalName = original,
        posterPath = null, firstAirDate = null, voteAverage = null, overview = null,
        genreIds = null, voteCount = votes, popularity = popularity,
    )

    private fun rank(query: String, vararg items: TmdbSeries) =
        CatalogueSearchRanking.rankTmdb(items.toList(), query)

    @Test
    fun translatedFilmBeatsLiteralButObscureTitles() {
        val film = item("Călătoria lui Chihiro", "千と千尋の神隠し", 19455, 46.9)
        val ranked = rank(
            "spirited away",
            item("The Art of 'Spirited Away'", "The Art of 'Spirited Away'", 7, 1.2),
            item("Uncovering Spirited Away", "Uncovering Spirited Away", 1, 0.2),
            film,
        )
        assertEquals(film, ranked.first())
        assertEquals(3, ranked.size)
    }

    @Test
    fun exactTitleBeatsMorePopularLooseMatches() {
        val dark = item("Întuneric", "Dark", 8093, 46.9)
        assertEquals(
            dark,
            rank("dark", item("Umbrele întunecate", "Dark Shadows", 101, 152.0), dark).first(),
        )
        val heat = item("Obsesia", "Heat", 1000, 19.9)
        assertEquals(
            heat,
            rank("heat", item("Captură la dublu", "The Heat", 2000, 5.7), heat).first(),
        )
    }

    @Test
    fun englishSearchAddsFilmMissingFromLocalizedPages() {
        val horror = item("Parazit", "Parasite", 93, 2.0)
        val wives = item("Clubul nevestelor părăsite", "The First Wives Club", 872, 3.9)
        val korean = item("Parasite", "기생충", 22004, 30.0)
        val ranked = CatalogueSearchRanking.rankTmdb(
            listOf(horror, wives), "parasite", english = listOf(korean, horror),
        )
        assertEquals(listOf(korean, horror, wives), ranked)
    }

    @Test
    fun englishCopyOfAKnownFilmKeepsTheLocalizedRow() {
        val localized = item("Platforma", "El hoyo", 8235, 20.0)
        val english = localized.copy(name = "The Platform")
        assertEquals(
            listOf(localized),
            CatalogueSearchRanking.rankTmdb(listOf(localized), "the platform", listOf(english)),
        )
    }

    @Test
    fun ignoresDiacriticsAndMissingNumbers() {
        val exact = item("Călătoria", "X", null, null)
        assertEquals(exact, rank("calatoria", item("Y", "Y", 1, 1.0), exact).first())
        assertEquals(emptyList<TmdbSeries>(), rank("anything"))
    }
}
