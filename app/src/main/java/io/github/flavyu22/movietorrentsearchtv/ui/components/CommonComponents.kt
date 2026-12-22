package io.github.flavyu22.movietorrentsearchtv.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.focusable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type


import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SoftBlue
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Outline
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Quality1080
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Quality4K
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Quality720
import io.github.flavyu22.movietorrentsearchtv.ui.theme.RatingGold
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface2
import io.github.flavyu22.movietorrentsearchtv.ui.theme.TextMuted
import io.github.flavyu22.movietorrentsearchtv.ui.theme.TextPrimary
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Star
import io.github.flavyu22.movietorrentsearchtv.config.RemoteHosts
import io.github.flavyu22.movietorrentsearchtv.util.RemoteUrlPolicy

// ─── Focus Effect Helper (simplificat) ────────────────────────────────────────
// Un singur inel ALB în jurul elementului focalizat. Fără dublu-glow colorat —
// era costisitor pe TV-uri entry-level și încurca vizual. Borderul alb simplify
// este suficient de vizibil pe orice panou TV și are cost GPU minim.
private fun Modifier.focusGlow(isFocused: Boolean, @Suppress("UNUSED_PARAMETER") color: Color) = this.drawBehind {
    if (isFocused) {
        val pad = 3.dp.toPx()
        val stroke = 3.dp.toPx()
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(-pad, -pad),
            size = Size(size.width + pad * 2f, size.height + pad * 2f),
            cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
            style = Stroke(width = stroke)
        )
    }
}

private val MoviePosterShape = RoundedCornerShape(12.dp)
private val PosterPlaceholderBrush =
    Brush.verticalGradient(listOf(Color(0xFF222222), Color(0xFF111111)))
private val PosterFooterBrush =
    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.95f)))

/**
 * Poster URLs can be restored from old local history as well as current APIs. Keep Coil away
 * from loopback/LAN and credential-bearing URLs even if those persisted values predate the
 * catalogue sanitizers.
 */
internal fun validatedPosterUrl(value: String?): String? =
    RemoteUrlPolicy.allowlistedHttps(
        value,
        RemoteHosts.catalogueImageHostSuffixes,
        upgradeCleartext = true,
    )

/** Picks the first poster candidate that is both non-empty and allowed by the URL policy. */
internal fun preferredPosterUrl(vararg candidates: String?): String? =
    candidates.firstNotNullOfOrNull(::validatedPosterUrl)

/**
 * Poster tier for catalogue grids — pass the candidates in medium → large → small order.
 *
 * A grid card decodes artwork into a fixed ~300x450 box (220x330 on low-RAM devices), so the
 * medium tier is the largest artwork it can ever display. Preferring the large tier made every
 * card download full-size artwork: YTS publishes an 800x1200 `large_cover_image` next to a
 * 400x600 `medium_cover_image`, i.e. ~4x the bytes and ~4x the JPEG decode work per card for
 * pixels the card downsamples away. The large/small fallbacks keep sources that publish no
 * medium tier (EZTV episode stills) on exactly the artwork they already used.
 *
 * Every grid call site must go through this helper: Coil keys its memory cache on the resolved
 * URL *and* the requested size, so a prefetch that resolves a different tier than the card
 * downloads artwork the card will never use.
 */
internal fun gridPosterUrl(medium: String?, large: String?, small: String?): String? =
    preferredPosterUrl(medium, large, small)

