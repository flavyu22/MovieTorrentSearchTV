package io.github.flavyu22.movietorrentsearchtv.playback

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryRepository
import io.github.flavyu22.movietorrentsearchtv.data.library.PlaybackProgress
import io.github.flavyu22.movietorrentsearchtv.model.Translations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Starts the external player and waits, invisible, for the position it reports.
 *
 * It lives in a task of its own because the app closes itself two minutes into the playback.
 * If Android ends the process meanwhile, it recreates this activity to deliver the result.
 *
 * Android delivers the result only once this activity is in front again. That does not happen by
 * itself after a player closed from its picture-in-picture window: see [collectLateReport].
 */
class PlayerRelayActivity : ComponentActivity() {
    private val player = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        answered = true
        saveAndFinish(result.data)
    }
    private var answered = false

    /** True once the player has covered this activity. */
    private var playerShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            playerShown = true
            return
        }
        val url = intent.getStringExtra(EXTRA_URL)
        val language = getSharedPreferences("app_prefs", MODE_PRIVATE).getString("app_language", null)
        val launched = url != null && PlaybackIntentHelper.launchPlayer(
            activity = this,
            streamUrl = url,
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            startMs = intent.getLongExtra(EXTRA_START_MS, 0L),
            strings = Translations[language] ?: Translations.getValue("EN"),
            launch = player::launch,
        )
        if (!launched) finish()
    }

    override fun onStop() {
        super.onStop()
        playerShown = true
    }

    /** In front without a result: the player still runs in its small window, so step aside. */
    override fun onPostResume() {
        super.onPostResume()
        if (!playerShown || answered || isFinishing) return
        if (collecting == null) moveTaskToBack(true) else reportCollected()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) reportCollected()
    }

    private fun saveAndFinish(data: Intent?) {
        val contentId = intent.getLongExtra(EXTRA_CONTENT_ID, 0L)
        val itemKey = intent.getStringExtra(EXTRA_ITEM_KEY)
        @Suppress("DEPRECATION") // The type differs from one player to another.
        val report = runCatching {
            PlayerProtocol.parseReport { key -> data?.extras?.get(key) }
        }.getOrNull()
        if (contentId == 0L || itemKey == null || report == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            runCatching {
                LibraryRepository.get(this@PlayerRelayActivity)
                    .recordStop(contentId, itemKey, report.positionMs, report.durationMs)
            }
            reportCollected()
            finish()
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_START_MS = "start_ms"
        private const val EXTRA_CONTENT_ID = "content_id"
        private const val EXTRA_ITEM_KEY = "item_key"

        private const val COLLECT_TIMEOUT_MS = 2_000L

        // Showing the app again restarts it, which must not ask the same relay once more.
        private const val COLLECT_PAUSE_MS = 3_000L

        // Main thread only.
        private var collecting: CompletableDeferred<Unit>? = null
        private var appTask: ActivityManager.AppTask? = null
        private var collectedAtMs = -COLLECT_PAUSE_MS

        /** Shows the app again; when the relay just closes, Android goes to the home screen. */
        private fun reportCollected() {
            val done = collecting ?: return
            collecting = null
            collectedAtMs = SystemClock.elapsedRealtime()
            runCatching { appTask?.moveToFront() }
            appTask = null
            done.complete(Unit)
        }

        /**
         * Brings a relay whose player is gone to the front for a moment, so that it receives and
         * saves the position. Returns when that is done; at once when no relay is waiting.
         */
        suspend fun collectLateReport(context: Context) {
            val running = collecting ?: run {
                if (SystemClock.elapsedRealtime() - collectedAtMs < COLLECT_PAUSE_MS) return
                val task = waitingTask(context) ?: return
                CompletableDeferred<Unit>().also {
                    collecting = it
                    appTask = tasks(context).firstOrNull { own -> !own.isRelay(context) }
                    if (runCatching { task.moveToFront() }.isFailure) reportCollected()
                }
            }
            withTimeoutOrNull(COLLECT_TIMEOUT_MS) { running.await() }
            if (collecting === running) reportCollected()
        }

        /** The relay's task, unless a player is still open on top of it. */
        private fun waitingTask(context: Context): ActivityManager.AppTask? =
            tasks(context).firstOrNull {
                it.isRelay(context) && it.taskInfo?.topActivity == relayName(context)
            }

        private fun tasks(context: Context): List<ActivityManager.AppTask> = runCatching {
            context.getSystemService(ActivityManager::class.java).appTasks
        }.getOrNull().orEmpty()

        private fun ActivityManager.AppTask.isRelay(context: Context): Boolean =
            runCatching { taskInfo?.baseIntent?.component }.getOrNull() == relayName(context)

        private fun relayName(context: Context) =
            ComponentName(context, PlayerRelayActivity::class.java)

        /** [progress] names what is played; null when it is not a title of the catalogue. */
        fun start(
            context: Context,
            streamUrl: String,
            title: String,
            startMs: Long = 0L,
            progress: PlaybackProgress? = null,
        ) {
            context.startActivity(
                Intent(context, PlayerRelayActivity::class.java)
                    .putExtra(EXTRA_URL, streamUrl)
                    .putExtra(EXTRA_TITLE, title)
                    .putExtra(EXTRA_START_MS, startMs)
                    .putExtra(EXTRA_CONTENT_ID, progress?.contentId ?: 0L)
                    .putExtra(EXTRA_ITEM_KEY, progress?.itemKey)
                    // One playback at a time: a player left open is replaced, not stacked.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
    }
}
