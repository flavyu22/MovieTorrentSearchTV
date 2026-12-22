package io.github.flavyu22.movietorrentsearchtv.tv

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.tv.TvContract.WatchNextPrograms
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import io.github.flavyu22.movietorrentsearchtv.BuildConfig
import io.github.flavyu22.movietorrentsearchtv.MainActivity
import io.github.flavyu22.movietorrentsearchtv.data.library.ContinueItem
import io.github.flavyu22.movietorrentsearchtv.data.library.ContinueWatching
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryRepository
import io.github.flavyu22.movietorrentsearchtv.data.metadata.TitleInfoRepository
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.UUID

/** One card of the "Watch Next" row. */
internal data class WatchNextCard(
    val movie: Movie,
    val episode: Pair<Int, Int>?,
    /** True for an episode that was not started yet. */
    val isNextEpisode: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val watchedAt: Long,
) {
    val id: String get() = movie.id.toString()
}

/** A card this app already has on the home screen. */
internal data class WatchNextRow(
    val rowId: Long,
    val cardId: String?,
    /** False once the viewer removed the card. */
    val visible: Boolean,
    val watchedAt: Long,
)

internal data class WatchNextPlan(
    val deletes: List<Long>,
    val updates: List<Pair<Long, WatchNextCard>>,
    val inserts: List<WatchNextCard>,
)

/** A card the viewer removed comes back only after that title is watched again. */
internal fun planWatchNext(cards: List<WatchNextCard>, rows: List<WatchNextRow>): WatchNextPlan {
    val wanted = cards.associateBy { it.id }
    val deletes = mutableListOf<Long>()
    val updates = mutableListOf<Pair<Long, WatchNextCard>>()
    val kept = HashSet<String>()
    for (row in rows) {
        val card = wanted[row.cardId]
        val removedThenWatched = card != null && !row.visible && card.watchedAt > row.watchedAt
        if (card == null || card.id in kept || removedThenWatched) {
            deletes += row.rowId
        } else {
            kept += card.id
            if (row.visible && card.watchedAt != row.watchedAt) updates += row.rowId to card
        }
    }
    return WatchNextPlan(deletes, updates, cards.filter { it.id !in kept })
}

/** Keeps the "Watch Next" row of the Android TV home screen in step with the library. */
@OptIn(FlowPreview::class)
object WatchNextPublisher {
    private const val TAG = "WatchNextPublisher"
    private const val MAX_CARDS = 5
    private const val MAX_CANDIDATES = 10
    private const val SETTLE_MS = 1_500L
    private const val SESSION_KEY = "logged_in_session"
    private const val ACTION_OPEN_TITLE = "io.github.flavyu22.movietorrentsearchtv.OPEN_TITLE"
    private const val EXTRA_CONTENT_ID = "content_id"
    private const val EXTRA_TOKEN = "token"

