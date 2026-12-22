package io.github.flavyu22.movietorrentsearchtv.ui.screens

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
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
import java.util.Locale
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
import io.github.flavyu22.movietorrentsearchtv.ui.components.formatPosition
import io.github.flavyu22.movietorrentsearchtv.data.library.ContinueWatching
import io.github.flavyu22.movietorrentsearchtv.ui.components.NetflixHeaderButton
import io.github.flavyu22.movietorrentsearchtv.ui.components.PlaybackFailureDialog
import io.github.flavyu22.movietorrentsearchtv.ui.components.ResumeDialog
import io.github.flavyu22.movietorrentsearchtv.ui.components.validatedPosterUrl
import io.github.flavyu22.movietorrentsearchtv.ui.theme.AlmostBlack
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Outline
import io.github.flavyu22.movietorrentsearchtv.ui.theme.RatingGold
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface1
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface2
import io.github.flavyu22.movietorrentsearchtv.ui.theme.TextPrimary
import io.github.flavyu22.movietorrentsearchtv.viewmodel.AggregatedTorrentViewModel
import io.github.flavyu22.movietorrentsearchtv.viewmodel.MovieViewModel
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

/** Rating rendering shared by the identity panel. */
private fun formatRating(rating: Double): String =
    String.format(Locale.US, "%.1f", rating)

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
            val (link, title, file, requestedStartMs) = request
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
                        PlayerRelayActivity.collectLateReport(context)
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
                        // A late report may have moved the position after the button was drawn.
                        val startMs = requestedStartMs?.let { if (it > 0L) resumeMs ?: it else it }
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
                            compact = true,
                            onClick = continueWatching,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = s.resumeFrom.format(position) },
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    // One row, so the poster below keeps enough height to be shown whole.
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NetflixHeaderButton(
                            text = s.myList,
                            icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            active = isFavorite,
                            compact = true,
                            onClick = { viewModel.toggleFavorite(movie) },
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription = if (isFavorite) s.removeFromMyList else s.addToMyList
                            },
                        )
                        if (!movie.ytTrailerCode.isNullOrBlank()) {
                            NetflixHeaderButton(
                                text = "",
                                icon = Icons.Default.PlayCircleOutline,
                                compact = true,
                                modifier = Modifier.semantics { contentDescription = s.trailer },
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
                    //
                    // It keeps its own 2:3 shape: filling the leftover box cropped the artwork
                    // to a strip whenever the description and buttons left little height.
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .aspectRatio(2f / 3f)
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
