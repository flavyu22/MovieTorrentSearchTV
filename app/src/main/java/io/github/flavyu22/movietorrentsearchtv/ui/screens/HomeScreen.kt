package io.github.flavyu22.movietorrentsearchtv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.flavyu22.movietorrentsearchtv.model.AppStrings
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.Translations
import io.github.flavyu22.movietorrentsearchtv.repository.CatalogueIssue
import io.github.flavyu22.movietorrentsearchtv.ui.dialogs.AboutDialog
import io.github.flavyu22.movietorrentsearchtv.ui.dialogs.BackupDialog
import io.github.flavyu22.movietorrentsearchtv.ui.theme.AlmostBlack
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import androidx.compose.ui.input.key.key
import io.github.flavyu22.movietorrentsearchtv.viewmodel.AppViewModel
import io.github.flavyu22.movietorrentsearchtv.viewmodel.MovieViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.collect

// ─── HomeScreen ────────────────────────────────────────────────────────────────
@Composable
fun MovieSearchApp(
    viewModel: MovieViewModel,
    appViewModel: AppViewModel,
    currentLanguageCode: String,
    onLanguageChange: (String) -> Unit,
    onLogoutRequest: () -> Unit,
    onMovieClick: (Movie) -> Unit,
    onHistoryRequest: () -> Unit = {},
    onFavoritesRequest: () -> Unit = {},
) {
    val s = remember(currentLanguageCode) { Translations[currentLanguageCode] ?: Translations["EN"]!! }

    // FIX #7: un singur collect — O singură recompoziție când se schimbă orice câmp
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val appUiState by appViewModel.appState.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val catalogueIssueMessage = when (uiState.catalogueIssue) {
        CatalogueIssue.NETWORK -> s.catalogueNetworkIssue
        CatalogueIssue.TMDB_NOT_CONFIGURED -> s.tmdbNotConfigured
        CatalogueIssue.PARTIAL_RESULTS -> s.partialResults
        null -> null
    }

    val menuFocusRequester = remember { FocusRequester() }

    var showAboutDialog      by remember { mutableStateOf(false) }
    var showTorrserverDialog by remember { mutableStateOf(false) }
    var showTmdbDialog       by remember { mutableStateOf(false) }
    var showBackupDialog     by remember { mutableStateOf(false) }
    
    LaunchedEffect(viewModel) {
        if (uiState.movies.isEmpty() && !uiState.isLoading) {
            when {
                uiState.isFavoritesMode -> viewModel.loadFavoritesMovies()
                uiState.isHistoryMode -> viewModel.loadHistoryMovies()
                uiState.searchQuery.isNotBlank() ||
                    uiState.selectedGenre != "All" ||
                    uiState.selectedYear != "All" ||
                    uiState.selectedQuality != "All" ||
                    uiState.selectedRating != "All" -> viewModel.retrySearch()
                else -> viewModel.loadPopularMovies(isSeries = uiState.isSeriesMode)
            }
        }
        androidx.compose.runtime.withFrameNanos { }
        if (uiState.lastClickedMovieId == null) {
            runCatching { menuFocusRequester.requestFocus() }
        }
    }

    // A restored target can disappear after filters, pagination, or catalogue refreshes.
    // Clear that stale target so focus never gets stranded outside the focus tree.
    LaunchedEffect(
        uiState.lastClickedMovieId,
        uiState.movies,
        uiState.isLoading,
        uiState.error,
    ) {
        val targetId = uiState.lastClickedMovieId ?: return@LaunchedEffect
        if (!uiState.isLoading && uiState.movies.none { it.id == targetId }) {
            viewModel.consumeLastClickedMovieId(targetId)
            androidx.compose.runtime.withFrameNanos { }
            runCatching { menuFocusRequester.requestFocus() }
        }
    }

    // Focus is retained by the navigation destination itself. Torrent discovery starts only
    // after the user explicitly opens a title; merely browsing posters must not leak intent.
    val onMovieFocusedStable = remember(viewModel) {
        { movie: Movie ->
            if (viewModel.lastClickedMovieId == movie.id) {
                viewModel.consumeLastClickedMovieId(movie.id)
            }
        }
    }
    val onMovieClickStable = remember(viewModel, onMovieClick) { { movie: Movie ->
        viewModel.onMovieClicked(movie.id)
        onMovieClick(movie)
    } }
    val onRetryStable = remember(viewModel) { { viewModel.retrySearch() } }
    val onPreviousPageStable = remember(viewModel) { { viewModel.goToPreviousPage() } }
    val onNextPageStable = remember(viewModel) { { viewModel.goToNextPage() } }

    val onRecentSearchStable = remember(viewModel) { { query: String ->
        viewModel.searchMovies(
            query,
            viewModel.selectedGenre,
            viewModel.selectedYear,
            viewModel.selectedQuality,
            viewModel.selectedRating,
        )
    } }
    val onClearSearchHistoryStable = remember(viewModel) { { viewModel.clearSearchHistory() } }

    if (showAboutDialog) {
        AboutDialog(s, onDismiss = { showAboutDialog = false })
    }
    if (showTorrserverDialog) {
        TorrserverSettingsDialog(
            s = s,
            onDismiss = { showTorrserverDialog = false },
        )
    }
    if (showBackupDialog) {
        BackupDialog(s, viewModel, onDismiss = { showBackupDialog = false })
    }
    if (showTmdbDialog) {
        TmdbSettingsDialog(
            s = s,
            currentKey = appUiState.tmdbApiKey,
            onSave = { appViewModel.saveTmdbApiKey(it); viewModel.retrySearch() },
            onDismiss = { showTmdbDialog = false }
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(AlmostBlack)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 8.dp), // Adăugat margini pentru TV overscan
        ) {
            HomeHeader(
                viewModel = viewModel,
                searchQuery = uiState.searchQuery,
                selectedGenre = uiState.selectedGenre,
                selectedYear = uiState.selectedYear,
                selectedQuality = uiState.selectedQuality,
                selectedRating = uiState.selectedRating,
                isHistoryMode = uiState.isHistoryMode,
                isFavoritesMode = uiState.isFavoritesMode,
                s = s,
                langCode = currentLanguageCode,
                onLanguageChange = onLanguageChange,
                menuFocusRequester = menuFocusRequester,
                onShowAbout = { showAboutDialog = true },
                onShowTorrserver = { showTorrserverDialog = true },
                onShowTmdb = { showTmdbDialog = true },
                onShowBackup = { showBackupDialog = true },
                onLogoutRequest = onLogoutRequest,
                onShowHistory = onHistoryRequest,
                onShowFavorites = onFavoritesRequest,
            )

            // Bannerul explicativ (TMDB neconfigurat, eșec rețea, rezultate parțiale)
            // trebuie să fie vizibil și în starea de eroare — nu doar pe rezultate parțiale.
            // Altfel, la un catalog de seriale indisponibil (de ex. fără cheie TMDB), utilizatorul
            // vedea doar un ecran generic de eroare, fără motivul clar. Aici bannerul e afișat
            // mereu când există un mesaj de catalog; gridul de mai jos păstrează butonul Retry.
            if (catalogueIssueMessage != null) {
                CatalogueWarningBanner(catalogueIssueMessage)
            }

            if (searchHistory.isNotEmpty() &&
                uiState.searchQuery.isBlank() &&
                !uiState.isHistoryMode && !uiState.isFavoritesMode &&
                !uiState.isLoading && !uiState.error
            ) {
                RecentSearchesRow(
                    searches = searchHistory,
                    s = s,
                    onSelect = onRecentSearchStable,
                    onClear = onClearSearchHistoryStable,
                )
            }

            MovieGrid(
                isLoading = uiState.isLoading,
                movies = uiState.movies,
                error = uiState.error,
                isEmptyResult = uiState.isEmptyResult,
                errorMessage = catalogueIssueMessage ?: uiState.errorMessage,
                isHistoryMode = uiState.isHistoryMode,
                isFavoritesMode = uiState.isFavoritesMode,
                focusTargetMovieId = uiState.lastClickedMovieId,
                currentPage = uiState.currentPage,
                s = s,
                onMovieClick = onMovieClickStable,
                onMovieFocused = onMovieFocusedStable,
                onRetry = onRetryStable,
                onPreviousPage = onPreviousPageStable,
                onNextPage = onNextPageStable,
            )
        }
    }
}

// ─── Istoric căutări (chip-uri focalizabile pentru TV) ────────────────────────
@Composable
private fun RecentSearchesRow(
    searches: List<String>,
    s: AppStrings,
    onSelect: (String) -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Default.History,
            contentDescription = null,
            tint = Grey,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = s.recentSearches,
            color = Grey,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(Modifier.width(12.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(searches, key = { it }) { term ->
                RecentSearchChip(text = term, onClick = { onSelect(term) })
            }
            item(key = "__clear_search_history") {
                RecentSearchChip(
                    text = s.clearSearchHistory,
                    icon = Icons.Default.Delete,
                    onClick = onClear,
                )
            }
        }
    }
}

@Composable
private fun RecentSearchChip(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        color = if (isFocused) Color.White else Color(0xFF222222),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (isFocused) 0f else 0.15f)),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = if (isFocused) Color.Black else Grey,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                color = if (isFocused) Color.Black else Color.White,
                fontSize = 12.sp,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CatalogueWarningBanner(message: String) {
    Surface(
        color = Color(0xFF5D4513),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = message
            },
    ) {
        Text(
            text = message,
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
