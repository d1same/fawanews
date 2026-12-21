package sc.fawanews.app.player

import android.util.Log
import android.view.KeyEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.R as MediaUiR
import sc.fawanews.app.R
import sc.fawanews.app.data.EventStatus
import sc.fawanews.app.data.StreamRequestHeaders
import sc.fawanews.app.data.StreamSource
import sc.fawanews.app.isTelevision
import sc.fawanews.app.ui.TvFocusStyles
import sc.fawanews.app.ui.components.EventStatusBadge
import sc.fawanews.app.ui.components.FawaIcon
import sc.fawanews.app.ui.components.FawaIconSizes
import sc.fawanews.app.ui.theme.PlexColors
import sc.fawanews.app.ui.tvClickOnCenter

private enum class AspectOption(val resizeMode: Int, val labelRes: Int) {
    FIT(AspectRatioFrameLayout.RESIZE_MODE_FIT, R.string.aspect_fit),
    ZOOM(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, R.string.aspect_zoom),
    FILL(AspectRatioFrameLayout.RESIZE_MODE_FILL, R.string.aspect_fill),
    ;

    fun next(): AspectOption = entries[(ordinal + 1) % entries.size]
}

@OptIn(UnstableApi::class)
@Composable
fun NativePlayer(
    title: String,
    streamUrl: String,
    streamSources: List<StreamSource>,
    activeStreamIndex: Int,
    playAttempt: Int,
    isRefreshing: Boolean,
    videoQualityLabel: String?,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onRefreshStream: () -> Unit = {},
    onSelectStream: (Int) -> Unit = {},
    onPlayerReady: (String?) -> Unit = {},
    onPlayerError: () -> Unit = {},
    onFullscreenChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    var isFullscreen by remember { mutableStateOf(false) }
    var aspectOption by remember { mutableStateOf(AspectOption.FIT) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    val preferTvQuality = context.isTelevision()
    val backInteraction = remember { MutableInteractionSource() }
    val activeSource = streamSources.getOrNull(activeStreamIndex)
    val requestHeaders = remember(activeSource?.referer, activeSource?.includeOrigin) {
        StreamRequestHeaders.forSource(
            referer = activeSource?.referer,
            includeOrigin = activeSource?.includeOrigin ?: true,
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            onFullscreenChange(false)
        }
    }

    BackHandler(enabled = !preferTvQuality && isFullscreen) {
        isFullscreen = false
        playerViewRef?.setFullscreenButtonState(false)
        onFullscreenChange(false)
    }

    var safeDecoding by remember { mutableStateOf(SafeDecoding.isOn(context)) }
    val exoPlayer = remember(preferTvQuality, safeDecoding, requestHeaders) {
        FawaPlayerFactory.create(
            context = context,
            preferTvQuality = preferTvQuality,
            safeDecoding = safeDecoding,
            requestHeaders = requestHeaders,
        )
    }
    val liveRecovery = remember(exoPlayer) { LiveRecovery(exoPlayer) }
    var playbackState by remember(exoPlayer) { mutableIntStateOf(exoPlayer.playbackState) }
    var frozenCount by remember { mutableIntStateOf(0) }
    var endlessBufferingCount by remember { mutableIntStateOf(0) }
    val currentOnPlayerError by rememberUpdatedState(onPlayerError)
    val watchdog = remember(exoPlayer) {
        FreezeWatchdog(exoPlayer) { stall ->
            Log.w("FawaPlayer", "Stall $stall (safeDecoding=$safeDecoding)")
            when (stall) {
                // A hardware decoder that froze once keeps freezing, so move straight to software.
                Stall.FROZEN_PICTURE -> {
                    frozenCount += 1
                    when {
                        !safeDecoding -> {
                            SafeDecoding.turnOn(context)
                            safeDecoding = true
                        }
                        frozenCount <= 2 -> exoPlayer.restartAtLiveEdge()
                        else -> currentOnPlayerError()
                    }
                }
                Stall.ENDLESS_BUFFERING -> {
                    endlessBufferingCount += 1
                    if (endlessBufferingCount <= 2) exoPlayer.restartAtLiveEdge() else currentOnPlayerError()
                }
                Stall.NONE -> Unit
            }
        }
    }

    LaunchedEffect(streamUrl, playAttempt) {
        frozenCount = 0
        endlessBufferingCount = 0
    }

    LaunchedEffect(streamUrl, playAttempt, exoPlayer) {
        liveRecovery.reset()
        exoPlayer.setMediaItem(MediaItem.fromUri(streamUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        watchdog.start()
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (preferTvQuality) exoPlayer.preferHighestVideo()
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_READY) {
                    if (preferTvQuality) exoPlayer.preferHighestVideo()
                    onPlayerReady(exoPlayer.videoFormat?.qualityLabel())
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (liveRecovery.tryRecover(error)) return
                onPlayerError()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playerViewRef?.keepScreenOn = isPlaying
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            watchdog.stop()
            liveRecovery.release()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        // A live game left in the background would keep downloading and decoding video.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    liveRecovery.reset()
                    exoPlayer.stop()
                }
                Lifecycle.Event.ON_START -> {
                    if (exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.mediaItemCount > 0) {
                        exoPlayer.seekToDefaultPosition()
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK &&
                    event.nativeKeyEvent.action == KeyEvent.ACTION_UP
                ) {
                    onBack()
                    true
                } else {
                    if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        playerViewRef?.showController()
                    }
                    false
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    controllerShowTimeoutMs = 4_000
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            controlsVisible = visibility == View.VISIBLE
                        },
                    )
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setShowRewindButton(false)
                    setShowFastForwardButton(false)
                    resizeMode = aspectOption.resizeMode
                    setArtworkDisplayMode(PlayerView.ARTWORK_DISPLAY_MODE_OFF)
                    if (preferTvQuality) {
                        setShowSubtitleButton(false)
                    } else {
                        setFullscreenButtonClickListener { enteringFullscreen ->
                            isFullscreen = enteringFullscreen
                            onFullscreenChange(enteringFullscreen)
                        }
                    }
                    trimPlayerController(this, preferTvQuality)
                    playerViewRef = this
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.resizeMode = aspectOption.resizeMode
                trimPlayerController(view, preferTvQuality)
                if (!preferTvQuality) {
                    view.setFullscreenButtonState(isFullscreen)
                }
            },
        )

        if (playbackState == Player.STATE_BUFFERING || isRefreshing) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = PlexColors.accentBright,
                strokeWidth = 2.5.dp,
            )
        }

        if (controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.82f),
                                Color.Black.copy(alpha = 0.45f),
                                Color.Transparent,
                            ),
                        ),
                    )
                    .then(if (!preferTvQuality) Modifier.statusBarsPadding() else Modifier)
                    .padding(horizontal = if (preferTvQuality) 24.dp else 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(FawaIconSizes.touchTarget)
                            .then(
                                if (preferTvQuality) {
                                    Modifier
                                        .focusable(interactionSource = backInteraction)
                                        .tvClickOnCenter(onBack)
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        FawaIcon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = Color.White,
                        )
                    }

                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            EventStatusBadge(status = EventStatus.LIVE)
                            if (!videoQualityLabel.isNullOrBlank()) {
                                Surface(
                                    color = PlexColors.badgeOverlay,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(0.5.dp, PlexColors.divider),
                                ) {
                                    Text(
                                        text = videoQualityLabel,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = PlexColors.accentBright,
                                    )
                                }
                            }
                        }
                    }

                    PlayerHudPill(
                        label = stringResource(aspectOption.labelRes),
                        selected = aspectOption != AspectOption.FIT,
                        tvMode = preferTvQuality,
                        icon = {
                            FawaIcon(
                                Icons.Default.AspectRatio,
                                contentDescription = null,
                                size = 16.dp,
                                tint = if (aspectOption != AspectOption.FIT) PlexColors.canvas else Color.White,
                            )
                        },
                        onClick = {
                            aspectOption = aspectOption.next()
                            playerViewRef?.showController()
                        },
                    )

                    PlayerHudPill(
                        label = stringResource(R.string.refresh),
                        selected = false,
                        tvMode = preferTvQuality,
                        icon = {
                            FawaIcon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                size = 16.dp,
                                tint = Color.White,
                            )
                        },
                        onClick = {
                            onRefreshStream()
                            playerViewRef?.showController()
                        },
                    )
                }

                if (streamSources.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 8.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        streamSources.forEachIndexed { index, source ->
                            PlayerHudPill(
                                label = source.label,
                                selected = index == activeStreamIndex,
                                tvMode = preferTvQuality,
                                onClick = {
                                    onSelectStream(index)
                                    playerViewRef?.showController()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
}

@Composable
private fun PlayerHudPill(
    label: String,
    selected: Boolean,
    tvMode: Boolean,
    onClick: () -> Unit,
    icon: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(10.dp),
        color = when {
            selected -> PlexColors.accent
            focused -> PlexColors.cardElevated
            else -> PlexColors.badgeOverlay
        },
        border = BorderStroke(
            width = if (focused && tvMode) TvFocusStyles.focusBorder else 0.75.dp,
            color = when {
                focused -> TvFocusStyles.focusGlow
                selected -> PlexColors.accent
                else -> Color.White.copy(alpha = 0.22f)
            },
        ),
        modifier = if (tvMode) Modifier.tvClickOnCenter(onClick) else Modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            icon?.invoke()
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) PlexColors.canvas else Color.White,
                maxLines = 1,
            )
        }
    }
}

