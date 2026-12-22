package io.github.flavyu22.movietorrentsearchtv.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.flavyu22.movietorrentsearchtv.model.AppStrings
import io.github.flavyu22.movietorrentsearchtv.model.Movie
import io.github.flavyu22.movietorrentsearchtv.model.Translations
import io.github.flavyu22.movietorrentsearchtv.ui.components.FocusableIconButton
import io.github.flavyu22.movietorrentsearchtv.ui.components.HorizontalSelectionMenu
import io.github.flavyu22.movietorrentsearchtv.ui.components.NetflixHeaderButton
import io.github.flavyu22.movietorrentsearchtv.ui.dialogs.AppAlertDialog
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SoftBlue
import io.github.flavyu22.movietorrentsearchtv.ui.theme.TextPrimary
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Outline
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface1
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.widthIn
import io.github.flavyu22.movietorrentsearchtv.viewmodel.MovieViewModel
import io.github.flavyu22.movietorrentsearchtv.playback.PreferredPlayerStore
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

// ─── FIX #5: Liste ca object singleton — alocate O SINGURĂ dată pe durata app ──
private object FilterLists {
    val GENRES = listOf(
        "All", "Action", "Adventure", "Animation", "Comedy", "Crime",
        "Documentary", "Drama", "Family", "Fantasy", "History", "Horror", "Music",
        "Mystery", "Romance", "Sci-Fi", "Thriller", "War", "Western"
    )
    val YEARS = listOf("All") +
        (java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) downTo 1950).map(Int::toString)
    val QUALITIES = listOf("All", "2160p", "1080p", "720p")
    val RATINGS = listOf("All", "9+", "8+", "7+", "6+", "5+", "4+", "3+", "2+", "1+")
}

