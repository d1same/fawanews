package sc.fawanews.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sc.fawanews.app.R
import sc.fawanews.app.ui.theme.PlexColors
import java.util.Locale

@Composable
fun UpdateAvailableDialog(
    versionName: String,
    releaseNotes: String?,
    downloading: Boolean,
    downloadedBytes: Long,
    totalBytes: Long,
    awaitingPermission: Boolean,
    error: String?,
    tvMode: Boolean,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
) {
    val updateFocus = remember { FocusRequester() }
    val progress = if (totalBytes > 0L) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = { if (!downloading) onLater() },
        containerColor = PlexColors.card,
        titleContentColor = PlexColors.textPrimary,
        textContentColor = PlexColors.textPrimary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.update_title),
                    fontWeight = FontWeight.Bold,
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = PlexColors.accent.copy(alpha = 0.16f),
                    border = BorderStroke(0.75.dp, PlexColors.accent.copy(alpha = 0.6f)),
                ) {
                    Text(
                        text = "v$versionName",
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = PlexColors.accentBright,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    error != null -> {
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                    awaitingPermission -> {
                        Text(
                            stringResource(R.string.update_permission_hint),
                            color = PlexColors.textSecondary,
                        )
                    }
                    downloading -> {
                        val label = if (progress != null) {
                            val pct = (progress * 100).toInt()
                            stringResource(
                                R.string.update_downloading_progress,
                                pct,
                                formatMegabytes(downloadedBytes),
                                formatMegabytes(totalBytes),
                            )
                        } else {
                            stringResource(R.string.update_downloading)
                        }
                        Text(label, color = PlexColors.textSecondary)
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                                color = PlexColors.accent,
                                trackColor = PlexColors.divider,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = PlexColors.accent,
                                trackColor = PlexColors.divider,
                            )
                        }
                    }
                    else -> {
                        Text(
                            stringResource(R.string.update_body, versionName),
                            color = PlexColors.textSecondary,
                        )
                        if (!releaseNotes.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = PlexColors.canvas,
                                border = BorderStroke(0.75.dp, PlexColors.divider),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 160.dp),
                            ) {
                                Text(
                                    text = releaseNotes,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .padding(10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PlexColors.textPrimary.copy(alpha = 0.88f),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val confirmInteraction = remember { MutableInteractionSource() }
            val confirmFocused by confirmInteraction.collectIsFocusedAsState()
            Button(
                onClick = onUpdate,
                enabled = !downloading,
                interactionSource = confirmInteraction,
                border = if (confirmFocused && tvMode) {
                    BorderStroke(TvFocusStyles.focusBorder, TvFocusStyles.focusGlow)
                } else {
                    null
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = PlexColors.accent,
                    contentColor = PlexColors.canvas,
                ),
                modifier = Modifier.then(
                    if (tvMode) {
                        Modifier
                            .focusRequester(updateFocus)
                            .tvClickOnCenter(onUpdate)
                    } else {
                        Modifier
                    },
                ),
            ) {
                if (downloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = PlexColors.canvas,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(
                        if (error != null) {
                            stringResource(R.string.retry)
                        } else {
                            stringResource(R.string.update_install)
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        dismissButton = {
            val dismissInteraction = remember { MutableInteractionSource() }
            val dismissFocused by dismissInteraction.collectIsFocusedAsState()
            TextButton(
                onClick = onLater,
                enabled = !downloading,
                interactionSource = dismissInteraction,
                border = if (dismissFocused && tvMode) {
                    BorderStroke(TvFocusStyles.focusBorder, TvFocusStyles.focusGlow)
                } else {
                    null
                },
                modifier = Modifier
                    .padding(end = 4.dp)
                    .then(if (tvMode) Modifier.tvClickOnCenter(onLater) else Modifier),
            ) {
                Text(
                    stringResource(R.string.update_later),
                    color = if (dismissFocused) PlexColors.accentBright else PlexColors.textSecondary,
                )
            }
        },
    )
    if (tvMode) {
        LaunchedEffect(Unit) {
            runCatching { updateFocus.requestFocus() }
        }
    }
}

private fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / (1024.0 * 1024.0))
