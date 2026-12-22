package io.github.flavyu22.movietorrentsearchtv.ui.dialogs

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.flavyu22.movietorrentsearchtv.data.library.LibraryBackupFiles
import io.github.flavyu22.movietorrentsearchtv.model.AppStrings
import io.github.flavyu22.movietorrentsearchtv.ui.components.NetflixDialogButton
import io.github.flavyu22.movietorrentsearchtv.ui.theme.Grey
import io.github.flavyu22.movietorrentsearchtv.viewmodel.MovieViewModel
import io.github.flavyu22.movietorrentsearchtv.viewmodel.MovieViewModel.BackupResult

/** Saves the library to a file and restores it, with the system file picker when there is one. */
@Composable
fun BackupDialog(s: AppStrings, viewModel: MovieViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val result by viewModel.backupResult.collectAsStateWithLifecycle()
    val hasPicker = remember(context) { LibraryBackupFiles.hasFilePicker(context) }
    val exportFocus = remember { FocusRequester() }
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(LibraryBackupFiles.MIME_TYPE),
    ) { uri -> if (uri != null) viewModel.exportBackup(uri) }
    val open = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importBackup(uri) }

    LaunchedEffect(Unit) { exportFocus.requestFocus() }
    DisposableEffect(Unit) { onDispose(viewModel::clearBackupResult) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.backup, color = Color.White, modifier = Modifier.semantics { heading() }) },
        text = {
            Column {
                Text(s.backupText, color = Grey)
                result?.let {
                    Text(
                        text = message(it, s),
                        color = Color.White,
                        modifier = Modifier
                            .padding(top = 14.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NetflixDialogButton(s.backupExport, Modifier.focusRequester(exportFocus)) {
                    if (!hasPicker) viewModel.exportBackup(null)
                    else try {
                        create.launch(viewModel.suggestedBackupName())
                    } catch (_: ActivityNotFoundException) {
                        viewModel.exportBackup(null)
                    }
                }
                NetflixDialogButton(s.backupImport) {
                    if (!hasPicker) viewModel.importBackup(null)
                    else try {
                        // File managers disagree on the type of a .json file; the content is checked.
                        open.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        viewModel.importBackup(null)
                    }
                }
                NetflixDialogButton(s.close, onClick = onDismiss)
            }
        },
        containerColor = Color(0xFF1E1E1E),
    )
}

private fun message(result: BackupResult, s: AppStrings): String = when (result) {
    BackupResult.Saved -> s.backupSaved
    is BackupResult.SavedInApp -> s.backupSavedInApp.format(result.path)
    BackupResult.Restored -> s.backupRestored
    is BackupResult.NotFound -> s.backupNotFound.format(result.folder)
    BackupResult.Invalid -> s.backupInvalid
    BackupResult.Failed -> s.backupFailed
}
