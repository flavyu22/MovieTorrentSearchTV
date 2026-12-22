package io.github.flavyu22.movietorrentsearchtv.data.scraper

import io.github.flavyu22.movietorrentsearchtv.model.TorrentSource
import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TheRarbgScraperTest {
    private val scraper = TheRarbgScraper(okhttp3.OkHttpClient())

    /** Rows taken from a live `keywords:iron man 2008:format:json` response (2026-11-26). */
    private val liveSample = """
        {"links":{"next":null,"previous":null},"page_size":50,"count":4,"total":4,"results":[
          {"pk":"85977c","n":"Iron Man 2008 REPACK 1080p HFR BluRay H265 10bit HDR-Robo29",
           "a":1754026507,"c":"Movies","s":7247984540,"t":"/009/2073bbc843b973019cfc.jpg",
           "u":"TvTeam","se":57,"le":16,"i":"tt0371746",
           "h":"ADB39F9ABDB96376BE490B0DF62BFE0992FDC461","tg":["1080p","BluRay","x265"]},
          {"pk":"1a2b3c","n":"Some Adult Release 1080p","a":1754026507,"c":"XXX","s":1000,
           "se":5,"le":1,"h":"0F76630B2ABF2B4C28FB3A9628A9C8AB7404575A"},
          {"pk":"bad hash","n":"Broken hash row","a":0,"c":"Movies","s":10,"se":1,"le":0,"h":"XYZ"},
          {"pk":"9f9f9f","n":"The Bear S03E01 1080p HULU WEB H264-SuccessfulCrab","a":1719446400,
           "c":"TV","s":1500000000,"se":120,"le":30,"i":"tt14452776",
           "h":"0d07e4f103e30da703c41ce6accaf5ceee3e5d7e"}
        ]}
    """.trimIndent()

    @Test
    fun liveResponseProducesUnifiedTorrents() {
        val results = scraper.parseResponse(liveSample)

        // The XXX row and the malformed-hash row are dropped.
        assertEquals(2, results.size)
        val film = results.first()
        assertEquals("TheRARBG", film.source)
        assertEquals("adb39f9abdb96376be490b0df62bfe0992fdc461", film.infoHash)
        assertEquals(57, film.seeds)
        assertEquals(16, film.peers)
        assertTrue(film.magnetUrl.startsWith("magnet:?xt=urn:btih:adb39f9abdb96376be490b0df62bfe0992fdc461&dn="))
        // Display name uses %20, never '+'.
        assertTrue(film.magnetUrl.contains("Iron%20Man%202008"))
        assertTrue(film.size.isNotBlank())
        assertEquals("1754026507", film.uploadDate)
        assertEquals(1_754_026_507_000L, UnifiedTorrent.parseUploadDateToMillis(film.uploadDate))
        assertEquals(
            "https://therarbg.to/post-detail/85977c/iron-man-2008-repack-1080p-hfr-bluray-h265-10bit-hdr-robo29/",
            film.originalLink,
        )
        assertFalse(film.isSeries)

        val episode = results.last()
        assertTrue(episode.isSeries)
        assertEquals(120, episode.seeds)
    }

    @Test
    fun detailLinkSlugIsAsciiAndNeverEmpty() {
        val body = """{"results":[{"pk":"9389ed","n":"Железный (2008)","c":"Movies",
            "s":1,"se":1,"le":0,"h":"adb39f9abdb96376be490b0df62bfe0992fdc461"}]}"""
        assertEquals(
            "https://therarbg.to/post-detail/9389ed/2008/",
            scraper.parseResponse(body).single().originalLink,
        )
        val cyrillicOnly = body.replace(" (2008)", "")
        assertEquals(
            "https://therarbg.to/post-detail/9389ed/torrent/",
            scraper.parseResponse(cyrillicOnly).single().originalLink,
        )
    }

    @Test
    fun nonVideoCategoriesAreAlwaysDropped() {
        val results = scraper.parseResponse(liveSample)
        assertTrue(results.none { it.title.contains("Adult") })
    }

    @Test
    fun unsafePostKeyNeverBecomesALink() {
        val body = """{"results":[{"pk":"../../evil","n":"Film 2020 1080p","c":"Movies",
            "s":1,"se":1,"le":0,"h":"adb39f9abdb96376be490b0df62bfe0992fdc461"}]}"""
        assertNull(scraper.parseResponse(body).single().originalLink)
    }

    @Test
    fun emptyResultsYieldNothingAndMissingArrayIsAnError() {
        assertTrue(scraper.parseResponse("""{"results":[]}""").isEmpty())
        val failure = runCatching { scraper.parseResponse("""{"detail":"x"}""") }
        assertTrue(failure.isFailure)
    }

    @Test
    fun searchUrlUsesCategoryFilterAndEncodesSpaces() {
        assertEquals(
            "https://therarbg.to/get-posts/keywords:Iron%20Man%202008:category:Movies:format:json/",
            scraper.buildSearchUrl("Iron Man 2008", TorrentSource.Category.MOVIES),
        )
        assertEquals(
            "https://therarbg.to/get-posts/keywords:The%20Bear:category:TV:format:json/",
            scraper.buildSearchUrl("The Bear", TorrentSource.Category.TV_SHOWS),
        )
        assertEquals(
            "https://therarbg.to/get-posts/keywords:tt0371746:format:json/",
            scraper.buildSearchUrl("tt0371746", TorrentSource.Category.ALL),
        )
    }

    @Test
    fun onlyMoviesAndSeriesAreSupported() {
        val categories = scraper.source.supportedCategories
        assertEquals(
            listOf(TorrentSource.Category.MOVIES, TorrentSource.Category.TV_SHOWS),
            categories,
        )
    }
}