@OptIn(UnstableApi::class)
private fun trimPlayerController(playerView: PlayerView, tv: Boolean) {
    listOf(
        MediaUiR.id.exo_settings,
        MediaUiR.id.exo_ffwd,
        MediaUiR.id.exo_rew,
        MediaUiR.id.exo_ffwd_with_amount,
        MediaUiR.id.exo_rew_with_amount,
        MediaUiR.id.exo_subtitle,
        MediaUiR.id.exo_vr,
        MediaUiR.id.exo_artwork,
        MediaUiR.id.exo_main_text,
        MediaUiR.id.exo_sub_text,
        MediaUiR.id.exo_duration,
        MediaUiR.id.exo_position,
        MediaUiR.id.exo_time,
        MediaUiR.id.exo_progress,
        MediaUiR.id.exo_progress_placeholder,
        MediaUiR.id.exo_playback_speed,
        MediaUiR.id.exo_repeat_toggle,
        MediaUiR.id.exo_shuffle,
        MediaUiR.id.exo_overflow_show,
        MediaUiR.id.exo_overflow_hide,
        MediaUiR.id.exo_extra_controls,
        MediaUiR.id.exo_extra_controls_scroll_view,
        MediaUiR.id.exo_next,
        MediaUiR.id.exo_prev,
    ).forEach { id ->
        playerView.findViewById<View>(id)?.visibility = View.GONE
    }
    if (tv) {
        playerView.findViewById<View>(MediaUiR.id.exo_fullscreen)?.visibility = View.GONE
    }
}

/** Stopping releases the decoder, so a hung hardware decoder gets a fresh start. */
@OptIn(UnstableApi::class)
private fun ExoPlayer.restartAtLiveEdge() {
    stop()
    seekToDefaultPosition()
    prepare()
    playWhenReady = true
}

private fun Format.qualityLabel(): String {
    val heightPart = if (height > 0) "${height}p" else null
    val bitratePart = if (bitrate > 0) "${bitrate / 1000} kbps" else null
    return listOfNotNull(heightPart, bitratePart).joinToString(" · ").ifBlank { label ?: "Auto" }
}
