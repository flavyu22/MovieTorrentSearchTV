package io.github.flavyu22.movietorrentsearchtv.util

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits for both results, but calls [onEarly] with the one that is ready when the other is
 * still missing after a grace period. Within the grace period nothing is reported, so two
 * healthy sources are still shown together, in their usual order.
 */
internal suspend fun <T> awaitBothWithEarlyResult(
    first: Deferred<T>,
    second: Deferred<T>,
    graceAfterFirstMs: Long,
    graceAfterSecondMs: Long,
    onEarly: suspend (value: T, isFirst: Boolean) -> Unit,
): Pair<T, T> {
    val (early, isFirst) = select {
        first.onAwait { it to true }
        second.onAwait { it to false }
    }
    val late = if (isFirst) second else first
    val grace = if (isFirst) graceAfterFirstMs else graceAfterSecondMs
    withTimeoutOrNull(grace) { late.join() }
    if (!late.isCompleted) onEarly(early, isFirst)
    return first.await() to second.await()
}