    fun start(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || BuildConfig.IS_BENCHMARK ||
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        ) return
        val library = LibraryRepository.get(context)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            combine(
                library.history,
                library.allProgress,
                signedIn(context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)),
            ) { history, progress, signedIn ->
                // The home screen is outside the profile lock: signing out empties the row.
                if (signedIn) ContinueWatching.items(history, progress).take(MAX_CANDIDATES) else emptyList()
            }
                .distinctUntilChanged()
                .debounce(SETTLE_MS)
                .collectLatest { items ->
                    val cards = items.mapNotNull { card(context, it) }.take(MAX_CARDS)
                    try {
                        sync(context, cards)
                    } catch (failure: RuntimeException) {
                        // Launchers without the TV provider, or one that refuses the app.
                        Log.w(TAG, "The home screen row cannot be updated", failure)
                    }
                }
        }
    }

    /** The title a card was made for, or null when [intent] is not from a card. */
    fun titleId(intent: Intent?): Long? = intent?.takeIf { it.action == ACTION_OPEN_TITLE }
        ?.getLongExtra(EXTRA_CONTENT_ID, 0L)
        ?.takeIf { it != 0L }

    /** True only for our own cards. Another app may open a title, but not start playback. */
    fun mayStartPlayback(context: Context, intent: Intent): Boolean =
        intent.getStringExtra(EXTRA_TOKEN) == token(context)

    private suspend fun card(context: Context, item: ContinueItem): WatchNextCard? {
        val episode = if (item.needsNextEpisode) {
            val watched = item.last.episode ?: return null
            TitleInfoRepository.get(context).info(item.movie)?.episodeAfter(watched) ?: return null
        } else {
            item.last.episode
        }
        return WatchNextCard(
            movie = item.movie,
            episode = episode,
            isNextEpisode = item.needsNextEpisode,
            positionMs = if (item.needsNextEpisode) 0L else item.last.positionMs,
            durationMs = if (item.needsNextEpisode) 0L else item.last.durationMs,
            watchedAt = item.last.updatedAt,
        )
    }

    private fun signedIn(preferences: SharedPreferences): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { source, key ->
            if (key == null || key == SESSION_KEY) trySend(source.getBoolean(SESSION_KEY, false))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(preferences.getBoolean(SESSION_KEY, false))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun sync(context: Context, cards: List<WatchNextCard>) {
        val resolver = context.contentResolver
        val plan = planWatchNext(cards, rows(context))
        plan.deletes.forEach { resolver.delete(rowUri(it), null, null) }
        plan.updates.forEach { (rowId, card) -> resolver.update(rowUri(rowId), values(context, card), null, null) }
        plan.inserts.forEach { resolver.insert(WatchNextPrograms.CONTENT_URI, values(context, it)) }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun rowUri(rowId: Long) = ContentUris.withAppendedId(WatchNextPrograms.CONTENT_URI, rowId)

    /** The provider returns only the rows of this app. */
    @RequiresApi(Build.VERSION_CODES.O)
    private fun rows(context: Context): List<WatchNextRow> = context.contentResolver.query(
        WatchNextPrograms.CONTENT_URI,
        arrayOf(
            WatchNextPrograms._ID,
            WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            WatchNextPrograms.COLUMN_BROWSABLE,
            WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
        ),
        null,
        null,
        null,
    )?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    WatchNextRow(
                        rowId = cursor.getLong(0),
                        cardId = cursor.getString(1),
                        visible = cursor.getInt(2) != 0,
                        watchedAt = cursor.getLong(3),
                    ),
                )
            }
        }
    }.orEmpty()

    @RequiresApi(Build.VERSION_CODES.O)
    private fun values(context: Context, card: WatchNextCard) = ContentValues().apply {
        put(
            WatchNextPrograms.COLUMN_TYPE,
            if (card.movie.isSeries) WatchNextPrograms.TYPE_TV_EPISODE else WatchNextPrograms.TYPE_MOVIE,
        )
        put(
            WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
            if (card.isNextEpisode) {
                WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
            } else {
                WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
            },
        )
        put(WatchNextPrograms.COLUMN_TITLE, card.movie.title)
        // Null clears the episode of an updated card.
        put(WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, card.episode?.first?.toString())
        put(WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, card.episode?.second?.toString())
        put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, card.id)
        put(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, card.watchedAt)
        put(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, card.positionMs.toProviderInt())
        put(WatchNextPrograms.COLUMN_DURATION_MILLIS, card.durationMs.toProviderInt())
        val poster = card.movie.largePosterPath ?: card.movie.mediumPosterPath ?: card.movie.posterPath
        // Launchers skip cards without artwork.
        put(
            WatchNextPrograms.COLUMN_POSTER_ART_URI,
            poster ?: "android.resource://${context.packageName}/drawable/tv_banner",
        )
        put(
            WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            if (poster != null) WatchNextPrograms.ASPECT_RATIO_2_3 else WatchNextPrograms.ASPECT_RATIO_16_9,
        )
        val open = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_TITLE)
            .putExtra(EXTRA_CONTENT_ID, card.movie.id)
            .putExtra(EXTRA_TOKEN, token(context))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        put(WatchNextPrograms.COLUMN_INTENT_URI, open.toUri(Intent.URI_INTENT_SCHEME))
    }

    /** Only this app and the system can read the cards, so the token tells them from other apps. */
    @Synchronized
    private fun token(context: Context): String {
        val preferences = context.getSharedPreferences("watch_next", Context.MODE_PRIVATE)
        return preferences.getString(EXTRA_TOKEN, null)
            ?: UUID.randomUUID().toString().also { preferences.edit { putString(EXTRA_TOKEN, it) } }
    }

    private fun Long.toProviderInt(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}
