package io.github.flavyu22.movietorrentsearchtv.util

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs one expensive scan at a time. A caller that arrives while a scan is running waits for
 * it and takes its result instead of starting another. If the running caller is cancelled,
 * the next one scans for itself.
 */
internal class SharedScan<T>(private val nowMs: () -> Long) {
    private val mutex = Mutex()
    private var last: Pair<Long, T>? = null

    /** A finished result up to [maxAgeMs] old is reused if [canReuse] accepts it. */
    suspend fun run(
        maxAgeMs: Long = 0L,
        canReuse: (T) -> Boolean = { true },
        scan: suspend () -> T,
    ): T {
        val requestedAt = nowMs()
        return mutex.withLock {
            last?.let { (finishedAt, result) ->
                val finishedWhileWaiting = finishedAt >= requestedAt
                if (finishedWhileWaiting || (finishedAt > requestedAt - maxAgeMs && canReuse(result))) {
                    return@withLock result
                }
            }
            scan().also { last = nowMs() to it }
        }
    }
}
