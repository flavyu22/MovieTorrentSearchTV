package io.github.flavyu22.movietorrentsearchtv.ui.screens

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.material.icons.filled.Check
import android.content.ClipData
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
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import io.github.flavyu22.movietorrentsearchtv.model.*
import io.github.flavyu22.movietorrentsearchtv.data.library.PlaybackProgress
import io.github.flavyu22.movietorrentsearchtv.ui.components.HorizontalSelectionMenu
import io.github.flavyu22.movietorrentsearchtv.ui.components.NetflixHeaderButton
import io.github.flavyu22.movietorrentsearchtv.ui.components.QualityBadge
import io.github.flavyu22.movietorrentsearchtv.ui.components.TorrserverProcessingBanner
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SoftBlue
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Outline
import io.github.flavyu22.movietorrentsearchtv.ui.theme.PeerAmber
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SeedGreen
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface1
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface2
import io.github.flavyu22.movietorrentsearchtv.ui.theme.TextPrimary
import io.github.flavyu22.movietorrentsearchtv.viewmodel.AggregatedTorrentViewModel
import io.github.flavyu22.movietorrentsearchtv.viewmodel.SeasonFilter
import io.github.flavyu22.movietorrentsearchtv.viewmodel.SeasonGrouping
import io.github.flavyu22.movietorrentsearchtv.viewmodel.SeasonListEntry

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

@Composable
internal fun ColumnScope.TorrentResultsColumnOptimized(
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