// ─── Netflix Header Button (Ultra-Pro) ────────────────────────────────────────
@Composable
fun NetflixHeaderButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    icon: ImageVector? = null,
    /** One line in a narrow pane; blank [text] leaves only the icon. */
    compact: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    // FOCUS SIMPLU: fără scale animat — doar culoarea/borderul schimbă la focus.

    Button(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            containerColor = when {
                isFocused -> Color.White
                active    -> SoftBlue.copy(alpha = 0.22f)
                else      -> Surface2
            }
        ),
        contentPadding = PaddingValues(horizontal = if (compact) 10.dp else 18.dp, vertical = 8.dp),
        shape = RoundedCornerShape(10.dp),
        border = if (isFocused) null else BorderStroke(1.dp, Outline),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp)
    ) {
        icon?.let {
            Icon(it, null, modifier = Modifier.size(20.dp), tint = if (isFocused) Color.Black else Color.White)
            if (text.isNotEmpty()) Spacer(Modifier.width(if (compact) 6.dp else 10.dp))
        }
        if (text.isNotEmpty()) {
            Text(
                text,
                color = if (isFocused) Color.Black else TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 14.sp else 16.sp,
                maxLines = if (compact) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ─── Horizontal Selection Menu (Ultra-Pro) ───────────────────────────────────
@Composable
fun HorizontalSelectionMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<String>,
    selectedItem: String,
    itemLabel: (String) -> String = { it },
    onItemSelected: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val focusItem = selectedItem.takeIf { it in items } ?: items.firstOrNull()
    LaunchedEffect(expanded, focusItem, items) {
        if (expanded && focusItem != null) {
            listState.scrollToItem(items.indexOf(focusItem).coerceAtLeast(0))
        }
    }

    AnimatedVisibility(
        visible = expanded,
        enter = fadeIn(animationSpec = tween(150)) + expandVertically(animationSpec = tween(150)),
        exit = fadeOut(animationSpec = tween(100)) + shrinkVertically(animationSpec = tween(100))
    ) {
        Popup(
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true),
            alignment = Alignment.TopCenter,
            offset = IntOffset(0, 80)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp).focusGlow(true, SoftBlue),
                color = Color(0xFF1A1A1A).copy(alpha = 0.98f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                tonalElevation = 8.dp
            ) {
                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(items, key = { it }) { item ->
                        val isSelected = item == selectedItem
                        val itemFocusRequester = remember { FocusRequester() }
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()

                        Surface(
                            onClick = { onItemSelected(item) },
                            interactionSource = interactionSource,
                            modifier = Modifier.focusRequester(itemFocusRequester),
                            color = when {
                                isFocused  -> Color.White
                                isSelected -> SoftBlue.copy(alpha = 0.25f)
                                else       -> Color.Transparent
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = if (isSelected && !isFocused) BorderStroke(1.5.dp, SoftBlue) else null,
                        ) {
                            Text(
                                text = itemLabel(item),
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                color = when {
                                    isFocused  -> Color.Black
                                    isSelected -> SoftBlue
                                    else       -> Color.White
                                },
                                fontSize = 17.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            )
                        }

                        if (item == focusItem && expanded) {
                            LaunchedEffect(item, expanded) {
                                androidx.compose.runtime.withFrameNanos { }
                                runCatching { itemFocusRequester.requestFocus() }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─── Movie Poster Card (Ultra-Pro with Glow) ──────────────────────────────────
@Composable
fun MoviePosterCard(
    title: String?,
    imageRequest: ImageRequest,
    isFocused: Boolean,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    isSeries: Boolean = false,
    label: String = "",
    year: String? = null,
    genre: String? = null,
    quality: String? = null,
    rating: Double? = null,
    fallbackTitle: String = "Movie",
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
) {
    var imageLoadingError by remember(imageRequest) { mutableStateOf(false) }
    val hasPoster = remember(imageRequest) {
        imageRequest.data.toString().let { it.isNotBlank() && it != "null" }
    }

    val accessibilityDescription = remember(title, label, year, genre, quality, fallbackTitle) {
        listOfNotNull(
            title?.takeIf(String::isNotBlank) ?: fallbackTitle,
            label.takeIf(String::isNotBlank),
            year?.takeIf(String::isNotBlank),
            genre?.takeIf(String::isNotBlank),
            quality?.takeIf(String::isNotBlank),
                ).joinToString(", ")
    }

    // TV remote-first: make each poster an explicit, always-focusable target so
    // the LazyVerticalGrid receives D-pad focus on every card (DPAD_CENTER then
    // fires Surface.onClick). Without focusable(), some OEM TV firmware skips
    // posters and series rows become unreachable by remote.
    // FIX: pass the SHARED interactionSource — without it focusable() creates an
    // internal source, `isFocused` (collectIsFocusedAsState) never becomes true,
    // and the focus glow/border/scale never render (focus looks invisible).
    // FIX #2 (single click): on Android TV the first DPAD_CENTER/ENTER key event is
    // consumed by the focus system, so a focused card needs a *second* press to fire
    // Surface.onClick. Intercept the select key here and trigger onClick() directly
    // so a single press opens the movie/series details.
    val tvFocusable: Modifier = modifier
        .onKeyEvent { keyEvent ->
            val isSelectPress = keyEvent.type == KeyEventType.KeyUp &&
                (keyEvent.key == Key.DirectionCenter ||
                    keyEvent.key == Key.Enter ||
                    keyEvent.key == Key.NumPadEnter ||
                    keyEvent.key == Key.ButtonA ||
                    keyEvent.key == Key.ButtonSelect)
            if (isSelectPress) {
                onClick()
                true
            } else {
                false
            }
        }
        .focusable(interactionSource = interactionSource)

    // Outer Surface is the (transparent) focus/click target, exactly as before; the poster
    // carries the focus ring and the caption below is always visible, so the grid reads
    // like a catalogue instead of a wall of artwork. Every height here is fixed: focus
    // never resizes a lazy-grid item.
    // indication = null: the poster ring is the focus indicator; Surface's default state
    // layer painted a grey block behind the caption of the focused card.
    Box(
        modifier = tvFocusable
            .fillMaxWidth()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityDescription
            },
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        clip = true
                        shape = MoviePosterShape
                    }
                    .background(PosterPlaceholderBrush)
            ) {
                if (!imageLoadingError && hasPoster) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        onError = { imageLoadingError = true }
                    )
                }

                if (imageLoadingError || !hasPoster) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize().padding(14.dp)
                    ) {
                        Icon(
                            Icons.Default.Movie,
                            contentDescription = null,
                            tint = TextMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        if (!title.isNullOrBlank()) {
                            Text(
                                title,
                                color = Grey,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Discreet overlays: the content type only when it is NOT the default
                // (a "MOVIE" stamp on every card was noise). No quality pill: only some catalogue
                // sources ship torrents with the film, so it appeared on random cards only.
                if (isSeries && label.isNotEmpty()) {
                    PosterPill(
                        text = label.uppercase(),
                        textColor = SoftBlue,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    )
                }

                // Focus ring drawn inside the clipped poster: one stroke, no offscreen layer.
                Box(
                    Modifier
                        .matchParentSize()
                        .border(
                            if (isFocused) BorderStroke(3.dp, Color.White) else BorderStroke(1.dp, Outline),
                            MoviePosterShape
                        )
                )
            }

            // Caption: title + "year · genre" + rating. Fixed line heights.
            Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp, end = 2.dp)) {
                Text(
                    text = title?.takeIf(String::isNotBlank) ?: fallbackTitle,
                    color = if (isFocused) Color.White else TextPrimary.copy(alpha = 0.88f),
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.height(16.dp).padding(top = 1.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val meta = listOfNotNull(
                        year?.takeIf(String::isNotBlank),
                        genre?.takeIf(String::isNotBlank),
                    ).joinToString(" · ")
                    Text(
                        text = meta,
                        color = Grey,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    rating?.takeIf { it > 0.0 }?.let { r ->
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            Icons.Default.Star,
                            contentDescription = null,
                            tint = RatingGold,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = String.format(java.util.Locale.US, "%.1f", r),
                            color = TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

/** Small translucent label laid over artwork (series marker, release quality). */
@Composable
private fun PosterPill(text: String, textColor: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
        )
    }
}

/** "2160p x265" -> "4K", "1080p" -> "1080p"; anything else is not worth a pill. */
internal fun qualityShortLabel(quality: String?): String? {
    val q = quality?.lowercase() ?: return null
    return when {
        q.contains("2160") || q.contains("4k") || q.contains("uhd") -> "4K"
        q.contains("1080") -> "1080p"
        q.contains("720") -> "720p"
        else -> null
    }
}

// ─── Centered Loading Indicator (Pro Shimmer Style) ──────────────────────────
@Composable
fun CenteredLoadingIndicator(
    message: String = "Loading…",
    color: Color = SoftBlue,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "loader")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = LinearOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "alpha"
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .graphicsLayer { this.alpha = alpha }
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                    contentDescription = message
                }
        ) {
            CircularProgressIndicator(
                color = color, 
                strokeWidth = 5.dp,
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(message, color = color,
                 fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 2.sp)
        }
    }
}

@Composable
fun TorrserverProcessingBanner(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.semantics {
            liveRegion = LiveRegionMode.Polite
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            contentDescription = message
        },
        color = Color(0xFF222222),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, SoftBlue.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(color = SoftBlue, modifier = Modifier.size(18.dp), strokeWidth = 2.5.dp)
            Spacer(Modifier.width(12.dp))
            // weight(fill = false) hands the text the space left over after the spinner
            // instead of letting it measure to its intrinsic width and overflow the pane.
            // fill = false keeps the banner hugging short labels in every locale.
            Text(
                message,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
fun NetflixPaginationButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFocused) Color.White else Color(0xFF222222),
            disabledContainerColor = Color(0xFF111111)
        ),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 8.dp)
    ) {
        Text(text, color = if (isFocused) Color.Black else if (enabled) Color.White else Color.Gray,
             fontWeight = FontWeight.Bold)
    }
}

@Composable
fun NetflixDialogButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Button(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFocused) Color.White else Color(0xFF333333)
        ),
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(text, color = if (isFocused) Color.Black else Color.White, fontWeight = FontWeight.Bold)
    }
}

