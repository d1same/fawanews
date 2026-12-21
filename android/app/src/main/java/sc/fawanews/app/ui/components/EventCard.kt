package sc.fawanews.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import sc.fawanews.app.R
import sc.fawanews.app.data.EventStatus
import sc.fawanews.app.data.ScheduleItem
import sc.fawanews.app.data.displayTitle
import sc.fawanews.app.data.formatCountdown
import sc.fawanews.app.data.leagueLabel
import sc.fawanews.app.ui.TvFocusStyles
import sc.fawanews.app.ui.rememberTvFocused
import sc.fawanews.app.ui.theme.PlexColors
import sc.fawanews.app.ui.tvClickOnCenter

@Composable
fun EventCard(
    item: ScheduleItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onFocusChange: ((Boolean) -> Unit)? = null,
) {
    val (interactionSource, focused) = rememberTvFocused()
    LaunchedEffect(focused) {
        onFocusChange?.invoke(focused)
    }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.02f else 1f,
        animationSpec = tween(durationMillis = 140),
        label = "cardScale",
    )
    val cardPadding = if (compact) 10.dp else 12.dp
    val titleStyle = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall
    val subtitleStyle = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall
    val corner = if (compact) 12.dp else 16.dp
    val shape = RoundedCornerShape(corner)
    val countdown = if (item.status == EventStatus.COMING_SOON) {
        formatCountdown(item.kickoffEpochMillis)
    } else {
        null
    }

    Card(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .scale(scale)
            .tvClickOnCenter(onClick),
        shape = shape,
        border = BorderStroke(
            width = if (focused) TvFocusStyles.focusBorder else 1.dp,
            color = if (focused) {
                TvFocusStyles.focusGlow
            } else {
                PlexColors.divider.copy(alpha = 0.65f)
            },
        ),
        colors = CardDefaults.cardColors(
            containerColor = if (focused) PlexColors.cardElevated else PlexColors.card,
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (focused) 12.dp else 2.dp,
        ),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(topStart = corner, topEnd = corner))
                    .background(
                        Brush.verticalGradient(
                            listOf(PlexColors.cardArtworkTop, PlexColors.cardArtworkBottom),
                        ),
                    ),
            ) {
                if (item.isLive) {
                    // Sports cards use square league emblems: frame cleanly without clipping logos
                    // or flashing bright white rectangles in dark mode.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        when (item.status) {
                                            EventStatus.LIVE -> PlexColors.liveRed.copy(alpha = 0.14f)
                                            EventStatus.COMING_SOON -> PlexColors.comingSoonAmber.copy(alpha = 0.14f)
                                            else -> PlexColors.accent.copy(alpha = 0.10f)
                                        },
                                        Color.Transparent,
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (item.imageUrl != null) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color.White.copy(alpha = 0.94f),
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .fillMaxHeight(0.66f)
                                    .aspectRatio(1f),
                            ) {
                                AsyncImage(
                                    model = item.imageUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(6.dp),
                                )
                            }
                        }
                    }
                } else {
                    // News cards have true 16:9 editorial imagery.
                    AsyncImage(
                        model = item.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Black.copy(alpha = 0.12f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.55f),
                                    ),
                                ),
                            ),
                    )
                }

                // Top-left status badge
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EventStatusBadge(
                        status = item.status,
                        countdown = countdown,
                    )
                }

                // Top-right channel / multi-source badge
                item.channelBadge?.let { badge ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        color = PlexColors.badgeOverlay,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, PlexColors.accent.copy(alpha = 0.45f)),
                    ) {
                        Text(
                            text = badge.uppercase(),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = PlexColors.accentBright,
                        )
                    }
                }

                if (focused) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        TvFocusStyles.focusGlow.copy(alpha = 0.18f),
                                    ),
                                ),
                            ),
                    )
                }
            }

            Column(
                Modifier.padding(cardPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (item.isLive) item.displayTitle() else item.title,
                    style = titleStyle,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (focused) {
                        PlexColors.textPrimary
                    } else {
                        PlexColors.textPrimary.copy(alpha = 0.94f)
                    },
                )

                if (!item.liveScoreSummary.isNullOrBlank()) {
                    Surface(
                        color = if (item.status == EventStatus.LIVE) {
                            PlexColors.liveRed.copy(alpha = 0.16f)
                        } else {
                            PlexColors.finalSlate
                        },
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.liveScoreSummary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = PlexColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            item.scoreStatusDetail?.let { detail ->
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.status == EventStatus.LIVE) {
                                        PlexColors.accentBright
                                    } else {
                                        PlexColors.textSecondary
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if (item.isLive) {
                    val meta = buildList {
                        val league = item.leagueLabel()
                        if (league != "Other") add(league)
                        item.localTimeLabel?.let { add(it) }
                    }.joinToString(" · ").ifBlank { item.subtitle.orEmpty() }
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = subtitleStyle,
                            color = PlexColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EventStatusBadge(
    status: EventStatus,
    countdown: String? = null,
    modifier: Modifier = Modifier,
) {
    when (status) {
        EventStatus.LIVE -> {
            val infiniteTransition = rememberInfiniteTransition(label = "liveDot")
            val dotAlpha by infiniteTransition.animateFloat(
                initialValue = 1f,
                targetValue = 0.35f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "dotAlpha",
            )
            Surface(
                modifier = modifier,
                color = PlexColors.liveRed,
                shape = RoundedCornerShape(6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .alpha(dotAlpha)
                            .clip(CircleShape)
                            .background(Color.White),
                    )
                    Text(
                        text = stringResource(R.string.live_badge),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
        EventStatus.COMING_SOON -> {
            val label = if (!countdown.isNullOrBlank()) {
                "${stringResource(R.string.coming_soon_badge)} · $countdown"
            } else {
                stringResource(R.string.coming_soon_badge)
            }
            Surface(
                modifier = modifier,
                color = PlexColors.comingSoonSurface,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(0.75.dp, PlexColors.comingSoonAmber.copy(alpha = 0.7f)),
            ) {
                Text(
                    text = label,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = PlexColors.comingSoonAmber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        EventStatus.FINAL -> {
            Surface(
                modifier = modifier,
                color = PlexColors.finalSlate,
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.final_badge),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = PlexColors.textSecondary,
                )
            }
        }
        EventStatus.NEWS -> {
            Surface(
                modifier = modifier,
                color = PlexColors.badgeOverlay,
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.menu_news).uppercase(),
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = PlexColors.accentBright,
                )
            }
        }
    }
}
