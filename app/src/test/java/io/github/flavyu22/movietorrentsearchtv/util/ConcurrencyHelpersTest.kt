package io.github.flavyu22.movietorrentsearchtv.util

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class ConcurrencyHelpersTest {
    private val clock = AtomicLong(1_000)
    private fun scanner() = SharedScan<List<String>> { clock.incrementAndGet() }

    @Test
    fun simultaneousScansShareOneRun() = runBlocking {
        val scans = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val shared = scanner()
        val work: suspend () -> List<String> = { scans.incrementAndGet(); gate.await(); listOf("tv") }
        val first = async { shared.run(scan = work) }
        val second = async { shared.run(scan = work) }
        repeat(5) { yield() }
        gate.complete(Unit)
        assertEquals(listOf("tv"), first.await())
        assertEquals(listOf("tv"), second.await())
        assertEquals(1, scans.get())

        shared.run(scan = work) // a later manual scan really scans
        assertEquals(2, scans.get())
    }

    @Test
    fun cancelledScanIsNotShared() = runBlocking {
        val shared = scanner()
        val first = launch { shared.run { awaitCancellation() } }
        yield()
        val second = async { shared.run { listOf("tv") } }
        yield()
        first.cancelAndJoin()
        assertEquals(listOf("tv"), withTimeout(2_000) { second.await() })
    }

    @Test
    fun onlyRecentUsableResultsAreReused() = runBlocking {
        val shared = scanner()
        suspend fun recent(result: String) =
            shared.run(60_000, canReuse = { it.isNotEmpty() }) { listOf(result) }
        shared.run { emptyList() }
        assertEquals(listOf("a"), recent("a"))
        assertEquals(listOf("a"), recent("b"))
        clock.addAndGet(60_001)
        assertEquals(listOf("c"), recent("c"))
    }

    @Test
    fun earlyResultIsReportedOnlyWhenTheOtherIsLate() = runBlocking {
        val early = mutableListOf<Pair<String, Boolean>>()
        suspend fun load(first: CompletableDeferred<String>, second: CompletableDeferred<String>) =
            awaitBothWithEarlyResult(first, second, 50, 50) { value, isFirst ->
                early += value to isFirst
                first.complete("tmdb")
                second.complete("yts")
            }
        assertEquals("a" to "b", load(CompletableDeferred("a"), CompletableDeferred("b")))
        assertEquals(emptyList<Any>(), early)

        assertEquals("tmdb" to "y", load(CompletableDeferred(), CompletableDeferred("y")))
        assertEquals(listOf("y" to false), early)
    }
}
