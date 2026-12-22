package io.github.flavyu22.movietorrentsearchtv.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** Time since the last start of the device. Unlike the date, the user cannot change it. */
data class UptimeClock(val elapsedMs: Long, val bootCount: Int) {
    companion object {
        fun now(context: Context) = UptimeClock(
            elapsedMs = SystemClock.elapsedRealtime(),
            bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
        )
    }
}

/** The wait after wrong PINs. A restart begins the wait again, so it cannot shorten it. */
internal data class PinLockout(val startedAt: UptimeClock, val durationMs: Long) {
    fun remainingMs(now: UptimeClock): Long {
        val sameBoot = now.bootCount == startedAt.bootCount && now.elapsedMs >= startedAt.elapsedMs
        val waited = if (sameBoot) now.elapsedMs - startedAt.elapsedMs else now.elapsedMs
        return (durationMs - waited).coerceAtLeast(0L)
    }
}