// ─── Header home cu filtre ─────────────────────────────────────────────────────
@Composable
internal fun HomeHeader(
    viewModel: MovieViewModel,
    searchQuery: String,
    selectedGenre: String,
    selectedYear: String,
    selectedQuality: String,
    selectedRating: String,
    isHistoryMode: Boolean,
    isFavoritesMode: Boolean,
    s: AppStrings,
    langCode: String,
    onLanguageChange: (String) -> Unit,
    menuFocusRequester: FocusRequester,
    onShowAbout: () -> Unit,
    onShowTorrserver: () -> Unit,
    onShowTmdb: () -> Unit,
    onShowBackup: () -> Unit,
    onLogoutRequest: () -> Unit,
    onShowHistory: () -> Unit,
    onShowFavorites: () -> Unit,
) {
    var showMenu     by remember { mutableStateOf(false) }
    var showLangMenu by remember { mutableStateOf(false) }
    var showGenre    by remember { mutableStateOf(false) }
    var showYear     by remember { mutableStateOf(false) }
    var showQuality  by remember { mutableStateOf(false) }
    var showRating   by remember { mutableStateOf(false) }
    var externalActionError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val actionErrorFocus = remember { FocusRequester() }

    // Filters are passed in as plain values rather than the whole MovieUiState: the state
    // object carries the full movie list, so comparing it on every recomposition walked
    // all ~48 rows (18 fields each) even though the header only reads these few fields.
    val isCollectionMode = isHistoryMode || isFavoritesMode

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrEmpty()) {
                viewModel.searchMovies(
                    spoken,
                    selectedGenre,
                    selectedYear,
                    selectedQuality,
                    selectedRating
                )
            }
        }
    }

    var confirmClear by remember(isFavoritesMode, isHistoryMode) { mutableStateOf(false) }
    if (confirmClear) {
        AppAlertDialog(
            title = if (isFavoritesMode) s.clearMyList else s.clearHistory,
            message = if (isFavoritesMode) s.clearMyListConfirm else s.clearHistoryConfirm,
            confirmText = s.yes,
            dismissText = s.no,
            onConfirm = {
                confirmClear = false
                if (isFavoritesMode) viewModel.clearFavorites() else viewModel.clearHistory()
            },
            onDismiss = { confirmClear = false },
        )
    }

    externalActionError?.let { message ->
        LaunchedEffect(message) {
            androidx.compose.runtime.withFrameNanos { }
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

    Row(
        modifier = Modifier.fillMaxWidth().height(64.dp), // Redus la 64dp pentru mai mult spațiu grid
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            val menuInteraction = remember { MutableInteractionSource() }
            val isMenuFocused by menuInteraction.collectIsFocusedAsState()

            IconButton(
                onClick = {
                    showMenu = true
                    showLangMenu = false
                    showGenre = false
                    showYear = false
                    showQuality = false
                    showRating = false
                },
                modifier = Modifier
                    .focusRequester(menuFocusRequester)
                    .size(56.dp) // Mărit de la 48dp
                    .background(
                        color = if (isMenuFocused) Color.White else Color.Transparent,
                        shape = CircleShape,
                    ),
                interactionSource = menuInteraction,
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = s.menu,
                    tint = if (isMenuFocused) Color.Black else Color.White,
                    modifier = Modifier.size(32.dp)
                )
            }

            HomeDropdownMenu(
                expanded = showMenu,
                showLangMenu = showLangMenu,
                langCode = langCode,
                s = s,
                onDismiss = { showMenu = false; showLangMenu = false },
                onMovies = { showMenu = false; viewModel.loadPopularMovies(isSeries = false) },
                onSeries = { showMenu = false; viewModel.loadPopularMovies(isSeries = true) },
                onSettings = { showMenu = false; onShowTorrserver() },
                onTmdbSettings = { showMenu = false; onShowTmdb() },
                onBackup = { showMenu = false; onShowBackup() },
                onFavorites = { showMenu = false; onShowFavorites() },
                onHistory = { showMenu = false; onShowHistory() },
                onLangMenu = { showLangMenu = true },
                onLangSelect = { code -> showMenu = false; showLangMenu = false; onLanguageChange(code) },
                onAbout = { showMenu = false; onShowAbout() },
                onLogout = { showMenu = false; onLogoutRequest() },
                onBackFromLang = { showLangMenu = false },
            )
        }

        if (!isCollectionMode) {
            Spacer(Modifier.width(20.dp))

            // FIX #5: FilterLists.GENRES în loc de GENRES_LIST top-level
            FilterButton(
                label = if (selectedGenre == "All") s.genres else selectedGenre,
                active = selectedGenre != "All",
                expanded = showGenre,
                items = FilterLists.GENRES,
                itemLabel = { item -> if (item == "All") s.allFilter else item },
                selectedItem = selectedGenre,
                onExpand = {
                    showGenre = true; showMenu = false
                    showLangMenu = false; showYear = false; showQuality = false; showRating = false
                },
                onDismiss = { showGenre = false },
                onSelect = { genre ->
                    showGenre = false
                    viewModel.searchMovies(searchQuery, genre, selectedYear, selectedQuality, selectedRating)
                },
            )
            Spacer(Modifier.width(12.dp))

            FilterButton(
                label = if (selectedYear == "All") s.years else selectedYear,
                active = selectedYear != "All",
                expanded = showYear,
                items = FilterLists.YEARS,
                itemLabel = { item -> if (item == "All") s.allFilter else item },
                selectedItem = selectedYear,
                onExpand = {
                    showYear = true; showMenu = false
                    showLangMenu = false; showGenre = false; showQuality = false; showRating = false
                },
                onDismiss = { showYear = false },
                onSelect = { year ->
                    showYear = false
                    viewModel.searchMovies(searchQuery, selectedGenre, year, selectedQuality, selectedRating)
                },
            )
            Spacer(Modifier.width(12.dp))

            FilterButton(
                label = if (selectedQuality == "All") s.quality else selectedQuality,
                active = selectedQuality != "All",
                expanded = showQuality,
                items = FilterLists.QUALITIES,
                itemLabel = { item -> if (item == "All") s.allFilter else item },
                selectedItem = selectedQuality,
                onExpand = {
                    showQuality = true; showMenu = false
                    showLangMenu = false; showGenre = false; showYear = false; showRating = false
                },
                onDismiss = { showQuality = false },
                onSelect = { q ->
                    showQuality = false
                    viewModel.searchMovies(searchQuery, selectedGenre, selectedYear, q, selectedRating)
                },
            )
            Spacer(Modifier.width(12.dp))

            FilterButton(
                label = if (selectedRating == "All") s.rating else selectedRating,
                active = selectedRating != "All",
                expanded = showRating,
                items = FilterLists.RATINGS,
                itemLabel = { item -> if (item == "All") s.allFilter else item },
                selectedItem = selectedRating,
                onExpand = {
                    showRating = true; showMenu = false
                    showLangMenu = false; showGenre = false; showYear = false; showQuality = false
                },
                onDismiss = { showRating = false },
                onSelect = { r ->
                    showRating = false
                    viewModel.searchMovies(searchQuery, selectedGenre, selectedYear, selectedQuality, r)
                },
            )
        } else {
            Spacer(Modifier.width(20.dp))
            Text(
                text = (if (isFavoritesMode) s.myList else s.history).uppercase(),
                color = SoftBlue,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )

            Spacer(Modifier.width(20.dp))
            FocusableIconButton(
                    icon = Icons.Default.Delete,
                    contentDescription = if (isFavoritesMode) s.clearMyList else s.clearHistory,
                    onClick = { confirmClear = true },
                    tintNormal = Color.Gray,
                    tintFocused = Color.Black,
                )
        }

        Spacer(Modifier.weight(1f))

        FocusableIconButton(
            icon = Icons.Default.Mic,
            contentDescription = s.voiceSearch,
            onClick = {
                val voiceIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, s.voiceLang)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, s.searchPlaceholder)
                }
                try {
                    voiceLauncher.launch(voiceIntent)
                } catch (_: ActivityNotFoundException) {
                    externalActionError = s.voiceSearchUnavailable
                } catch (_: SecurityException) {
                    externalActionError = s.voiceSearchUnavailable
                }
            },
        )

        Spacer(Modifier.width(16.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { viewModel.updateSearchQuery(it) },
            placeholder = { Text(s.searchPlaceholder, color = Grey, fontSize = 15.sp) },
            modifier = Modifier.width(240.dp).height(56.dp), // Redus la 240dp pentru a garanta spațiul pe 55"
            shape = RoundedCornerShape(28.dp),
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Grey, modifier = Modifier.size(20.dp)) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF262626),
                unfocusedContainerColor = Color(0xFF1A1A1A),
                focusedBorderColor = Color.White,
                unfocusedBorderColor = Color(0xFF333333),
            ),
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Search
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onSearch = {
                    viewModel.searchMovies(
                        searchQuery,
                        selectedGenre,
                        selectedYear,
                        selectedQuality,
                        selectedRating
                    )
                }
            ),
        )
    }
}

