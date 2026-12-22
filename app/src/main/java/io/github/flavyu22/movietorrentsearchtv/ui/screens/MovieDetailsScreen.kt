package io.github.flavyu22.movietorrentsearchtv.ui.screens

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.material.icons.filled.Check
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import io.github.flavyu22.movietorrentsearchtv.model.*
import io.github.flavyu22.movietorrentsearchtv.data.library.PlaybackProgress
import io.github.flavyu22.movietorrentsearchtv.playback.PlaybackIntentHelper
import io.github.flavyu22.movietorrentsearchtv.playback.PlaybackResult
import io.github.flavyu22.movietorrentsearchtv.playback.PlayerRelayActivity
import io.github.flavyu22.movietorrentsearchtv.playback.TorrentVideoFile
import io.github.flavyu22.movietorrentsearchtv.playback.TorrserverPlaybackManager
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverCredentials
import io.github.flavyu22.movietorrentsearchtv.ui.components.EpisodePickerDialog
import io.github.flavyu22.movietorrentsearchtv.ui.components.DescriptionDialog
import io.github.flavyu22.movietorrentsearchtv.ui.components.HorizontalSelectionMenu
import io.github.flavyu22.movietorrentsearchtv.ui.components.formatPosition
import io.github.flavyu22.movietorrentsearchtv.data.library.ContinueWatching
import io.github.flavyu22.movietorrentsearchtv.ui.components.NetflixHeaderButton
import io.github.flavyu22.movietorrentsearchtv.ui.components.PlaybackFailureDialog
import io.github.flavyu22.movietorrentsearchtv.ui.components.QualityBadge
import io.github.flavyu22.movietorrentsearchtv.ui.components.ResumeDialog
import io.github.flavyu22.movietorrentsearchtv.ui.components.TorrserverProcessingBanner
import io.github.flavyu22.movietorrentsearchtv.ui.components.validatedPosterUrl
import io.github.flavyu22.movietorrentsearchtv.ui.theme.AlmostBlack
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SoftBlue
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Outline
import io.github.flavyu22.movietorrentsearchtv.ui.theme.PeerAmber
import io.github.flavyu22.movietorrentsearchtv.ui.theme.RatingGold
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SeedGreen
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface1
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface2
import io.github.flavyu22.movietorrentsearchtv.ui.theme.TextPrimary
import io.github.flavyu22.movietorrentsearchtv.viewmodel.AggregatedTorrentViewModel
import io.github.flavyu22.movietorrentsearchtv.viewmodel.MovieViewModel
import io.github.flavyu22.movietorrentsearchtv.viewmodel.SeasonFilter
import io.github.flavyu22.movietorrentsearchtv.viewmodel.SeasonGrouping
import io.github.flavyu22.movietorrentsearchtv.viewmodel.SeasonListEntry
import kotlinx.coroutines.Job

// Hero poster decode bounds. The detail pane renders at most 200dp of artwork, so these
// only need to bracket the density range a TV panel can realistically report: the lower
// bound avoids decoding a visibly blocky poster on very low-density sets, the upper
// bound stops a high-density panel from pulling a multi-megabyte bitmap for a 232dp
// column. A low-RAM device additionally scales the result down.
private const val MIN_POSTER_DECODE_PX = 240
private const val MAX_POSTER_DECODE_PX = 512
private const val LOW_RAM_POSTER_SCALE = 0.75f

/**
 * How many consecutive frames the Details screen retries `requestFocus()` on the first
 * torrent row before giving up.
 *
 * A [androidx.compose.ui.focus.FocusRequester] bound to an item that the LazyColumn has
 * not composed yet throws on `requestFocus()`, and composition of item 0 can land a frame
 * or two after the list itself. Retrying for a bounded number of frames covers that window
 * without an unbounded loop that would keep spinning if the row genuinely never appears.
 */
private const val FOCUS_REQUEST_ATTEMPTS = 10

// ─────────────────────────────────────────────────────────────────────────────
// MOVIE DETAILS SCREEN - ULTRA-PRO OPTIMIZED VERSION
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Release names often lead with the indexer's own advert ("www.UIndex.org  -  ",
 * "[BEST-TORRENTY.INFO] "). Strip it for display only; the original title is still what is
 * matched, sorted and handed to the player.
 */
private val SITE_PREFIX = Regex(
    """^\s*(?:\[[^\]]*\.(?:org|com|net|info|to|me|cc|ws|io|tv|xyz|se|ru|pl)\]|(?:www\.)?[\w-]+\.(?:org|com|net|info|to|me|cc|ws|io|tv|xyz|se|ru|pl)\s*[-–|:])\s*""",
    RegexOption.IGNORE_CASE,
)

private fun displayReleaseTitle(title: String): String =
    title.replace(SITE_PREFIX, "").ifBlank { title }

/** Rating rendering shared by the identity panel. */
private fun formatRating(rating: Double): String =
    String.format(Locale.US, "%.1f", rating)

/**
 * Calendar day of an upload timestamp, formatted for a 10-foot UI: a short numeric date
 * (`2024-03-07`) instead of a locale-formatted long date, because the row already has to fit
 * several chips on one line and a word like "March" would overflow it.
 *
 * [SimpleDateFormat] is expensive to construct and not thread-safe, so one instance per thread
 * is created lazily and reused for every visible row.
 */
private val UploadDayFormat: ThreadLocal<SimpleDateFormat> = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
}

/** Returns a short upload day, or `null` when the timestamp is missing or unparseable. */
private fun formatUploadDay(millis: Long): String? {
    if (millis <= 0L) return null
    return runCatching { UploadDayFormat.get()!!.format(Date(millis)) }.getOrNull()
}

private data class PlayRequest(
    val link: String,
    val title: String,
    /** The episode chosen from the list, or the file being continued. */
    val file: TorrentVideoFile? = null,
    /** Null until it is known where to start. */
    val startMs: Long? = null,
    /** The saved progress being continued; see [PlaybackProgress.itemKey]. */
    val itemKey: String? = null,
)

private data class PendingPlayback(val request: PlayRequest, val result: PlaybackResult)

