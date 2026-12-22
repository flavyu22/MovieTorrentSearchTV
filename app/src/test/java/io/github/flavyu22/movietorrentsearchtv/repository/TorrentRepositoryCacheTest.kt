package io.github.flavyu22.movietorrentsearchtv.repository

import io.github.flavyu22.movietorrentsearchtv.data.scraper.MultiSourceScraper
import io.github.flavyu22.movietorrentsearchtv.data.scraper.SourceSearchResult
import io.github.flavyu22.movietorrentsearchtv.data.scraper.TorrentScraper
import io.github.flavyu22.movietorrentsearchtv.model.TorrentSource
import io.github.flavyu22.movietorrentsearchtv.model.UnifiedTorrent
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentRepositoryCacheTest {

    private fun row(source: String, id: Int) = UnifiedTorrent(
        infoHash = "$source$id", title = "Film", magnetUrl = "magnet:?xt=urn:btih:$source$id",
        size = "1 GB", seeds = 1, peers = 0, quality = "1080p", source = source,
    )

    private inner class Source(name: String, var answer: suspend () -> Unit = {}) : TorrentScraper {
        val calls = AtomicInteger()
        override val source =
            TorrentSource(name, "https://example.test", 1f, listOf(TorrentSource.Category.ALL))
        override suspend fun search(query: String, category: TorrentSource.Category) = reply(1)
        override suspend fun searchByImdb(imdbId: String) = reply(2)
        private suspend fun reply(id: Int): List<UnifiedTorrent> {
            calls.incrementAndGet()
            answer()
            return listOf(row(source.name, id))
        }
    }

    private fun repository(vararg sources: Source) = TorrentRepository(
        TorrentRepository.SharedResources(MultiSourceScraper(OkHttpClient(), sources.toList())),
    )

    private suspend fun TorrentRepository.search(refresh: Boolean = false) =
        searchMovieTorrentsFlow("Film", 2024, "tt1234567", forceRefresh = refresh).toList()

    private fun hashes(results: List<SourceSearchResult>) =
        results.flatMap { it.torrents }.map { it.infoHash }.toSet()

    @Test
    fun onlyTheFailedSourceIsAskedAgain() = runBlocking {
        val good = Source("TPB")
        val flaky = Source("Solid") { throw IOException("down") }
        val repository = repository(good, flaky)

        assertEquals(setOf("TPB1", "TPB2"), hashes(repository.search()))
        flaky.answer = {}
        assertEquals(setOf("TPB1", "TPB2", "Solid1", "Solid2"), hashes(repository.search()))
        assertEquals(2, good.calls.get()) // IMDb and title, once each
        assertEquals(4, flaky.calls.get())

        repository.search() // complete now: nobody is asked
        assertEquals(2 to 4, good.calls.get() to flaky.calls.get())
        repository.search(refresh = true)
        assertEquals(4 to 6, good.calls.get() to flaky.calls.get())
    }

    @Test
    fun leavingEarlyKeepsWhatWasFound() = runBlocking {
        val fast = Source("TPB")
        val slow = Source("Solid") { awaitCancellation() }
        val repository = repository(fast, slow)
        repository.searchMovieTorrentsFlow("Film", 2024, null).first()
        delay(1_200) // the abandoned search stops after its 750 ms grace period
        slow.answer = {}
        val results = withTimeout(5_000) {
            repository.searchMovieTorrentsFlow("Film", 2024, null).toList()
        }
        assertEquals(setOf("TPB1", "Solid1"), hashes(results))
        assertEquals(1, fast.calls.get())
    }

    @Test
    fun combineTracksPendingSourcesWithoutLosingOrRepeatingRows() {
        fun ok(source: String, vararg ids: Int) =
            SourceSearchResult(source, ids.map { row(source, it) })
        val failed = SourceSearchResult("B", emptyList(), "Timed out")

        val first = CachedSearch.combine(
            null, listOf(ok("A", 1), ok("A", 2), ok("B", 1, 2), failed), mapOf("A" to 2, "B" to 2), 10,
        )!!
        assertEquals(setOf("B"), first.pending)

        val second = CachedSearch.combine(first, listOf(ok("B", 1), failed), mapOf("B" to 2), 99)!!
        assertEquals(setOf("B"), second.pending)
        assertEquals(4, second.outcomes.sumOf { it.torrents.size })
        assertEquals(10L, second.timestamp) // a retry does not extend the cache's life

        val done = CachedSearch.combine(second, listOf(ok("B", 1), ok("B", 3)), mapOf("B" to 2), 99)!!
        assertTrue(done.pending.isEmpty())
        assertNull(CachedSearch.combine(null, listOf(failed), mapOf("B" to 1), 10))
    }
}
