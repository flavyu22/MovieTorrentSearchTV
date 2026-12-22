package io.github.flavyu22.movietorrentsearchtv

import io.github.flavyu22.movietorrentsearchtv.data.scraper.EztvScraper
import io.github.flavyu22.movietorrentsearchtv.data.scraper.PirateBayScraper
import io.github.flavyu22.movietorrentsearchtv.data.scraper.extractQuality
import io.github.flavyu22.movietorrentsearchtv.data.scraper.extractSeasonEpisode
import io.github.flavyu22.movietorrentsearchtv.data.scraper.normalizeQualityLabel
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.TmdbAlternativeTitle
import io.github.flavyu22.movietorrentsearchtv.model.TmdbAlternativeTitles
import io.github.flavyu22.movietorrentsearchtv.model.TmdbExternalIds
import io.github.flavyu22.movietorrentsearchtv.model.TmdbTitleDetails
import io.github.flavyu22.movietorrentsearchtv.model.TorrentSource
import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent
import io.github.flavyu22.movietorrentsearchtv.util.TmdbTitleEnricher
import io.github.flavyu22.movietorrentsearchtv.util.TorrentMatcher
import io.github.flavyu22.movietorrentsearchtv.viewmodel.AggregatedTorrentViewModel.SortOption
import io.github.flavyu22.movietorrentsearchtv.viewmodel.TorrentResultFilter
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Good releases that used to be lost or mislabelled between the indexes and the screen. */
class SearchCoverageTest {
    private fun hash(seed: Int) = seed.toString(16).padStart(40, '0')

    private fun torrent(
        title: String, seeds: Int = 10, quality: String = "1080p", size: String = "4 GB", id: Int = 1,
    ) = UnifiedTorrent(
        infoHash = hash(id), title = title, magnetUrl = "magnet:?xt=urn:btih:${hash(id)}",
        size = size, seeds = seeds, peers = 0, quality = quality, source = "TPB",
    )

    private fun movie(
        title: String, year: Int?, original: String? = title, series: Boolean = false,
    ) = Movie(
        id = 1L, title = title, originalTitle = original, imdbCode = null, posterPath = null,
        mediumPosterPath = null, year = year, ytTrailerCode = null, genres = null,
        torrents = null, isSeries = series,
    )

    private fun relevant(movie: Movie, release: String) =
        TorrentMatcher.isTorrentRelevant(torrent(release), movie)

