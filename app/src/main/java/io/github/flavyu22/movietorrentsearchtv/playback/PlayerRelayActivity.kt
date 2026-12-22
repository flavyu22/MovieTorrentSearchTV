package io.github.flavyu22.movietorrentsearchtv.playback

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryRepository
import io.github.flavyu22.movietorrentsearchtv.data.library.PlaybackProgress
import io.github.flavyu22.movietorrentsearchtv.model.Translations
import kotlinx.coroutines.launch

/**
 * Starts the external player and waits, invisible, for the position it reports.
 *
 * It lives in a task of its own because the app closes itself two minutes into the playback.
 * If Android ends the process meanwhile, it recreates this activity to deliver the result.
 */
class PlayerRelayActivity : ComponentActivity() {
    private val player = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result -> saveAndFinish(result.data) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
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
            finish()
        }
    }

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_START_MS = "start_ms"
        private const val EXTRA_CONTENT_ID = "content_id"
        private const val EXTRA_ITEM_KEY = "item_key"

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
