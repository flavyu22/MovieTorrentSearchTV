package io.github.flavyu22.movietorrentsearchtv.ui.screens

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.flavyu22.movietorrentsearchtv.model.AppStrings
import io.github.flavyu22.movietorrentsearchtv.ui.OptimizedTorrserverDialog
import io.github.flavyu22.movietorrentsearchtv.ui.theme.SoftBlue
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import io.github.flavyu22.movietorrentsearchtv.viewmodel.MovieViewModel
import io.github.flavyu22.movietorrentsearchtv.viewmodel.TorrserverViewModel
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
private fun DialogActionButton(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    TextButton(
        onClick = onClick,
        modifier = modifier,
        interactionSource = interaction,
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (focused) Color.White else Color.Transparent,
        ),
    ) {
        Text(text, color = if (focused) Color.Black else color, fontWeight = FontWeight.SemiBold)
    }
}

// ─── Dialog Torrserver Settings ────────────────────────────────────────────────
@Composable
internal fun TorrserverSettingsDialog(
    s: AppStrings,
    onDismiss: () -> Unit,
) {
    val torrserverViewModel: TorrserverViewModel = viewModel()
    val config by torrserverViewModel.config.collectAsStateWithLifecycle()

    // TorrserverViewModel persists the selection itself and MovieViewModel observes the same
    // preference, so nothing is written from here. The previous unconditional
    // `saveTorrserverAddress(config.primaryAddress)` ran every time the dialog opened: with no
    // server configured it stored an explicit "disabled" revision (turning auto-discovery off
    // for good) and it could wipe an address auto-discovery had just found.
    LaunchedEffect(config.primaryAddress) {
        if (config.primaryAddress.isNotEmpty()) {
            torrserverViewModel.testConnection(config.primaryAddress)
        }
    }

    OptimizedTorrserverDialog(
        s = s,
        torrserverViewModel = torrserverViewModel,
        onDismiss = onDismiss,
    )
}

@Composable
internal fun TmdbSettingsDialog(
    s: AppStrings,
    currentKey: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var key by remember { mutableStateOf(currentKey) }
    val focusRequester = remember { FocusRequester() }
    // Read-only until OK is pressed: an editable field focused on open pops the IME at once
    // and the D-pad can no longer reach Save/Cancel (same trap the login screen had).
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val saveFocus = remember { FocusRequester() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.tmdbSettings, color = Color.White) },
        text = {
            Column {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("API Key", color = Color.Gray) },
                    readOnly = !editing,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { if (!it.isFocused) editing = false }
                        .onPreviewKeyEvent { event ->
                            val ok = event.key == Key.DirectionCenter || event.key == Key.Enter ||
                                event.key == Key.NumPadEnter
                            // A text field swallows DPAD_DOWN, so Save/Cancel were unreachable.
                            if (event.key == Key.DirectionDown && event.type == KeyEventType.KeyDown) {
                                editing = false
                                keyboard?.hide()
                                // Generic focus search finds nothing below the field inside
                                // AlertDialog, so jump to Save explicitly.
                                runCatching { saveFocus.requestFocus() }
                                true
                            } else if (!editing && ok) {
                                if (event.type == KeyEventType.KeyUp) {
                                    editing = true
                                    keyboard?.show()
                                }
                                true
                            } else {
                                false
                            }
                        },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = SoftBlue,
                    )
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    s.tmdbKeyHint,
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            DialogActionButton(s.save, SoftBlue, Modifier.focusRequester(saveFocus)) { onSave(key); onDismiss() }
        },
        dismissButton = {
            DialogActionButton(s.cancel, Color.Gray, onClick = onDismiss)
        },
        containerColor = Color(0xFF1A1A1A),
    )

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }
}