    private fun client(urls: MutableList<String>, respond: (Request) -> Pair<Int, String>) =
        OkHttpClient.Builder().addInterceptor { chain ->
            urls += chain.request().url.toString()
            val (code, body) = respond(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()

    @Test
    fun pirateBaySearchIncludesHdAndUhdCategories() = runBlocking {
        val urls = CopyOnWriteArrayList<String>()
        val scraper = PirateBayScraper(client(urls) { 200 to "[]" })
        scraper.search("Dune", TorrentSource.Category.MOVIES)
        scraper.search("The Bear", TorrentSource.Category.TV_SHOWS)
        assertTrue(urls[0], urls[0].endsWith("&cat=201,207,211"))
        assertTrue(urls[1], urls[1].endsWith("&cat=205,208,212"))
    }

    private fun eztvPage(page: Int, total: Int) =
        """{"torrents_count":$total,"torrents":[{"title":"Show S0${page}E01 1080p",
        "magnet_url":"magnet:?xt=urn:btih:${hash(page)}","seeds":1,"peers":1}]}"""

    @Test
    fun eztvReadsEveryPageAndSurvivesABrokenOne() = runBlocking {
        val urls = CopyOnWriteArrayList<String>()
        val scraper = EztvScraper(client(urls) { request ->
            val page = request.url.queryParameter("page")!!.toInt()
            if (page == 3) 500 to "" else 200 to eztvPage(page, total = 350)
        })
        val rows = scraper.searchByImdb("tt0413573")
        assertEquals(4, urls.size)
        assertEquals(listOf("S01E01", "S02E01", "S04E01"), rows.map { it.seasonEpisode })
    }

    @Test
    fun eztvPageCountIsBounded() {
        val scraper = EztvScraper(OkHttpClient())
        assertEquals(1, scraper.pageCount(-5))
        assertEquals(1, scraper.pageCount(100))
        assertEquals(2, scraper.pageCount(101))
        assertEquals(16, scraper.pageCount(1_549))
        assertEquals(20, scraper.pageCount(Int.MAX_VALUE / 2))
    }

    @Test
    fun audioChannelsAndCodecAreNotAnEpisode() {
        assertEquals("S08E00", extractSeasonEpisode("Game of Thrones - Season 8 S08 - 2019 1080p Bluray AAC5.1 x264-R"))
        assertEquals("S02E00", extractSeasonEpisode("The Bear S02 1080p DDP5.1 x265"))
        assertEquals(null, extractSeasonEpisode("Oppenheimer 2023 1080p WEB-DL DDP5.1 x264"))
        assertEquals("S03E04", extractSeasonEpisode("Show.3x04.1080p"))
        assertEquals("S01E02", extractSeasonEpisode("Show 1x02 AAC2.0 x264"))
    }

    @Test
    fun explicitResolutionBeatsUhdAndAmbiguousCamWordsNeedContext() {
        assertEquals("1080p x265", extractQuality("Dune 2021 1080p UHD BluRay x265"))
        assertEquals("2160p", extractQuality("Dune 2021 UHD BluRay"))
        assertEquals("2160p HDR", extractQuality("Dune 2021 2160p DV WEB-DL"))
        assertEquals("1080p", extractQuality("Cam 2018 1080p WEB-DL"))
        assertEquals("1080p", extractQuality("Show.S01E01.1080p.HDTV.ts"))
        assertEquals("CAM", extractQuality("Dune Part Two 2024 1080p CAM x264"))
        assertEquals("CAM", extractQuality("Dune.Part.Two.2024.HDTS.1080p"))
        assertEquals("CAM", normalizeQualityLabel("CAM"))
    }

    @Test
    fun joinedSplitAndApostropheTitlesMatch() {
        assertTrue(relevant(movie("Schindler's List", 1993), "Schindlers.List.1993.1080p.BluRay"))
        assertTrue(relevant(movie("Schindler's List", 1993), "Schindler s List 1993 1080p"))
        assertTrue(relevant(movie("Schindler\u2019s List", 1993), "Schindler's List (1993) 1080p"))
        assertTrue(relevant(movie("Ocean's Eleven", 2001), "Oceans.Eleven.2001.1080p"))
        assertTrue(relevant(movie("Grey's Anatomy", 2005, series = true), "Greys.Anatomy.S01E02.1080p"))
        assertTrue(relevant(movie("The Queen's Gambit", 2020, series = true), "The.Queens.Gambit.S01.1080p"))
        assertTrue(relevant(movie("Spider-Man: No Way Home", 2021), "Spiderman.No.Way.Home.2021.1080p"))
        assertTrue(relevant(movie("Spider-Man: No Way Home", 2021), "Spider.Man.No.Way.Home.2021.1080p"))
        assertTrue(relevant(movie("S.W.A.T.", 2017, series = true), "SWAT.S01E01.1080p"))
        assertTrue(relevant(movie("WALL\u00B7E", 2008), "Walle.2008.1080p"))
    }

    @Test
    fun looserWordJoiningStillRejectsOtherTitles() {
        assertFalse(relevant(movie("Spider-Man: No Way Home", 2021), "Spiderman.Far.From.Home.2019.1080p"))
        assertFalse(relevant(movie("Ocean's Eleven", 2001), "Oceans.Twelve.2004.1080p"))
        assertFalse(relevant(movie("Iron Man", 2008), "Iron.Man.2.2010.1080p"))
        assertFalse(relevant(movie("Super", 2010), "Superman.2010.1080p"))
        assertFalse(relevant(movie("Batman", 1989), "Bat.Wings.Man.1989.1080p"))
    }

    @Test
    fun englishTitleFromTmdbMakesLocalizedEntriesMatch() {
        val localized = movie("Par\u00E1sitos", 2019, original = "\uAE30\uC0DD\uCDA9")
        assertFalse(relevant(localized, "Parasite.2019.1080p.BluRay"))
        val enriched = TmdbTitleEnricher.enrich(
            localized,
            TmdbTitleDetails(title = "Parasite", externalIds = TmdbExternalIds("tt6751668")),
        )
        assertEquals("tt6751668", enriched.imdbCode)
        assertTrue(relevant(enriched, "Parasite.2019.1080p.BluRay"))

        val series = TmdbTitleEnricher.enrich(
            movie("La casa de papel", 2017, series = true),
            TmdbTitleDetails(name = "Money Heist"),
        )
        assertTrue(relevant(series, "Money.Heist.S01E01.1080p"))
    }

    @Test
    fun onlyUnambiguousEnglishAlternativesAreKept() {
        val enriched = TmdbTitleEnricher.enrich(
            movie("Harry Potter und der Stein der Weisen", 2001),
            TmdbTitleDetails(
                title = "Harry Potter and the Philosopher's Stone",
                externalIds = TmdbExternalIds("not-an-id"),
                alternativeTitles = TmdbAlternativeTitles(
                    titles = listOf(
                        TmdbAlternativeTitle("US", "Harry Potter and the Sorcerer's Stone"),
                        TmdbAlternativeTitle("US", "HP1"),
                        TmdbAlternativeTitle("IT", "Harry Potter e la pietra filosofale"),
                    ),
                ),
            ),
        )
        assertEquals(null, enriched.imdbCode)
        assertEquals(listOf("Harry Potter and the Sorcerer's Stone"), enriched.alternativeTitles)
        assertTrue(relevant(enriched, "Harry.Potter.and.the.Sorcerers.Stone.2001.1080p"))
    }

    @Test
    fun recommendedPutsWellSeededStreamableReleasesFirst() {
        val good = torrent("Film.2024.1080p.WEB-DL", seeds = 300, id = 1)
        val dead = torrent("Film.2024.2160p.WEB-DL", seeds = 0, quality = "2160p", id = 2)
        val cam = torrent("Film.2024.HDCAM", seeds = 900, quality = "CAM", id = 3)
        val huge = torrent("Film.2024.2160p.REMUX", seeds = 300, quality = "2160p", size = "80 GB", id = 4)
        val weak = torrent("Film.2024.720p.WEB-DL", seeds = 3, quality = "720p", id = 5)
        val sorted = TorrentResultFilter.filterAndSort(
            listOf(dead, cam, weak, huge, good), "All", SortOption.RECOMMENDED, false, "EN",
        ).visible
        assertEquals(good, sorted.first())
        assertEquals(huge, sorted[1])
        assertEquals(weak, sorted[2])
        // Unseeded and cinema-recorded releases sink below everything watchable.
        assertEquals(setOf(dead, cam), sorted.takeLast(2).toSet())
    }

    @Test
    fun recommendedPrefersTheAppLanguage() {
        val romanian = torrent("Film.2024.1080p.Romanian", seeds = 40, id = 1)
        val untagged = torrent("Film.2024.1080p", seeds = 60, id = 2)
        fun first(language: String) = TorrentResultFilter.filterAndSort(
            listOf(untagged, romanian), "All", SortOption.RECOMMENDED, false, language,
        ).visible.first()
        assertEquals(romanian, first("RO"))
        assertEquals(untagged, first("EN"))

        // "Dual Audio" is usually Japanese + English, not the app language.
        val dual = torrent("Film (2001) 1080p Dual Audio", seeds = 195, id = 3)
        val seeded = torrent("Film (2001) 1080p BluRay", seeds = 442, id = 4)
        assertEquals(seeded, TorrentResultFilter.filterAndSort(
            listOf(dual, seeded), "All", SortOption.RECOMMENDED, false, "RO",
        ).visible.first())
    }
}