private data class ResumeOffer(val request: PlayRequest, val positionMs: Long)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MovieDetailsScreen(
    movie: Movie,
    viewModel: MovieViewModel,
    langCode: String,
    onBack: () -> Unit,
    onTriggerPlayback: () -> Unit,
    onOpenBrowser: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val aggregatedViewModel: AggregatedTorrentViewModel = viewModel()
    val s = remember(langCode) { Translations[langCode] ?: Translations["EN"]!! }
    val favoriteMovieIds by viewModel.favoriteMovieIds.collectAsStateWithLifecycle()
    val isFavorite = movie.id in favoriteMovieIds

    // ── State ────────────────────────────────────────────────────────────────
    var isProcessingTorrserver by remember { mutableStateOf(value = false) }
    // A torrent that did not start: its episodes to choose from, or why it failed.
    var pendingPlayback by remember(movie.id) { mutableStateOf<PendingPlayback?>(null) }
    var resumeOffer by remember(movie.id) { mutableStateOf<ResumeOffer?>(null) }
    val progress by remember(viewModel, movie.id) { viewModel.playbackProgress(movie.id) }
        .collectAsStateWithLifecycle(emptyList())
    val currentProgress by rememberUpdatedState(progress)
    val info by produceState<TitleInfo?>(null, movie.id, langCode) { value = viewModel.titleInfo(movie) }
    val currentSeason = remember(progress, info) { ContinueWatching.currentSeason(progress, info) }
    var showDescription by remember(movie.id) { mutableStateOf(value = false) }
    var playbackJob by remember(movie.id) { mutableStateOf<Job?>(null) }
    var playbackGeneration by remember(movie.id) { mutableIntStateOf(0) }
    val firstFocus = remember(movie.id) { FocusRequester() }
    val backFocus = remember(movie.id) { FocusRequester() }
    val retryFocus = remember(movie.id) { FocusRequester() }
    val actionErrorFocus = remember(movie.id) { FocusRequester() }
    // True while the first torrent row still owes this screen an initial focus request.
    // Cleared only once `requestFocus()` actually succeeded, so a failed attempt (the row was
    // not composed yet) is retried instead of being consumed.
    var pendingFirstRowFocus by remember(movie.id) { mutableStateOf(value = true) }
    // Set by the first key press. Until then every result emission re-pins focus to the
    // first row: sources keep streaming in after the first focus, and re-sorting used to
    // push the focused row (and the scroll position) into the middle of the list.
    var userNavigated by remember(movie.id) { mutableStateOf(value = false) }
    // The list opens on the season being watched, and stays there once the user moves:
    // replacing the rows would take the focus away.
    var openingSeason by remember(movie.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(currentSeason) { if (!userNavigated) openingSeason = currentSeason }
    val isWindowFocused = LocalWindowInfo.current.isWindowFocused
    var externalActionError by remember(movie.id) { mutableStateOf<String?>(null) }

    // ── Multi-source state ────────────────────────────────────────────────────
    val aggUiState by aggregatedViewModel.uiState.collectAsStateWithLifecycle()
    val unifiedTorrents = aggUiState.torrents
    val isMultiSourceLoading = aggUiState.isLoading
    val qualities = aggUiState.availableQualities
    val selectedQualityFilter = aggUiState.currentQuality
    val languageFilterEnabled by aggregatedViewModel.torrentLanguageFilterEnabled
        .collectAsStateWithLifecycle()

    val listState = rememberLazyListState()

    /**
     * Static, low-RAM-conscious hero sizing.
     *
     * An earlier revision animated the poster's width/height on scroll and mounted it
     * conditionally. On a constrained TV that was actively harmful: the conditional
     * mount destroyed and recreated the AsyncImage (a fresh RGB_565 decode of the
     * artwork on every collapse/expand) and the animated values recomposed the poster
     * subtree on every animation frame. The reclaimed height is instead obtained once,
     * statically, by showing less information above the list.
     */

    // ── Torrserver ────────────────────────────────────────────────────────────
    val torrserverAddress by viewModel.torrserverAddress.collectAsStateWithLifecycle()
    val torrserverBaseUrl = remember(torrserverAddress) { torrserverAddress.trimEnd('/') }
    val playbackManager = remember(torrserverBaseUrl) {
        if (torrserverBaseUrl.isEmpty()) null
        else TorrserverPlaybackManager(
            baseUrl = torrserverBaseUrl,
            authorization = TorrserverCredentials.load(context, torrserverBaseUrl).authorization(),
        )
    }

    // ── ImageRequest poster (Ultra-Optimized) ─────────────────────────────────
    val isLowRamDevice = remember(context) {
        val manager = context.getSystemService(ActivityManager::class.java)
        (manager?.isLowRamDevice == true) || ((manager?.memoryClass ?: 256) <= 128)
    }
    // Decode size follows the rendered poster in the left detail pane. The pane is
    // 232dp wide with 16dp of padding on each side, so exactly 200dp of artwork is
    // displayed. Decoding a fixed 512x768 regardless of the panel wasted heap on every
    // TV whose density is lower than the ~640dpi this constant was tuned for (a 320dpi
    // set only ever needs ~400px, i.e. ~0.9 MB instead of ~1.5 MB per poster), while a
    // denser panel is capped so a poster can never balloon the heap.
    val density = LocalDensity.current.density
    val detailPosterWidthPx = remember(density, isLowRamDevice) {
        val paneArtworkDp = 200f
        val derived = (paneArtworkDp * density).roundToInt()
            .coerceIn(MIN_POSTER_DECODE_PX, MAX_POSTER_DECODE_PX)
        if (isLowRamDevice) (derived * LOW_RAM_POSTER_SCALE).roundToInt() else derived
    }
    // Posters are authored 2:3, so the height follows from the width in one multiply.
    val detailPosterHeightPx = remember(detailPosterWidthPx) {
        (detailPosterWidthPx * 3) / 2
    }
    // The pane used to request only the large tier. The YTS image host regularly answers
    // HTTP 522 for `large-cover.jpg` — after ~20 s — while `medium-cover.jpg` of the same
    // film loads fine, so the poster area stayed empty although the grid had just shown
    // the film's artwork (measured on a real TV).
    //
    // The poster is now drawn in two steps. The base image walks the tiers the grid
    // already downloaded (medium first, so it is normally an instant cache hit) and steps
    // to the next one on error. The large tier is only a sharper overlay on top: when it
    // loads it covers the base, and when it fails or stalls nothing is lost. Low-RAM
    // devices skip the overlay so only one poster bitmap is ever alive.
    val largePoster = remember(movie.id, movie.largePosterPath) {
        validatedPosterUrl(movie.largePosterPath)
    }
    val posterCandidates = remember(
        movie.id,
        largePoster,
        movie.mediumPosterPath,
        movie.posterPath,
    ) {
        listOfNotNull(
            validatedPosterUrl(movie.mediumPosterPath),
            validatedPosterUrl(movie.posterPath),
            largePoster,
        ).distinct()
    }
    var posterCandidateIndex by remember(posterCandidates) { mutableIntStateOf(0) }
    var sharpPosterFailed by remember(largePoster) { mutableStateOf(value = false) }
    val sharpPosterRequest = remember(
        largePoster,
        posterCandidates,
        isLowRamDevice,
        detailPosterWidthPx,
        detailPosterHeightPx,
    ) {
        largePoster
            ?.takeIf { !isLowRamDevice && it != posterCandidates.firstOrNull() }
            ?.let { url ->
                ImageRequest.Builder(context)
                    .data(url)
                    .size(detailPosterWidthPx, detailPosterHeightPx)
                    .crossfade(true)
                    .build()
            }
    }
    val posterRequest = remember(
        posterCandidates,
        posterCandidateIndex,
        detailPosterWidthPx,
        detailPosterHeightPx,
    ) {
        ImageRequest.Builder(context)
            .data(posterCandidates.getOrNull(posterCandidateIndex))
            .size(detailPosterWidthPx, detailPosterHeightPx)
            // A crossfade keeps the previous and the incoming bitmap alive at the same
            // time. For the single largest image on the screen that doubles peak heap for
            // a purely cosmetic transition, so it stays off for constrained devices and
            // the poster simply appears when it is ready.
            .crossfade(!isLowRamDevice)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .build()
    }

    // ── Playback Logic (Stabilized) ───────────────────────────────────────────
    val playInOtherApp = remember(movie.id, onTriggerPlayback, s) {
        { link: String, title: String ->
            viewModel.addToHistory(movie)
            onTriggerPlayback()
            PlaybackIntentHelper.playFallback(
                context,
                link,
                title,
                isMagnet = link.startsWith("magnet:", ignoreCase = true),
                strings = s,
            )
        }
    }
    val playTorrent = remember(playbackManager, movie.id, playInOtherApp) {
        { request: PlayRequest ->
            val (link, title, file, startMs) = request
            playbackGeneration += 1
            val generation = playbackGeneration
            playbackJob?.cancel()
            isProcessingTorrserver = false
            pendingPlayback = null
            resumeOffer = null

            if (playbackManager == null) {
                playInOtherApp(link, title)
            } else {
                isProcessingTorrserver = true
                playbackJob = scope.launch {
                    try {
                        val result = playbackManager.resolveStream(
                            link = link,
                            title = title,
                            isSeries = movie.isSeries,
                            fileId = file?.id,
                        )
                        if (generation != playbackGeneration) return@launch
                        // Asked only once the file is known: a torrent can turn out to be a pack,
                        // and then the position belongs to whichever episode gets chosen.
                        val itemKey = when {
                            request.itemKey != null -> request.itemKey
                            file != null -> PlaybackProgress.itemKey(file, isSeries = true)
                            result is PlaybackResult.Stream ->
                                PlaybackProgress.itemKey(title, movie.isSeries)
                                    ?: PlaybackProgress.itemKey(result.file, movie.isSeries)
                            else -> null
                        }
                        val resumeMs = itemKey?.let { key ->
                            currentProgress.firstOrNull { it.itemKey == key }?.resumePositionMs
                        }
                        if (result is PlaybackResult.Stream && startMs == null && resumeMs != null) {
                            resumeOffer = ResumeOffer(request, resumeMs)
                        } else if (result is PlaybackResult.Stream && itemKey != null) {
                            val started = PlaybackProgress(
                                contentId = movie.id,
                                itemKey = itemKey,
                                infoHash = result.infoHash,
                                fileId = result.file.id,
                                fileName = result.file.name,
                                positionMs = 0L,
                                durationMs = 0L,
                                finished = false,
                                updatedAt = 0L,
                            )
                            viewModel.addToHistory(movie)
                            viewModel.recordPlaybackStart(started, startMs ?: 0L)
                            onTriggerPlayback()
                            // A continued film keeps its own name, not the one of the file.
                            val playerTitle = if (request.itemKey == "") title else result.title
                            PlayerRelayActivity.start(
                                context, result.url, playerTitle, startMs ?: 0L, started,
                            )
                        } else {
                            pendingPlayback = PendingPlayback(request, result)
                        }
                    } finally {
                        if (generation == playbackGeneration) isProcessingTorrserver = false
                    }
                }
            }
        }
    }
    val onAddMagnetAndPlayStable = remember(playTorrent) {
        { link: String, title: String -> playTorrent(PlayRequest(link, title)) }
    }

    // The torrent and file last played, from the saved position.
    val resumable = remember(progress) { ContinueWatching.resumable(progress) }
    val continueWatching = remember(playTorrent, resumable) {
        resumable?.let { last ->
            {
                playTorrent(
                    PlayRequest(
                        link = "magnet:?xt=urn:btih:${last.infoHash}",
                        title = movie.title.orEmpty(),
                        file = TorrentVideoFile(last.fileId, last.fileName, 0L),
                        startMs = last.resumePositionMs,
                        itemKey = last.itemKey,
                    ),
                )
            }
        }
    }
    LaunchedEffect(continueWatching) {
        // Without a TorrServer it would open another app, which nobody asked for.
        if (continueWatching != null && playbackManager != null && viewModel.consumeResume(movie.id)) {
            continueWatching()
        }
    }

    if (showDescription) {
        DescriptionDialog(
            title = movie.title.orEmpty(),
            text = info?.overview.orEmpty(),
            s = s,
            onDismiss = { showDescription = false },
        )
    }

    resumeOffer?.let { offer ->
        ResumeDialog(
            positionMs = offer.positionMs,
            s = s,
            onResume = { playTorrent(offer.request.copy(startMs = offer.positionMs)) },
            onStartOver = { playTorrent(offer.request.copy(startMs = 0L)) },
            onDismiss = { resumeOffer = null },
        )
    }

    pendingPlayback?.let { pending ->
        when (val result = pending.result) {
            is PlaybackResult.ChooseFile -> EpisodePickerDialog(
                files = result.files,
                s = s,
                progress = progress,
                episodeNames = { season -> viewModel.episodeNames(movie, season) },
                onSelect = { file -> playTorrent(pending.request.copy(file = file)) },
                onDismiss = { pendingPlayback = null },
            )
            is PlaybackResult.Failed -> PlaybackFailureDialog(
                reason = result.reason,
                s = s,
                onRetry = { playTorrent(pending.request) },
                onOpenElsewhere = {
                    pendingPlayback = null
                    playInOtherApp(pending.request.link, pending.request.title)
                },
                onDismiss = { pendingPlayback = null },
            )
            is PlaybackResult.Stream -> Unit
        }
    }

    // ── Effects ──────────────────────────────────────────────────────────────
    LaunchedEffect(movie.id) {
        aggregatedViewModel.searchMovies(movie)
    }

    DisposableEffect(movie.id) {
        onDispose {
            playbackJob?.cancel()
            viewModel.requestResume(null)
        }
    }

    // ── Focus arbitration ─────────────────────────────────────────────────────
    // Three effects used to compete for the initial focus: the movie.id one parked
    // it on the Back button while loading, the torrents one asked for the first row,
    // and the empty-state one asked for Retry/Back. All of them resume on a frame
    // callback, so when a search resolved fast (or was still cached from a previous
    // visit) two of them ran in the same frame and the winner was arbitrary. That is
    // why focus sometimes landed on the Back button instead of the first torrent.
    //
    // One effect now owns the decision: the first row always wins whenever there are
    // rows, and Retry/Back are only fallbacks for the states that have no row to
    // focus. `firstFocus.requestFocus()` throws while the LazyColumn has not composed
    // its first item yet, so the request is retried across a few frames instead of
    // being swallowed by a try/catch that left the flag already consumed.
    LaunchedEffect(
        movie.id,
        pendingFirstRowFocus,
        unifiedTorrents,
        isMultiSourceLoading,
        aggUiState.isEmptyResult,
        aggUiState.sourceErrors,
        aggUiState.totalResultsCount,
        openingSeason,
        isWindowFocused,
    ) {
        // Opened from the home screen, the results may be ready before the window is.
        // Android would then give the focus to the first button instead.
        if (!isWindowFocused) return@LaunchedEffect
        if (unifiedTorrents.isNotEmpty()) {
            // Results are on screen, so the first row is the only correct landing spot,
            // even while other sources are still streaming in.
            if (!pendingFirstRowFocus && userNavigated) return@LaunchedEffect
            listState.scrollToItem(0)
            repeat(FOCUS_REQUEST_ATTEMPTS) {
                if (runCatching { firstFocus.requestFocus() }.isSuccess) {
                    pendingFirstRowFocus = false
                    return@LaunchedEffect
                }
                withFrameNanos { }
            }
            return@LaunchedEffect
        }

        if (isMultiSourceLoading) {
            // Nothing to focus but the chrome while the sources answer. Keep the Back
            // button reachable so the D-pad is not dead; the row branch above takes
            // over as soon as rows exist.
            runCatching { backFocus.requestFocus() }
            return@LaunchedEffect
        }

        withFrameNanos { }
        // `totalResultsCount > 0` means the sources did answer and the active filters hid
        // every row. That renders the filter-reset state, whose only button carries
        // `retryFocus`, so it must be selected here too. Falling through to the `else`
        // parked focus on the back button while the screen showed the filter-reset state.
        val filtersHidEverything = aggUiState.totalResultsCount > 0
        if (filtersHidEverything || aggUiState.sourceErrors.isNotEmpty() || aggUiState.isEmptyResult) {
            runCatching { retryFocus.requestFocus() }
        } else {
            runCatching { backFocus.requestFocus() }
        }
    }

    externalActionError?.let { message ->
        LaunchedEffect(message) {
            withFrameNanos { }
            runCatching { actionErrorFocus.requestFocus() }
        }
        AlertDialog(
            onDismissRequest = { externalActionError = null },
            title = { Text(s.actionUnavailableTitle) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = { externalActionError = null },
                    modifier = Modifier.focusRequester(actionErrorFocus),
                ) {
                    Text(s.back)
                }
            },
        )
    }

    // ── UI UI UI ─────────────────────────────────────────────────────────────
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AlmostBlack)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) userNavigated = true
                false
            },
    ) {
        
        Column(modifier = Modifier.fillMaxSize()) {
            DetailsTopBar(
                s = s,
                // Film identity now lives in the bar itself, centred between the two nav
                // buttons, so the results list can start higher on a 540dp TV.
                // Title only: the year moved to the fact row in the side pane, where it
                // sits next to the rating instead of reading as part of the name.
                title = movie.title.orEmpty(),
                backFocus = backFocus,
                onBack = onBack,
                onRefresh = {
                    // Re-arm the first-row focus so Refresh lands on the first torrent
                    // again instead of leaving focus wherever the user had walked to.
                    pendingFirstRowFocus = true
                    aggregatedViewModel.searchMovies(movie, forceRefresh = true)
                },
            )

            // Premium two-pane detail layout (Netflix style): a tall panel anchored on the
            // left with the film metadata and action buttons stacked at the top and the
            // poster anchored at the bottom, and the magnet list taking the whole right
            // side of the screen. The list now shares the row with the artwork instead of
            // starting below it, so it keeps full height and 6+ rows are visible without
            // scrolling on a 540dp TV.
            // The artwork is always mounted (never conditionally) so constrained TVs never
            // pay for a repeated bitmap decode on focus changes.
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Left pane: film data at the top, action buttons under it, poster at the
                // bottom.
                Column(
                    modifier = Modifier
                        .width(232.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Surface1)
                        .border(1.dp, Outline, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    // Fact row: year · ★ rating, then the genres on their own line.
                    val year = movie.year?.takeIf { it > 0 }?.toString()
                    val rating = movie.rating?.takeIf { it > 0.0 }
                    val runtime = info?.runtimeMinutes
                    if (year != null || rating != null || runtime != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (year != null) {
                                Box(
                                    modifier = Modifier
                                        .background(Surface2, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text(
                                        year,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        lineHeight = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (rating != null) {
                                if (year != null) Spacer(Modifier.width(10.dp))
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = RatingGold,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    formatRating(rating),
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    lineHeight = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    " / 10",
                                    color = Grey,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                            if (runtime != null) {
                                if (year != null || rating != null) Spacer(Modifier.width(8.dp))
                                Text(
                                    formatRuntime(runtime),
                                    color = Grey,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    movie.genres?.takeIf { it.isNotEmpty() }?.let { genres ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = genres.joinToString(" · "),
                            color = Grey,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    info?.overview?.let { overview ->
                        Spacer(Modifier.height(8.dp))
                        DescriptionPreview(overview) { showDescription = true }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (resumable != null && continueWatching != null) {
                        val position = formatPosition(resumable.positionMs)
                        NetflixHeaderButton(
                            text = resumable.episode?.let { (season, episode) ->
                                "S$season E$episode · $position"
                            } ?: s.resumeFrom.format(position),
                            icon = Icons.Default.PlayArrow,
                            onClick = continueWatching,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = s.resumeFrom.format(position) },
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    NetflixHeaderButton(
                        text = if (isFavorite) s.removeFromMyList else s.addToMyList,
                        icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        active = isFavorite,
                        onClick = { viewModel.toggleFavorite(movie) },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (!movie.ytTrailerCode.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        NetflixHeaderButton(
                            text = s.trailer,
                            icon = Icons.Default.PlayCircleOutline,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                movie.ytTrailerCode.let { code ->
                                    val trailerUri = Uri.Builder()
                                        .scheme("https")
                                        .authority("www.youtube.com")
                                        .path("watch")
                                        .appendQueryParameter("v", code)
                                        .build()
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, trailerUri))
                                    } catch (_: ActivityNotFoundException) {
                                        externalActionError = s.trailerUnavailable
                                    } catch (_: SecurityException) {
                                        externalActionError = s.trailerUnavailable
                                    }
                                }
                            },
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // The poster anchors the bottom of the pane and absorbs the leftover
                    // vertical space, so it stays as large as possible on every TV height
                    // without ever pushing the data or the buttons out of the card.
                    //
                    // No stroke is drawn around the artwork: `Modifier.border` on top of
                    // `Modifier.clip` forced Compose to allocate an extra offscreen
                    // layer for the rounded corners on every redraw of this pane. The
                    // pane background already separates the poster from the backdrop, so
                    // the stroke was pure cost.
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp)),
                    ) {
                        AsyncImage(
                            model = posterRequest,
                            contentDescription = movie.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            onError = {
                                if (posterCandidateIndex < posterCandidates.lastIndex) {
                                    posterCandidateIndex += 1
                                }
                            },
                        )
                        if (sharpPosterRequest != null && !sharpPosterFailed) {
                            AsyncImage(
                                model = sharpPosterRequest,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                onError = { sharpPosterFailed = true },
                            )
                        }
                    }
                }

                // Right pane: quality/sort filters and the magnet link list.
                // Left-exit shortcut: walking left out of this pane used to land on the
                // side-pane buttons first (Trailer, then Add to My List), so reaching the
                // top bar's Back button meant stepping through every button in between.
                // Focus now jumps straight to Back instead; the buttons stay reachable by
                // pressing Down from Back (Back sits above them in the left column).
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .focusProperties {
                            @Suppress("DEPRECATION")
                            exit = { direction ->
                                if (direction == FocusDirection.Left) backFocus
                                else FocusRequester.Default
                            }
                        },
                ) {
                    TorrentResultsColumnOptimized(
                    unifiedTorrents = unifiedTorrents,
                    isLoading = isMultiSourceLoading,
                    sourceErrors = aggUiState.sourceErrors,
                    qualities = qualities,
                    selectedQualityFilter = selectedQualityFilter,
                    onQualitySelected = { quality ->
                        aggregatedViewModel.filterByQuality(quality)
                    },
                    languageFilterEnabled = languageFilterEnabled,
                    onToggleLanguageFilter = {
                        aggregatedViewModel.setTorrentLanguageFilter(!languageFilterEnabled)
                    },
                    currentSort = aggUiState.currentSort,
                    onSortSelected = { option -> aggregatedViewModel.sortBy(option) },
                    isProcessingTorrserver = isProcessingTorrserver,
                    firstFocus = firstFocus,
                    retryFocus = retryFocus,
                    listState = listState,
                    torrserverAddress = torrserverAddress,
                    s = s,
                    totalResultsCount = aggUiState.totalResultsCount,
                    searchStats = aggUiState.searchStats,
                    onResetFilters = {
                        aggregatedViewModel.setTorrentLanguageFilter(enabled = false)
                        aggregatedViewModel.filterByQuality("All")
                    },
                    onRetry = { aggregatedViewModel.searchMovies(movie, forceRefresh = true) },
                    onAddMagnetAndPlay = onAddMagnetAndPlayStable,
                    onOpenBrowser = onOpenBrowser,
                    isSeries = movie.isSeries,
                    currentSeason = openingSeason,
                    progress = progress,
                    episodeNames = { season -> viewModel.episodeNames(movie, season) },
            )
                }
            }
        }
    }
}

// ────────────────────────────── COMPONENTS ────────────────────────────────────

/**
 * Slim top bar: navigation on the left, refresh on the right, film identity centred in
 * between. Keeping the title here (instead of in the hero card below) removes a whole text
 * row from the hero and lets the results list start higher on a 540dp TV.
 */
@Composable
private fun DetailsTopBar(
    s: AppStrings,
    title: String,
    backFocus: FocusRequester,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetflixHeaderButton(
            text = s.back,
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            onClick = onBack,
            modifier = Modifier.focusRequester(backFocus),
        )

        // The weighted centre box keeps the title visually centred between the two buttons
        // regardless of their differing widths. It never overlaps them: it shrinks and
        // ellipsises instead.
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.Black,
                fontSize = 20.sp,
                lineHeight = 23.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
        }

        NetflixHeaderButton(
            text = s.refresh,
            icon = Icons.Default.Refresh,
            onClick = onRefresh,
        )
    }
}

@Composable
private fun ColumnScope.TorrentResultsColumnOptimized(
    unifiedTorrents: List<UnifiedTorrent>,
    isLoading: Boolean,
    sourceErrors: Map<String, String>,
    qualities: List<String>,
    selectedQualityFilter: String,
    onQualitySelected: (String) -> Unit,
    languageFilterEnabled: Boolean,
    onToggleLanguageFilter: () -> Unit,
    currentSort: AggregatedTorrentViewModel.SortOption,
    onSortSelected: (AggregatedTorrentViewModel.SortOption) -> Unit,
    isProcessingTorrserver: Boolean,
    firstFocus: FocusRequester,
    retryFocus: FocusRequester,
    listState: LazyListState,
    torrserverAddress: String,
    s: AppStrings,
    /** Total rows across every source, before the active quality/language filters. */
    totalResultsCount: Int,
    /** Per-search source/timing breakdown, `null` until the search completes. */
    searchStats: AggregatedTorrentViewModel.SearchStats?,
    /** Clears the quality and language filters; used by the "filters hid everything" state. */
    onResetFilters: () -> Unit,
    onRetry: () -> Unit,
    onAddMagnetAndPlay: (String, String) -> Unit,
    onOpenBrowser: (String) -> Unit,
    /** Series get season chips and episode groups; movies keep the flat list. */
    isSeries: Boolean = false,
    /** The season being watched; the list opens on it. */
    currentSeason: Int? = null,
    progress: List<PlaybackProgress> = emptyList(),
    episodeNames: suspend (Int) -> Map<Int, String> = { emptyMap() },
) {
    Column(modifier = Modifier.weight(1f)) {
        var showSortMenu by remember { mutableStateOf(value = false) }

        // Season navigation. `null` means "not chosen yet": land on the first season.
        var seasonFilter by remember { mutableStateOf<SeasonFilter?>(null) }
        val seasons = remember(unifiedTorrents, isSeries) {
            if (isSeries) SeasonGrouping.seasons(unifiedTorrents) else emptyList()
        }
        val hasOtherReleases = remember(unifiedTorrents, seasons) {
            seasons.isNotEmpty() && SeasonGrouping.hasOther(unifiedTorrents)
        }
        val effectiveSeason = remember(unifiedTorrents, seasons, seasonFilter, currentSeason) {
            if (seasons.isEmpty()) {
                SeasonFilter.All
            } else {
                SeasonGrouping.resolve(
                    unifiedTorrents,
                    seasonFilter ?: SeasonGrouping.defaultFilter(unifiedTorrents, currentSeason),
                )
            }
        }
        val listEntries = remember(unifiedTorrents, effectiveSeason) {
            SeasonGrouping.entries(unifiedTorrents, effectiveSeason)
        }
        val seasonNumber = (effectiveSeason as? SeasonFilter.Season)?.number
        val names by produceState(emptyMap<Int, String>(), seasonNumber, s) {
            value = emptyMap()
            if (seasonNumber != null) value = episodeNames(seasonNumber)
        }
        val watchedEpisodes = remember(progress, seasonNumber) {
            progress.mapNotNullTo(HashSet()) { row ->
                row.episode?.takeIf { row.finished && it.first == seasonNumber }?.second
            }
        }
        // A new season starts at its top, not at the scroll offset of the previous one.
        LaunchedEffect(effectiveSeason) {
            if (listEntries.isNotEmpty()) listState.scrollToItem(0)
        }

        // The per-provider progress chips (SourceLoadingChip) used to be rendered here.
        // They showed raw provider names - "TorrentsCSV", "YTS", "TPB" - as soon as Details
        // opened, above the results list, which is the same provenance the release rows no
        // longer expose. Keeping it made the header noisy on every search and kept the row
        // height unstable while sources resolved at different speeds.
        // `sourceErrors` is still surfaced, but only in the "no sources" empty state, where
        // the failure text is the actionable message rather than decorative chrome.

        // Compact header: every filter on ONE line of 32dp pills (quality chips scroll in the
        // remaining width and fade at its edge), seasons on a second line for series only.
        // The result count lives in the "All" chip. This keeps the release list as tall as
        // possible: the previous three-line header left room for barely five magnet rows.
        if (unifiedTorrents.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val qualityListState = rememberLazyListState()
                LazyRow(
                    state = qualityListState,
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            if (qualityListState.canScrollForward) {
                                val fade = 48.dp.toPx()
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        listOf(Color.Black, Color.Transparent),
                                        startX = size.width - fade,
                                        endX = size.width,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    flingBehavior = rememberSnapFlingBehavior(lazyListState = qualityListState, snapPosition = SnapPosition.Start),
                ) {
                    val shownQualities = if (qualities.size > 1) qualities else listOf("All")
                    items(shownQualities, key = { it }) { quality ->
                        val showCount = quality == "All" && !isLoading && searchStats != null
                        CompactPill(
                            text = if (showCount) "$quality · ${unifiedTorrents.size}" else quality,
                            selected = selectedQualityFilter == quality,
                            onClick = { onQualitySelected(quality) },
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))
                // Constant label: on/off is the fill and the check mark, so the pill never
                // changes width when toggled and never shoves the quality chips around.
                CompactPill(
                    text = s.torrentLanguageFilter,
                    selected = languageFilterEnabled,
                    onClick = onToggleLanguageFilter,
                    icon = if (languageFilterEnabled) Icons.Default.Check else Icons.Default.Language,
                )

                Spacer(Modifier.width(6.dp))
                Box {
                    val sortOptions = remember { AggregatedTorrentViewModel.SortOption.entries.toList() }
                    val sortLabels = remember(s, sortOptions) {
                        sortOptions.map { option ->
                            when (option) {
                                AggregatedTorrentViewModel.SortOption.RECOMMENDED -> s.sortRecommended
                                AggregatedTorrentViewModel.SortOption.DATE_DESC -> s.sortDate
                                AggregatedTorrentViewModel.SortOption.SEEDS_DESC -> s.sortSeeds
                                AggregatedTorrentViewModel.SortOption.QUALITY_DESC -> s.sortQuality
                                AggregatedTorrentViewModel.SortOption.SIZE_ASC -> s.sortSize
                                AggregatedTorrentViewModel.SortOption.SOURCE -> s.sortSource
                            }
                        }
                    }
                    // The sort icon already says "sort by"; the pill shows only the criterion.
                    CompactPill(
                        text = sortLabels[sortOptions.indexOf(currentSort)],
                        selected = false,
                        onClick = { showSortMenu = true },
                        icon = Icons.AutoMirrored.Filled.Sort,
                        contentDescription = "${s.sortBy}: ${sortLabels[sortOptions.indexOf(currentSort)]}",
                    )
                    HorizontalSelectionMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false },
                        items = sortLabels,
                        selectedItem = sortLabels[sortOptions.indexOf(currentSort)],
                        // Resolved by index rather than by comparing localized labels: two
                        // options can share a label in some translation.
                        onItemSelected = { label ->
                            showSortMenu = false
                            sortLabels.indexOf(label)
                                .takeIf { it >= 0 }
                                ?.let(sortOptions::get)
                                ?.let(onSortSelected)
                        },
                    )
                }
            }
        }

        // --- Seasons (series only) ---
        if (seasons.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                item(key = "all") {
                    CompactPill(
                        text = s.allSeasons,
                        selected = effectiveSeason == SeasonFilter.All,
                        onClick = { seasonFilter = SeasonFilter.All },
                    )
                }
                items(seasons, key = { "s$it" }) { number ->
                    CompactPill(
                        text = s.seasonLabel.format(number),
                        selected = effectiveSeason == SeasonFilter.Season(number),
                        onClick = { seasonFilter = SeasonFilter.Season(number) },
                    )
                }
                if (hasOtherReleases) {
                    item(key = "other") {
                        CompactPill(
                            text = s.completeSeries,
                            selected = effectiveSeason == SeasonFilter.Other,
                            onClick = { seasonFilter = SeasonFilter.Other },
                        )
                    }
                }
            }
        }

        // --- Torrserver status: own line, never inside the filter Row above ---
        // The filter Row is bounded by the right pane (~680dp on a 960dp TV) and this
        // banner used to share it with the quality chips LazyRow, the language chip
        // (~140dp) and the Sort button (~196dp). The chips were the only weighted child
        // in that Row, so they absorbed every pixel the banner took: while a magnet link
        // was being handed to Torrserver the quality chips collapsed to ~79dp and
        // visually collided with "Processing in Torrserver...". Longer translations
        // ("Verarbeitung in Torrserver...") pushed the banner past the pane edge
        // entirely. Status and filters now sit on separate lines, so neither can steal
        // width from the other: the quality selection keeps its full width while a link
        // is processing, and the status message is never truncated.
        // Rendered only while there is something to report, so the common case keeps the
        // single-row header and the results list keeps its full height.
        if (isProcessingTorrserver) {
            Spacer(Modifier.height(6.dp))
            TorrserverProcessingBanner(
                message = s.processingTorrserver,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(4.dp))


        if (unifiedTorrents.isEmpty() && isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = s.searchingMultiple
                    },
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = SoftBlue)
            }
        } else if (unifiedTorrents.isEmpty() && sourceErrors.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        liveRegion = LiveRegionMode.Assertive
                        contentDescription = s.noSources
                    },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = buildString {
                        append(s.catalogueNetworkIssue)
                        val sources = sourceErrors.keys.filter(String::isNotBlank)
                        if (sources.isNotEmpty()) append(" (${sources.joinToString()})")
                    },
                    color = Color.White,
                    fontSize = 16.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(16.dp))
                NetflixHeaderButton(
                    text = s.retry,
                    icon = Icons.Default.Refresh,
                    modifier = Modifier.focusRequester(retryFocus),
                    onClick = onRetry,
                )
            }
        } else if ((unifiedTorrents.isEmpty()) && (totalResultsCount > 0)) {
            // The sources did answer, but the quality/language filters hid every row. The old
            // code fell through to the generic "no sources found" state here, which blamed the
            // providers for a filter the user had just applied.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = s.noResultsForFilter
                    },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = s.noResultsForFilter,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
                Spacer(Modifier.height(16.dp))
                NetflixHeaderButton(
                    text = s.allFilter,
                    icon = Icons.Default.FilterAlt,
                    modifier = Modifier.focusRequester(retryFocus),
                    // Retry re-runs the same search with the same filters, so it cannot undo
                    // this state; reset the filters first.
                    onClick = { onResetFilters() },
                )
            }
        } else if (unifiedTorrents.isEmpty()) {
            // Genuine zero-result / fallback state. This also absorbs the previous separate
            // `isEmptyResult` and `!isLoading` branches, which were byte-identical.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = s.noSources
                    },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = s.noSources, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                NetflixHeaderButton(
                    text = s.retry,
                    icon = Icons.Default.Refresh,
                    modifier = Modifier.focusRequester(retryFocus),
                    onClick = onRetry,
                )
            }
        } else {
            // Hoisted out of the LazyColumn scope: the LazyListScope lambda is not a
            // @Composable context, so `remember` is not permitted there.
            // First *release* row on screen (episode headers are not focusable).
            val firstRowHash = remember(listEntries) {
                listEntries.firstNotNullOfOrNull { (it as? SeasonListEntry.Row)?.torrent?.infoHash }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)
            ) {
                items(
                    items = listEntries,
                    // Rows are keyed by infohash (unique after aggregation/deduplication);
                    // headers by season+episode.
                    key = { it.key },
                    contentType = { if (it is SeasonListEntry.Header) "header" else "torrent" },
                ) { entry ->
                    if (entry is SeasonListEntry.Header) {
                        EpisodeHeader(
                            text = when {
                                entry.episode == 0 -> s.fullSeason
                                else -> listOfNotNull(
                                    s.episodeLabel.format(entry.episode),
                                    names[entry.episode],
                                ).joinToString(" · ")
                            },
                            watchedLabel = s.watched.takeIf { entry.episode in watchedEpisodes },
                        )
                        return@items
                    }
                    val torrent = (entry as SeasonListEntry.Row).torrent
                    UnifiedTorrentRowOptimized(
                        torrent = torrent,
                        torrserverAddress = torrserverAddress,
                        onAddMagnetAndPlay = onAddMagnetAndPlay,
                        onOpenBrowser = onOpenBrowser,
                        s = s,
                        // Comparing hashes avoids a full data-class equals() per row.
                        modifier = if (torrent.infoHash == firstRowHash) {
                            Modifier.focusRequester(firstFocus)
                        } else {
                            Modifier
                        }
                    )
                }
            }
        }
    }
}

