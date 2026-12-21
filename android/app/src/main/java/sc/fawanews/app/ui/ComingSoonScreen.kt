package sc.fawanews.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import sc.fawanews.app.R
import sc.fawanews.app.data.formatDetailedCountdown
import sc.fawanews.app.ui.components.FawaIcon
import sc.fawanews.app.ui.components.FawaIconSizes
import sc.fawanews.app.ui.theme.PlexColors

@Composable
fun ComingSoonScreen(
    title: String,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    isRefreshing: Boolean = false,
    tvMode: Boolean = false,
    leagueLabel: String? = null,
    kickoffEpochMillis: Long? = null,
    localTimeLabel: String? = null,
    imageUrl: String? = null,
    channelCount: Int = 1,
) {
    val refreshFocus = remember { FocusRequester() }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        if (tvMode) {
            refreshFocus.requestFocus()
        }
    }

    LaunchedEffect(kickoffEpochMillis) {
        if (kickoffEpochMillis == null) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val countdown = formatDetailedCountdown(kickoffEpochMillis, nowMillis)

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(PlexColors.cardArtworkTop, PlexColors.canvas, Color.Black),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (!imageUrl.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.94f),
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(if (tvMode) 88.dp else 72.dp),
                ) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
            }

            Surface(
                color = PlexColors.comingSoonSurface,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, PlexColors.comingSoonAmber.copy(alpha = 0.7f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FawaIcon(
                        Icons.Default.Schedule,
                        contentDescription = null,
                        tint = PlexColors.comingSoonAmber,
                        size = 16.dp,
                    )
                    Text(
                        text = stringResource(R.string.coming_soon_badge),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = PlexColors.comingSoonAmber,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = PlexColors.textPrimary,
                textAlign = TextAlign.Center,
            )

            val subtitleMeta = listOfNotNull(
                leagueLabel?.takeIf { it.isNotBlank() && it != "Other" },
                localTimeLabel?.let { stringResource(R.string.scheduled_for, it) },
            ).joinToString(" · ")
            if (subtitleMeta.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    subtitleMeta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = PlexColors.accentBright,
                    textAlign = TextAlign.Center,
                )
            }

            if (countdown != null) {
                Spacer(Modifier.height(18.dp))
                Surface(
                    color = PlexColors.card,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, PlexColors.divider),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.starts_in_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = PlexColors.textSecondary,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = countdown,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = PlexColors.textPrimary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = if (channelCount > 1) {
                    stringResource(R.string.stream_waiting_body_multi, channelCount)
                } else {
                    stringResource(R.string.stream_waiting_body)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = PlexColors.textSecondary,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(28.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StreamActionButton(
                    label = stringResource(R.string.check_now),
                    primary = true,
                    loading = isRefreshing,
                    modifier = Modifier
                        .then(if (tvMode) Modifier.focusRequester(refreshFocus) else Modifier),
                    onClick = onRefresh,
                )
                StreamActionButton(
                    label = stringResource(R.string.back),
                    primary = false,
                    loading = false,
                    onClick = onBack,
                )
            }
        }
    }
}

@Composable
private fun StreamActionButton(
    label: String,
    primary: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)

    if (primary) {
        Button(
            onClick = onClick,
            enabled = !loading,
            modifier = modifier
                .focusable(interactionSource = interaction)
                .tvClickOnCenter(onClick),
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = PlexColors.accent,
                contentColor = Color(0xFF0B1216),
                disabledContainerColor = PlexColors.accent.copy(alpha = 0.45f),
                disabledContentColor = Color(0xFF0B1216).copy(alpha = 0.7f),
            ),
            border = if (focused) {
                BorderStroke(TvFocusStyles.focusBorder, TvFocusStyles.focusGlow)
            } else {
                null
            },
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color(0xFF0B1216),
                    strokeWidth = 2.dp,
                )
            } else {
                FawaIcon(
                    Icons.Default.Refresh,
                    contentDescription = null,
                    tint = Color(0xFF0B1216),
                    size = FawaIconSizes.standard,
                )
            }
            Text(
                label,
                modifier = Modifier.padding(start = 8.dp),
                fontWeight = FontWeight.SemiBold,
            )
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier
                .focusable(interactionSource = interaction)
                .tvClickOnCenter(onClick),
            shape = shape,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = PlexColors.textPrimary,
            ),
            border = BorderStroke(
                width = if (focused) TvFocusStyles.focusBorder else 1.dp,
                color = if (focused) TvFocusStyles.focusGlow else PlexColors.divider,
            ),
        ) {
            Text(label, color = PlexColors.textPrimary)
        }
    }
}
