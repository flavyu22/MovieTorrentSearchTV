package io.github.flavyu22.movietorrentsearchtv.data.scraper

import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tries [fetchers] in order and returns the first success.
 *
 * The next mirror starts as soon as one fails, or when none answered for [hedgeDelayMs]; the
 * earlier ones keep running and may still win. A healthy first mirror therefore costs one
 * request, while a slow or dead one cannot consume the caller's entire shared timeout.
 */
internal suspend fun <T> firstSuccessfulMirror(
    fetchers: List<suspend () -> T>,
    hedgeDelayMs: Long = MIRROR_HEDGE_DELAY_MS,
): T = coroutineScope {
    require(fetchers.isNotEmpty()) { "No mirrors configured" }
    val waiting = fetchers.iterator()
    val pending = mutableListOf<Deferred<Result<T>>>()
    fun startNext() {
        val fetch = waiting.next()
        pending += async {
            try {
                Result.success(fetch())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure<T>(failure)
            }
        }
    }
    suspend fun awaitAny(): Pair<Deferred<Result<T>>, Result<T>> = select {
        pending.forEach { candidate -> candidate.onAwait { candidate to it } }
    }

    var lastFailure: Throwable? = null
    try {
        startNext()
        while (pending.isNotEmpty()) {
            val finished = if (waiting.hasNext()) {
                withTimeoutOrNull(hedgeDelayMs) { awaitAny() }
            } else {
                awaitAny()
            }
            if (finished == null) {
                startNext()
                continue
            }
            val (completed, outcome) = finished
            pending.remove(completed)
            if (outcome.isSuccess) return@coroutineScope outcome.getOrThrow()
            lastFailure = outcome.exceptionOrNull()
            if (waiting.hasNext()) startNext()
        }
        throw IOException("All mirrors failed", lastFailure)
    } finally {
        pending.forEach { it.cancel() }
    }
}

/** Mirrors of one service; the one that answered last is asked first next time. */
internal class MirrorPool(
    private val mirrors: List<String>,
    private val hedgeDelayMs: Long = MIRROR_HEDGE_DELAY_MS,
) {
    @Volatile
    private var preferred: String? = null

    suspend fun <T> fetch(request: suspend (baseUrl: String) -> T): T {
        val first = preferred
        val ordered = if (first == null) mirrors else listOf(first) + (mirrors - first)
        return firstSuccessfulMirror(
            ordered.map { mirror ->
                suspend { request(mirror).also { preferred = mirror } }
            },
            hedgeDelayMs,
        )
    }
}

/** Shared by the catalogue and the torrent search, so either one's finding helps both. */
internal val ytsMirrorPool = MirrorPool(RemoteHosts.ytsMirrorBaseUrls)

/** A healthy YTS host answers in about 0.6 s; a cold start on a TV can take over 1.5 s. */
private const val MIRROR_HEDGE_DELAY_MS = 2_000L
