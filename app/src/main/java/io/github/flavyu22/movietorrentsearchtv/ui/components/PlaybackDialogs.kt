package io.github.flavyu22.movietorrentsearchtv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.flavyu22.movietorrentsearchtv.data.library.PlaybackProgress
import io.github.flavyu22.movietorrentsearchtv.model.AppStrings
import io.github.flavyu22.movietorrentsearchtv.playback.PlaybackFailure
import io.github.flavyu22.movietorrentsearchtv.playback.TorrentVideoFile
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Outline
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SoftBlue
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface1
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Surface2
import java.util.Locale

/** Offers to continue a film or an episode from [positionMs]. */
@Composable
fun ResumeDialog(
    positionMs: Long,
    s: AppStrings,
    onResume: () -> Unit,
    onStartOver: () -> Unit,
    onDismiss: () -> Unit,
) {
    val resumeFocus = remember { FocusRequester() }
    PlaybackDialog(onDismiss, resumeFocus) {
        DialogTitle(s.resumeTitle)
        Row(
            modifier = Modifier.padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NetflixDialogButton(
                s.resumeFrom.format(formatPosition(positionMs)),
                Modifier.focusRequester(resumeFocus),
                onResume,
            )
            NetflixDialogButton(s.startOver, onClick = onStartOver)
        }
    }
}

/**
 * Lists the episodes of a pack. The focus starts on the one to watch next: the last one opened,
 * or the one after it when that was finished.
 */
@Composable
fun EpisodePickerDialog(
    files: List<TorrentVideoFile>,
    s: AppStrings,
    progress: List<PlaybackProgress> = emptyList(),
    episodeNames: suspend (season: Int) -> Map<Int, String> = { emptyMap() },
    onSelect: (TorrentVideoFile) -> Unit,
    onDismiss: () -> Unit,
) {
    val nextFocus = remember(files) { FocusRequester() }
    val watched = remember(files, progress) {
        val byKey = progress.associateBy { it.itemKey }
        files.map { byKey[PlaybackProgress.itemKey(it, isSeries = true)] }
    }
    val next = remember(files) { nextToWatch(watched) }
    val names = remember(files) { mutableStateMapOf<Pair<Int, Int>, String>() }
    LaunchedEffect(files) {
        files.mapNotNull { it.episode?.first }.distinct().forEach { season ->
            episodeNames(season).forEach { (number, name) -> names[season to number] = name }
        }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (next - 1).coerceAtLeast(0))
    PlaybackDialog(onDismiss, nextFocus) {
        DialogTitle(s.chooseEpisode)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(files, key = { index, _ -> index }) { index, file ->
                EpisodeRow(
                    file = file,
                    episodeName = file.episode?.let(names::get),
                    progress = watched[index],
                    s = s,
                    modifier = if (index == next) Modifier.focusRequester(nextFocus) else Modifier,
                    onClick = { onSelect(file) },
                )
            }
        }
    }
}

/** The whole description of a title. */
@Composable
fun DescriptionDialog(title: String, text: String, s: AppStrings, onDismiss: () -> Unit) {
    val closeFocus = remember { FocusRequester() }
    PlaybackDialog(onDismiss, closeFocus) {
        DialogTitle(title)
        Text(
            text = text,
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(vertical = 14.dp)
                .verticalScroll(rememberScrollState()),
        )
        NetflixDialogButton(s.close, Modifier.focusRequester(closeFocus), onDismiss)
    }
}

/** Says why TorrServer could not play the torrent, and what can be done about it. */
@Composable
fun PlaybackFailureDialog(
    reason: PlaybackFailure,
    s: AppStrings,
    onRetry: () -> Unit,
    onOpenElsewhere: () -> Unit,
    onDismiss: () -> Unit,
) {
    val retryFocus = remember { FocusRequester() }
    PlaybackDialog(onDismiss, retryFocus) {
        DialogTitle(s.playbackFailedTitle)
        Text(
            text = when (reason) {
                PlaybackFailure.SERVER_UNREACHABLE -> s.playbackServerUnreachable
                PlaybackFailure.AUTH_REQUIRED -> s.serverLoginRequired
                PlaybackFailure.SERVER_ERROR -> s.playbackServerError
                PlaybackFailure.NO_PEERS -> s.playbackNoPeers
                PlaybackFailure.NO_VIDEO_FILE -> s.playbackNoVideo
            },
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            modifier = Modifier.padding(vertical = 14.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NetflixDialogButton(s.retry, Modifier.focusRequester(retryFocus), onRetry)
            NetflixDialogButton(s.openInOtherApp, onClick = onOpenElsewhere)
            NetflixDialogButton(s.close, onClick = onDismiss)
        }
    }
}

@Composable
private fun PlaybackDialog(
    onDismiss: () -> Unit,
    initialFocus: FocusRequester,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .padding(24.dp)
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .heightIn(max = 460.dp),
            shape = RoundedCornerShape(16.dp),
            color = Surface1,
            border = BorderStroke(1.dp, Outline),
        ) {
            Column(Modifier.padding(20.dp)) { content() }
        }
        LaunchedEffect(initialFocus) {
            // A list row can be composed a frame or two after the dialog itself.
            repeat(10) {
                withFrameNanos { }
                if (runCatching { initialFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            }
        }
    }
}

@Composable
private fun DialogTitle(text: String) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun EpisodeRow(
    file: TorrentVideoFile,
    episodeName: String?,
    progress: PlaybackProgress?,
    s: AppStrings,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val primary = if (isFocused) Color.Black else Color.White
    val secondary = if (isFocused) Color.DarkGray else Grey
    // The first folder is the torrent's own name, the same for every file.
    val shortPath = remember(file) { file.path.substringAfter('/') }
    val episode = file.episode?.let { (season, number) ->
        listOfNotNull(s.seasonLabel.format(season), s.episodeLabel.format(number), episodeName)
            .joinToString(" · ")
    }
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        interactionSource = interactionSource,
        shape = RoundedCornerShape(8.dp),
        color = if (isFocused) Color.White else Surface2,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = episode ?: shortPath,
                    color = primary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episode != null) {
                    Text(
                        text = file.name,
                        color = secondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (progress?.finished == true) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = s.watched,
                    tint = secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(formatFileSize(file.size), color = secondary, fontSize = 13.sp)
        }
        val fraction = progress?.watchedFraction ?: 0f
        if (fraction > 0f && progress?.finished == false) {
            // Surface gives its children its own minimum size, so the bar needs a box around it.
            Box(contentAlignment = Alignment.BottomStart) {
                Box(Modifier.fillMaxWidth(fraction).height(3.dp).background(SoftBlue))
            }
        }
    }
}

/** Index in the list of the episode to watch next; [progress] holds one entry per file. */
internal fun nextToWatch(progress: List<PlaybackProgress?>): Int {
    val last = progress.withIndex().filter { it.value != null }.maxByOrNull { it.value!!.updatedAt }
        ?: return 0
    return if (last.value!!.finished) minOf(last.index + 1, progress.lastIndex) else last.index
}

internal fun formatPosition(positionMs: Long): String {
    val seconds = positionMs / 1_000L
    val hours = seconds / 3_600L
    val minutes = seconds / 60L % 60L
    return if (hours > 0L) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds % 60L)
    else String.format(Locale.US, "%d:%02d", minutes, seconds % 60L)
}

private fun formatFileSize(bytes: Long): String {
    val megabytes = bytes / (1024.0 * 1024.0)
    return if (megabytes >= 1024) String.format(Locale.US, "%.1f GB", megabytes / 1024)
    else String.format(Locale.US, "%.0f MB", megabytes)
}
