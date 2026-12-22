package io.github.flavyu22.movietorrentsearchtv.ui.screens

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Precision
import io.github.flavyu22.movietorrentsearchtv.model.AppStrings
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.ui.components.CenteredLoadingIndicator
import io.github.flavyu22.movietorrentsearchtv.ui.components.MoviePosterCard
import io.github.flavyu22.movietorrentsearchtv.ui.components.NetflixPaginationButton
import io.github.flavyu22.movietorrentsearchtv.ui.components.gridPosterUrl
import androidx.compose.ui.input.key.key
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Composable
internal fun MovieGrid(
    isLoading: Boolean,
    movies: List<Movie>,
    error: Boolean,
    isEmptyResult: Boolean,
    errorMessage: String?,
    isHistoryMode: Boolean,
    isFavoritesMode: Boolean,
    focusTargetMovieId: Long?,
    currentPage: Int,
    s: AppStrings,
    onMovieClick: (Movie) -> Unit,
    onMovieFocused: (Movie) -> Unit,
    onRetry: () -> Unit,
    onPreviousPage: () -> Unit,
    onNextPage: () -> Unit,
) {
    // The SERIES marker only carries information when the grid mixes movies and series
    // (My List, History, search); on the all-series catalogue it was the same stamp on every card.
    val showTypeBadge = remember(movies) { movies.any { !it.isSeries } }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val resultSignature = remember(movies, currentPage, isHistoryMode, isFavoritesMode) {
        val modeHash = when {
            isFavoritesMode -> 2L
            isHistoryMode -> 1L
            else -> 0L
        }
        movies.fold(31L * currentPage + modeHash) { hash, movie ->
            hash * 1_000_003L + movie.id
        }
    }
    var lastDisplayedIds by remember { mutableStateOf(emptyList<Long>()) }
    var lastDisplayedResultSignature by rememberSaveable { mutableStateOf<Long?>(null) }

    // Scroll only when a completed result set actually changes. Editing the query no longer
    // snaps the grid to the beginning on every character, and returning from details keeps it.
    LaunchedEffect(resultSignature, isLoading, error) {
        if (!isLoading && !error && movies.isNotEmpty() &&
            lastDisplayedResultSignature != resultSignature
        ) {
            // A slower source only appends cards; jumping to the top would pull the grid away
            // from whoever is already browsing it.
            val ids = movies.map(Movie::id)
            val onlyAppended = lastDisplayedIds.isNotEmpty() &&
                ids.size > lastDisplayedIds.size &&
                ids.subList(0, lastDisplayedIds.size) == lastDisplayedIds
            if (!onlyAppended) gridState.scrollToItem(0)
            lastDisplayedIds = ids
            lastDisplayedResultSignature = resultSignature
        }
    }

    // --- Ultra-Pro: Image Preloading logic ---
    val context = LocalContext.current
    val isLowRamDevice = remember(context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        manager?.isLowRamDevice == true || (manager?.memoryClass ?: 256) <= 128
    }
    val preloadAhead = if (isLowRamDevice) 0 else 4
    val posterWidthPx = if (isLowRamDevice) 220 else 300
    val posterHeightPx = if (isLowRamDevice) 330 else 450
    val imageLoader = remember(context) { context.imageLoader }
    LaunchedEffect(
        gridState,
        movies,
        imageLoader,
        isLoading,
        error,
        preloadAhead,
        posterWidthPx,
        posterHeightPx,
    ) {
        if (isLoading || error || movies.isEmpty()) return@LaunchedEffect

        // Prefetching competes with the actually-visible cards for the same limited
        // image dispatcher (see MovieTorrentApplication: 4 fetches / 2 decodes). On a
        // low-RAM TV the previous 3-item window meant speculative decodes regularly
        // delayed the poster the user was focusing on, so prefetch is disabled there.
        if (preloadAhead <= 0) return@LaunchedEffect

        val requestedPosters = HashSet<String>()
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisibleIndex ->
                if (lastVisibleIndex < 0 || movies.isEmpty()) return@collect
                val preloadStart = lastVisibleIndex + 1
                val preloadEnd = minOf(lastVisibleIndex + preloadAhead, movies.lastIndex)
                if (preloadStart > preloadEnd) return@collect

                for (i in preloadStart..preloadEnd) {
                    val movie = movies[i]
                    // Must resolve the exact tier the card requests (see gridPosterUrl): Coil keys
                    // its memory cache on URL + size, so prefetching a different tier would burn
                    // bandwidth on artwork the card never displays.
                    val poster = gridPosterUrl(
                        movie.mediumPosterPath,
                        movie.largePosterPath,
                        movie.posterPath,
                    ) ?: continue
                    if (!requestedPosters.add(poster)) continue

                    val request = ImageRequest.Builder(context)
                        .data(poster)
                        .size(posterWidthPx, posterHeightPx)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .precision(Precision.INEXACT)
                        .build()
                    // Structured children are cancelled with this effect and detach when done,
                    // so completed ImageResults are not retained for the lifetime of the grid.
                    launch { imageLoader.execute(request) }
                }
            }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLoading) {
            CenteredLoadingIndicator(message = s.loading)
        } else if (error) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        liveRegion = LiveRegionMode.Assertive
                        contentDescription = errorMessage ?: s.noSources
                    },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Default.Search, 
                    contentDescription = null, 
                    tint = Color.Gray, 
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = errorMessage ?: s.noSources,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(24.dp))
                
                val retryFocusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    androidx.compose.runtime.withFrameNanos { }
                    runCatching { retryFocusRequester.requestFocus() }
                }
                
                NetflixPaginationButton(
                    text = s.retry,
                    onClick = onRetry,
                    modifier = Modifier.focusRequester(retryFocusRequester)
                )
            }
        } else if (isEmptyResult) {
            // History used to fall through to the torrent-list text "No sources found.", which
            // reads as an error on a screen that is simply empty.
            val emptyMessage = when {
                isFavoritesMode -> s.myListEmpty
                isHistoryMode -> s.historyEmpty
                else -> s.noSources
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = emptyMessage
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyMessage,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                // Fixed 6 columns so every catalogue page (PAGE_SIZE = 48) ends on a full row.
                columns = GridCells.Fixed(6),
                contentPadding = PaddingValues(bottom = 32.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                // Keep-behind composition (the old `beyondViewportItemCount`, which no longer
                // exists in Compose Foundation 1.12 — its replacement `LazyLayoutCacheWindow` /
                // `rememberLazyGridState(cacheWindow = …)` is still @ExperimentalFoundationApi)
                // is deliberately NOT used: permanently composing offscreen cards is exactly the
                // kind of speculative work this screen avoids on TV hardware. Offscreen artwork
                // is warmed instead by the bounded, cancellable prefetch effect above, which
                // costs bandwidth only and never holds extra composition or layout state.
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = true,
            ) {
                gridItems(
                    items = movies,
                    key = { it.id },
                    contentType = { "movie" },
                ) { movie ->
                    // Stable per-item focus callback: a lambda allocated inside the item
                    // scope is a new instance on every recomposition of the grid, which
                    // prevents the card from ever being skipped.
                    val cardOnFocused = remember(movie.id) { { onMovieFocused(movie) } }
                    NetflixMovieCard(
                        movie = movie,
                        s = s,
                        onMovieClick = onMovieClick,
                        onFocused = cardOnFocused,
                        isTargetFocus = movie.id == focusTargetMovieId,
                        posterWidthPx = posterWidthPx,
                        posterHeightPx = posterHeightPx,
                        showTypeBadge = showTypeBadge,
                    )
                }
                if (!isHistoryMode && !isFavoritesMode) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PaginationRow(
                            currentPage = currentPage,
                            s = s,
                            onPrevious = onPreviousPage,
                            onNext = onNextPage
                        )
                    }
                }
            }
        }
    }
}