// ─── Buton filtru cu popup ─────────────────────────────────────────────────────
@Composable
private fun FilterButton(
    label: String,
    active: Boolean,
    expanded: Boolean,
    items: List<String>,
    itemLabel: (String) -> String,
    selectedItem: String,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    Box {
        NetflixHeaderButton(text = label, active = active, onClick = onExpand)
        HorizontalSelectionMenu(
            expanded = expanded,
            onDismissRequest = onDismiss,
            items = items,
            selectedItem = selectedItem,
            itemLabel = itemLabel,
            onItemSelected = onSelect,
        )
    }
}

// ─── Dropdown menu principal ───────────────────────────────────────────────────
@Composable
private fun HomeDropdownMenu(
    expanded: Boolean,
    showLangMenu: Boolean,
    langCode: String,
    s: AppStrings,
    onDismiss: () -> Unit,
    onMovies: () -> Unit,
    onSeries: () -> Unit,
    onSettings: () -> Unit,
    onTmdbSettings: () -> Unit,
    onBackup: () -> Unit,
    onFavorites: () -> Unit,
    onHistory: () -> Unit,
    onLangMenu: () -> Unit,
    onLangSelect: (String) -> Unit,
    onAbout: () -> Unit,
    onLogout: () -> Unit,
    onBackFromLang: () -> Unit,
) {
    val danger = Color(0xFFE53935)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(12.dp),
        containerColor = Surface1,
        border = BorderStroke(1.dp, Outline),
        modifier = Modifier.widthIn(min = 200.dp),
    ) {
        if (!showLangMenu) {
            CompactMenuItem(s.movies, Icons.Default.Movie, onMovies)
            CompactMenuItem(s.series, Icons.Default.Tv, onSeries)
            MenuDivider()
            CompactMenuItem(s.myList, Icons.Default.Favorite, onFavorites)
            CompactMenuItem(s.history, Icons.Default.History, onHistory)
            CompactMenuItem(s.torrserverSettings, Icons.Default.Settings, onSettings)
            CompactMenuItem(s.tmdbSettings, Icons.Default.Settings, onTmdbSettings)
            CompactMenuItem(s.backup, Icons.Default.Save, onBackup)
            val context = LocalContext.current
            CompactMenuItem(s.clearPreferredPlayer, Icons.Default.PlayArrow, {
                onDismiss()
                PreferredPlayerStore.clear(context)
            })
            CompactMenuItem(s.changeLanguage, Icons.Default.Language, onLangMenu)
            CompactMenuItem(s.about, Icons.Default.Info, onAbout)
            MenuDivider()
            CompactMenuItem(s.logout, Icons.AutoMirrored.Filled.ExitToApp, onLogout, tint = danger, textColor = danger)
        } else {
            CompactMenuItem(s.back, Icons.AutoMirrored.Filled.ArrowBack, onBackFromLang, tint = Grey, textColor = Grey)
            MenuDivider()
            Translations.forEach { (code, trans) ->
                val current = langCode == code
                CompactMenuItem(
                    text = trans.langName,
                    icon = if (current) Icons.Default.Check else null,
                    onClick = { onLangSelect(code) },
                    textColor = if (current) SoftBlue else TextPrimary,
                )
            }
        }
    }
}

/**
 * 36dp menu row. Material's DropdownMenuItem is 48dp with 24dp icons and 16sp text, which on
 * a 540dp-tall TV made the overflow menu fill most of the screen.
 */
@Composable
private fun CompactMenuItem(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    tint: Color = SoftBlue,
    textColor: Color = TextPrimary,
) {
    DropdownMenuItem(
        text = { Text(text, color = textColor, fontSize = 14.sp, maxLines = 1) },
        onClick = onClick,
        leadingIcon = icon?.let { { Icon(it, null, tint = tint, modifier = Modifier.size(18.dp)) } }
            ?: { Spacer(Modifier.size(18.dp)) },
        modifier = Modifier.height(36.dp),
        contentPadding = PaddingValues(horizontal = 14.dp),
    )
}

@Composable
private fun MenuDivider() {
    HorizontalDivider(color = Outline, modifier = Modifier.padding(vertical = 4.dp))
}

/** Dialog text button with a visible D-pad focus state (white pill, dark text). */