private fun formatRuntime(minutes: Int): String =
    if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

/** The start of the description; OK opens all of it. */
@Composable
private fun DescriptionPreview(text: String, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    Text(
        text = text,
        color = if (isFocused) Color.Black else TextPrimary,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (isFocused) Color.White else Color.Transparent)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(4.dp),
    )
}

/** Section title inside a season ("Full season", "Episode 3"). Not a focus target. */
@Composable
private fun EpisodeHeader(text: String, watchedLabel: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 4.dp)
            .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = Grey,
            fontSize = 13.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (watchedLabel != null) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = watchedLabel,
                tint = Grey,
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(Outline)
        )
    }
}

/**
 * 32dp selectable pill for the details header (quality, language, sort, seasons).
 *
 * Hand-rolled instead of Material's FilterChip: FilterChip enforces a 48dp minimum touch
 * target, so every chip row cost ~56dp of the list's height on a 540dp TV. States:
 * idle = dark surface, selected = blue, focused = white (and a blue ring when the focused
 * pill is also the selected one, so both facts stay visible).
 */
@Composable
private fun CompactPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    contentDescription: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(16.dp)
    val background = when {
        isFocused -> Color.White
        selected -> SoftBlue
        else -> Surface2
    }
    val foreground = if (isFocused || selected) Color.Black else TextPrimary
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(background)
            .border(
                width = if (isFocused && selected) 2.dp else 1.dp,
                color = if (isFocused && selected) SoftBlue else Outline,
                shape = shape,
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                this.selected = selected
                if (contentDescription != null) this.contentDescription = contentDescription
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = foreground, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = foreground,
            fontSize = 13.sp,
            lineHeight = 15.sp,
            fontWeight = if (selected || isFocused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun UnifiedTorrentRowOptimized(
    torrent: UnifiedTorrent,
    torrserverAddress: String,
    onAddMagnetAndPlay: (String, String) -> Unit,
    onOpenBrowser: (String) -> Unit,
    s: AppStrings,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    // Focus change is applied directly instead of through animateColorAsState.
    // An animation per row keeps a recomposition frame and an interpolator alive for every
    // visible card, and D-pad focus is instantaneous here anyway (the row simply turns
    // white). This is the cheapest win available on constrained TVs.
    // Focused row lifts to a lighter surface with a white ring instead of flipping to a white
    // fill: the text keeps its colours (green seeds, amber peers, quality badge), so the eye
    // does not have to re-read the whole row every time focus moves.
    val backgroundColor = if (isFocused) Surface2 else Surface1
    val fg = TextPrimary
    val dim = Grey

    val safeOriginalLink = remember(torrent.originalLink) {
        torrent.originalLink?.let(::validateHttpsUrl)
    }
    // Peers and upload day are parsed by every scraper but were previously discarded by this
    // screen: `peers` was never rendered, and `uploadDate` was only ever used as a sort key.
    // They are the deciding factors on a TV, where picking between several releases of the same
    // film means comparing swarm health and age at a glance.
    val uploadDay = remember(torrent.uploadTimeMillis) { formatUploadDay(torrent.uploadTimeMillis) }
    val torrentDescription = remember(torrent, s) {
        s.torrentRowDescription.format(
            torrent.title,
            torrent.quality,
            torrent.size,
            torrent.seeds,
            torrent.peers,
        )
    }

    // Visual container only: no `onClick`, so this Surface is NOT a focus target. The play action
    // lives on the text block below, which is what keeps the trailing actions reachable by D-pad.
    Surface(
        modifier = modifier
            .fillMaxWidth()
            // `mergeDescendants` is deliberately NOT set: it folded the copy / open-source
            // buttons into the row's own description, so a screen-reader user could never reach
            // them. The row's spoken description is applied to the text block instead (below),
            // leaving the two actions as separate, individually announced buttons.
            .semantics { contentDescription = torrentDescription },
        color = backgroundColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = if (isFocused) Color.White else Outline
        ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(modifier = Modifier.padding(vertical = 3.dp, horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            // The provider badge that used to lead the row is gone: the details screen no
            // longer advertises source provenance (the "x/y sources" summary was removed
            // earlier), so the badge only added per-row noise.
            // The release-language badge stays in the metadata line: it describes the
            // release itself (which dub it carries), not which provider returned it.
            // The description lives on the text block, not on the row, so the trailing action
            // buttons remain individually reachable with a screen reader.
            Column(
                modifier = Modifier
                    .weight(1f)
                    // The play action is the TEXT block, not the whole row.
                    //
                    // Compose's directional focus search only offers D-pad focus to a target that
                    // lies outside the bounds of the currently focused node. While the row itself
                    // was the clickable, the copy / open-source buttons were its children and
                    // therefore inside those bounds, so RIGHT had no destination at all: focus
                    // stayed on the row and the actions could not be reached with a remote. As
                    // siblings of this block they are outside its bounds, where the same
                    // directional search finds them normally.
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { onAddMagnetAndPlay(torrent.magnetUrl, torrent.title) },
                    )
                    .semantics(mergeDescendants = true) { contentDescription = torrentDescription },
            ) {
                Text(
                    text = remember(torrent.title) { displayReleaseTitle(torrent.title) },
                    color = fg,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 18.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                    QualityBadge(torrent.quality)
                    Spacer(Modifier.width(12.dp))
                    Text(torrent.size, color = dim, fontSize = 12.sp, lineHeight = 14.sp)
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = s.sortSeeds,
                        tint = SeedGreen,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(torrent.seeds.toString(), color = SeedGreen, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.ExtraBold)
                    // Leechers, previously parsed but never shown. A release with 0 seeders and a
                    // healthy peer count is still playable on many clients, so this is the info
                    // that tells apart a dead release from a merely unpopular one.
                    if (torrent.peers > 0) {
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.TrendingDown,
                            contentDescription = s.peers,
                            tint = PeerAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            torrent.peers.toString(),
                            color = PeerAmber,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    torrent.seasonEpisode?.let {
                        Spacer(Modifier.width(10.dp))
                        // A season pack is tagged SxxE00; "S01" reads right, "S01E00" looks like a bug.
                        Text(it.removeSuffix("E00"), color = SoftBlue, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    // Release age, and the audio language of the release. Both were already
                    // known to the model; only the quality badge was reaching the screen.
                    uploadDay?.let {
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = Icons.Default.CalendarMonth,
                            contentDescription = s.uploadedOn,
                            tint = dim,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(it, color = dim, fontSize = 12.sp, lineHeight = 14.sp)
                    }
                    torrent.language?.takeIf { it.isNotBlank() }?.let { language ->
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = language,
                            tint = dim,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(language.uppercase(), color = dim, fontSize = 12.sp, lineHeight = 14.sp)
                    }
                }
            }
            
            Spacer(Modifier.width(8.dp))

            // ── Trailing actions ──────────────────────────────────────────────
            // Each action is its own focus target with its OWN focus indicator, and sits outside
            // the text block's bounds so D-pad-right can actually land on it.
            //
            // They used to be `Box(Modifier.clickable)` whose icon tint was driven by the *row's*
            // `isFocused`, so the row turned dark while the button itself never highlighted and
            // the selected action could not be identified. `TorrentRowAction` owns its
            // `MutableInteractionSource` and inverts the tint behind a white disc instead.
            TorrentRowAction(
                icon = Icons.Default.ContentCopy,
                actionContentDescription = s.copyMagnetLink,
                onClick = {
                    clipboardScope.launch {
                        clipboard.setClipEntry(
                            ClipEntry(ClipData.newPlainText("magnet", torrent.magnetUrl))
                        )
                    }
                    Toast.makeText(context, s.magnetLinkCopied, Toast.LENGTH_SHORT).show()
                },
            )

            safeOriginalLink?.let { sourceUrl ->
                TorrentRowAction(
                    icon = Icons.Default.OpenInBrowser,
                    actionContentDescription = s.openSourcePage,
                    onClick = { onOpenBrowser(sourceUrl) },
                )
            }

            // Playback affordance. It is intentionally NOT a separate focus target: the whole row
            // is already the play action, and an extra stop between "row" and "play" would make
            // the most common action need an extra keypress. It answers to touch only.
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .focusProperties { canFocus = false }
                    .clickable { onAddMagnetAndPlay(torrent.magnetUrl, torrent.title) }
                    .background(
                        color = if (isFocused) SoftBlue else Color.White.copy(alpha = 0.06f),
                        shape = RoundedCornerShape(20.dp)
                    )
                    .semantics { contentDescription = s.playTorrent },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (torrserverAddress.isBlank()) Icons.Default.OpenInBrowser else Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = if (isFocused) Color.White else SoftBlue,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

/**
 * Trailing action of a magnet row.
 *
 * Each action carries its own [MutableInteractionSource] so it reports its own focus state
 * instead of borrowing the row's. The unfocused state is a bare icon; the focused state is a
 * solid white disc with a dark glyph, which stays legible at 3 metres and costs one background
 * draw — no animation, so no per-row interpolator on constrained TV hardware.
 */
@Composable
private fun TorrentRowAction(
    icon: ImageVector,
    actionContentDescription: String,
    onClick: () -> Unit,
) {
    val actionInteractionSource = remember { MutableInteractionSource() }
    val isActionFocused by actionInteractionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = actionInteractionSource,
        modifier = Modifier.size(40.dp),
        shape = RoundedCornerShape(20.dp),
        color = if (isActionFocused) Color.White else Color.Transparent,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = actionContentDescription,
                tint = if (isActionFocused) Color.Black else SoftBlue,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