// ─── Card film ────────────────────────────────────────────────────────────────
@Composable
fun NetflixMovieCard(
    movie: Movie,
    s: AppStrings,
    onMovieClick: (Movie) -> Unit,
    onFocused: () -> Unit = {},
    isTargetFocus: Boolean = false,
    posterWidthPx: Int = 300,
    posterHeightPx: Int = 450,
    showTypeBadge: Boolean = true,
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val focusRequester = remember { FocusRequester() }

    if (isTargetFocus && !isFocused) {
        LaunchedEffect(focusRequester) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
        }
    }

    val imageRequest = remember(
        context,
        movie.id,
        movie.largePosterPath,
        movie.mediumPosterPath,
        movie.posterPath,
        posterWidthPx,
        posterHeightPx,
    ) {
        ImageRequest.Builder(context)
            .data(gridPosterUrl(movie.mediumPosterPath, movie.largePosterPath, movie.posterPath))
            .size(posterWidthPx, posterHeightPx)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .precision(Precision.INEXACT)
            .build()
    }

    // FOCUS SIMPLU: fără animație de scale (cost GPU/RAM pe TV-uri slabe).
    // Feedback-ul de focus este dat doar de borderul alb și de fundalul cardului.

    val quality = remember(movie.torrents) {
        movie.torrents?.maxByOrNull { t ->
            val q = t.quality?.lowercase() ?: ""
            when {
                q.contains("2160") || q.contains("4k") -> 400
                q.contains("1080") -> 300
                q.contains("720") -> 200
                else -> 100
            }
        }?.quality
    }

    // Stable lambdas: a fresh lambda instance on every recomposition makes this card
    // unskippable and forces its whole subtree (Surface + AsyncImage + semantics) to
    // re-run whenever an unrelated sibling in the grid changes state.
    val stableOnClick = remember(movie.id, onMovieClick) { { onMovieClick(movie) } }
    val stableOnFocused = remember(movie.id, onFocused) { onFocused }

    MoviePosterCard(
        title = movie.title,
        imageRequest = imageRequest,
        isFocused = isFocused,
        scale = 1f,
        isSeries = movie.isSeries,
        label = if (movie.isSeries && showTypeBadge) s.seriesLabel else if (movie.isSeries) "" else s.movieLabel,
        year = movie.year?.toString(),
        genre = movie.genres?.firstOrNull(),
        quality = quality,
        rating = movie.rating,
        fallbackTitle = s.genericMovie,
        interactionSource = interactionSource,
        onClick = stableOnClick,
        modifier = Modifier
            .focusRequester(focusRequester)
            .onFocusChanged { focusState ->
                if (focusState.isFocused) stableOnFocused()
            }
    )
}

// ─── Rând paginare ─────────────────────────────────────────────────────────────
@Composable
private fun PaginationRow(
    currentPage: Int,
    s: AppStrings,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(8.dp), // Redus la 8dp
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetflixPaginationButton(s.prev, enabled = currentPage > 1, onClick = onPrevious)
        Spacer(Modifier.width(24.dp))
        Text("${s.page} $currentPage", color = Color.White)
        Spacer(Modifier.width(24.dp))
        NetflixPaginationButton(s.next, onClick = onNext)
    }
}