// ─── Quality Badge (MovieDetails) ───────────────────────────────────────────
/** "1080P" → "1080p": compiled once instead of on every badge composition. */
private val RESOLUTION_SUFFIX = Regex("(?i)(\\d{3,4})P\\b")

@Composable
fun QualityBadge(quality: String) {
    // Colour follows the resolution, whatever codec suffix the release carries
    // ("2160p x265", "1080p", "720p WEBRip"); the old exact-match lookup left most
    // releases grey and the badge colours looked random.
    //
    // Colour and display text depend on `quality` alone, so both are remembered per value.
    // The badge sits in every torrent row and the row recomposes on each D-pad focus move;
    // previously every such pass lowercased the label and compiled a fresh Regex. The badge
    // no longer takes the row's focus flag (it never used it), so Compose skips it entirely
    // when only focus changes.
    val color = remember(quality) {
        when (qualityShortLabel(quality)) {
            "4K" -> Quality4K
            "1080p" -> Quality1080
            "720p" -> Quality720
            else -> Grey
        }
    }
    val label = remember(quality) { quality.replace(RESOLUTION_SUFFIX, "$1p") }

    // Compact by design: the badge sits in the torrent row's meta line, so its line box is
    // pinned to 11sp. Without it the badge inherits the theme's 24sp line height and alone
    // inflates every row to 57dp, which is what kept the 6th magnet link off-screen.
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun FocusableIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tintNormal: Color = Color.White,
    tintFocused: Color = Color.Black
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier.size(48.dp),
        shape = CircleShape,
        color = if (isFocused) Color.White else Color.Transparent,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isFocused) tintFocused else tintNormal,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}
