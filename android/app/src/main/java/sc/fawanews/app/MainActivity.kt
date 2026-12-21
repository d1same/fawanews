package sc.fawanews.app

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sc.fawanews.app.ui.FawaViewModel
import sc.fawanews.app.ui.MobileHomeScreen
import sc.fawanews.app.ui.PhonePlayerOrientationEffect
import sc.fawanews.app.ui.PlayerScreen
import sc.fawanews.app.ui.TvHomeScreen
import sc.fawanews.app.ui.UpdateAvailableDialog
import sc.fawanews.app.ui.components.FawaLoadingScreen
import sc.fawanews.app.ui.theme.ClutchTheme
import sc.fawanews.app.update.AppRelease
import sc.fawanews.app.update.GithubAppUpdate
import sc.fawanews.app.update.UpdateCheckResult
import sc.fawanews.app.update.canInstallPackages
import sc.fawanews.app.update.installDownloadedApk
import sc.fawanews.app.update.openInstallPermissionSettings
import java.io.File

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val isTv = applicationContext.isTelevision()
        if (isTv) {
            setTheme(R.style.Theme_FawaNews_Tv)
            // Portrait on a landscape TV is letterboxed into a ~9:16 strip.
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        super.onCreate(savedInstanceState)
        if (isTv) {
            applyTelevisionWindowPolicy()
        } else {
            enableEdgeToEdge()
        }
        val app = application as FawaNewsApp

        setContent {
            val activity = LocalContext.current as MainActivity
            DisposableEffect(Unit) {
                if (isTv) activity.applyTelevisionWindowPolicy()
                onDispose { }
            }
            ClutchTheme(tv = isTv) {
                val vm: FawaViewModel = viewModel(
                    factory = FawaViewModel.Factory(app.repository, app.scoreRepository),
                )
                val schedule by vm.scheduleState.collectAsState()
                val scores by vm.scoresState.collectAsState()
                val player by vm.playerState.collectAsState()
                var playerFullscreen by remember { mutableStateOf(false) }
                val phoneVideoPlayer =
                    !isTv &&
                        player != null &&
                        player!!.streamUrl != null &&
                        !player!!.isLoading
                if (!isTv) {
                    PhonePlayerOrientationEffect(
                        playerActive = phoneVideoPlayer,
                        fullscreen = playerFullscreen,
                    )
                }

                val updater = remember { GithubAppUpdate() }
                var availableRelease by remember { mutableStateOf<AppRelease?>(null) }
                var showUpdateDialog by remember { mutableStateOf(false) }
                var checkingUpdates by remember { mutableStateOf(false) }
                var updateStatusBanner by remember { mutableStateOf<String?>(null) }
                var lastUpdateCheckMillis by remember { mutableLongStateOf(0L) }
                var updateBusy by remember { mutableStateOf(false) }
                var downloadedBytes by remember { mutableLongStateOf(0L) }
                var totalBytes by remember { mutableLongStateOf(-1L) }
                var updateError by remember { mutableStateOf<String?>(null) }
                var pendingApk by remember { mutableStateOf<File?>(null) }
                val updateScope = rememberCoroutineScope()

                fun runUpdateCheck(manual: Boolean) {
                    if (checkingUpdates || updateBusy) return
                    val known = availableRelease
                    if (manual && known != null) {
                        updateError = null
                        showUpdateDialog = true
                        return
                    }
                    checkingUpdates = true
                    if (manual) updateStatusBanner = activity.getString(R.string.update_checking)
                    updateScope.launch {
                        lastUpdateCheckMillis = System.currentTimeMillis()
                        val result = updater.checkForUpdate(BuildConfig.VERSION_NAME)
                        checkingUpdates = false
                        when (result) {
                            is UpdateCheckResult.Available -> {
                                availableRelease = result.release
                                updateError = null
                                updateStatusBanner = null
                                showUpdateDialog = true
                            }
                            UpdateCheckResult.UpToDate -> {
                                availableRelease = null
                                if (manual) {
                                    updateStatusBanner = activity.getString(R.string.update_up_to_date)
                                    delay(4_000L)
                                    if (updateStatusBanner == activity.getString(R.string.update_up_to_date)) {
                                        updateStatusBanner = null
                                    }
                                }
                            }
                            is UpdateCheckResult.Error -> {
                                if (manual) {
                                    updateStatusBanner = activity.getString(R.string.update_check_failed)
                                    delay(4_000L)
                                    if (updateStatusBanner == activity.getString(R.string.update_check_failed)) {
                                        updateStatusBanner = null
                                    }
                                }
                            }
                        }
                    }
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner, vm) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                vm.onAppResumed()
                                // Long-running TV installs re-check for new releases automatically every 6h.
                                val elapsed = System.currentTimeMillis() - lastUpdateCheckMillis
                                if (lastUpdateCheckMillis > 0L && elapsed >= AUTO_UPDATE_INTERVAL_MS) {
                                    runUpdateCheck(manual = false)
                                }
                            }
                            Lifecycle.Event.ON_STOP -> vm.onAppStopped()
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                LaunchedEffect(Unit) {
                    runUpdateCheck(manual = false)
                }

                DisposableEffect(lifecycleOwner) {
                    val installObserver = LifecycleEventObserver { _, event ->
                        if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
                        val apk = pendingApk ?: return@LifecycleEventObserver
                        if (!canInstallPackages(activity)) return@LifecycleEventObserver
                        val launched = installDownloadedApk(activity, apk)
                        pendingApk = null
                        if (launched) {
                            showUpdateDialog = false
                        } else {
                            updateError = activity.getString(R.string.update_install_failed)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(installObserver)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(installObserver) }
                }

                val updateMenuLabel = when {
                    updateStatusBanner != null -> updateStatusBanner
                    availableRelease != null -> "Update v${availableRelease!!.versionName}"
                    else -> null
                }

                val showStartupLoading =
                    player == null &&
                        schedule.items.isEmpty() &&
                        schedule.error == null &&
                        (schedule.isLoading || schedule.lastUpdatedMillis == null)

                if (showStartupLoading) {
                    FawaLoadingScreen(tvMode = isTv)
                } else if (player != null) {
                    PlayerScreen(
                        state = player!!,
                        tvMode = isTv,
                        onBack = vm::closePlayer,
                        onRefreshStream = { vm.refreshPlayerStream(showOverlay = true) },
                        onSelectStream = vm::selectStream,
                        onPlayerReady = vm::onPlayerReady,
                        onPlayerError = vm::onPlayerError,
                        onPlayerFullscreenChange = { playerFullscreen = it },
                    )
                } else if (isTv) {
                    TvHomeScreen(
                        state = schedule,
                        scoresState = scores,
                        onRefresh = { vm.refreshSchedule(showSpinner = true) },
                        onScoresRefresh = { vm.refreshScores(showSpinner = true) },
                        onTabSelect = vm::selectTab,
                        onCategorySelect = vm::selectCategory,
                        onStatusFilterSelect = vm::selectStatusFilter,
                        onClearFilters = vm::clearFilters,
                        onScoreLeagueSelect = vm::selectScoreLeague,
                        onSearchQueryChange = vm::setSearchQuery,
                        onItemClick = vm::openItem,
                        onTvItemFocused = vm::onTvItemFocused,
                        onTvMenuFocused = vm::onTvMenuFocused,
                        onFocusContentFromMenu = vm::focusContentFromMenuTv,
                        onTvLeftFromContent = vm::onTvLeftFromContent,
                        onTvScoreGameFocused = vm::onTvScoreGameFocused,
                        onScoreGameClick = vm::openScoreGame,
                        onClearFocusRequest = vm::clearTvFocusRequest,
                        appVersionLabel = BuildConfig.VERSION_NAME,
                        updateBadgeLabel = updateMenuLabel,
                        hasUpdateAvailable = availableRelease != null,
                        onCheckUpdates = { runUpdateCheck(manual = true) },
                    )
                } else {
                    MobileHomeScreen(
                        state = schedule,
                        scoresState = scores,
                        onRefresh = { vm.refreshSchedule(showSpinner = true) },
                        onScoresRefresh = { vm.refreshScores(showSpinner = true) },
                        onTabSelect = vm::selectTab,
                        onCategorySelect = vm::selectCategory,
                        onStatusFilterSelect = vm::selectStatusFilter,
                        onClearFilters = vm::clearFilters,
                        onScoreLeagueSelect = vm::selectScoreLeague,
                        onSearchQueryChange = vm::setSearchQuery,
                        onItemClick = vm::openItem,
                        onScoreGameClick = vm::openScoreGame,
                        appVersionLabel = BuildConfig.VERSION_NAME,
                        updateBadgeLabel = updateMenuLabel,
                        onCheckUpdates = { runUpdateCheck(manual = true) },
                    )
                }

                val activeRelease = if (showUpdateDialog) availableRelease else null
                activeRelease?.let { release ->
                    UpdateAvailableDialog(
                        versionName = release.versionName,
                        releaseNotes = release.releaseNotes,
                        downloading = updateBusy,
                        downloadedBytes = downloadedBytes,
                        totalBytes = totalBytes,
                        awaitingPermission = pendingApk != null,
                        error = updateError,
                        tvMode = isTv,
                        onLater = {
                            showUpdateDialog = false
                            updateError = null
                            pendingApk = null
                        },
                        onUpdate = {
                            if (updateBusy) return@UpdateAvailableDialog
                            val readyApk = pendingApk
                            if (readyApk != null && readyApk.exists()) {
                                if (canInstallPackages(activity)) {
                                    if (installDownloadedApk(activity, readyApk)) {
                                        pendingApk = null
                                        showUpdateDialog = false
                                    } else {
                                        updateError = activity.getString(R.string.update_install_failed)
                                    }
                                } else if (!openInstallPermissionSettings(activity)) {
                                    updateError = activity.getString(R.string.update_permission_error)
                                }
                                return@UpdateAvailableDialog
                            }
                            updateBusy = true
                            updateError = null
                            downloadedBytes = 0L
                            totalBytes = release.apkSizeBytes ?: -1L
                            updateScope.launch {
                                val apk = runCatching {
                                    updater.download(release, activity.cacheDir) { done, total ->
                                        downloadedBytes = done
                                        if (total > 0L) totalBytes = total
                                    }
                                }.getOrNull()
                                updateBusy = false
                                if (apk == null) {
                                    updateError = activity.getString(R.string.update_failed)
                                    return@launch
                                }
                                if (canInstallPackages(activity)) {
                                    if (installDownloadedApk(activity, apk)) {
                                        showUpdateDialog = false
                                    } else {
                                        updateError = activity.getString(R.string.update_install_failed)
                                    }
                                } else {
                                    pendingApk = apk
                                    if (!openInstallPermissionSettings(activity)) {
                                        updateError = activity.getString(R.string.update_permission_error)
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    private companion object {
        const val AUTO_UPDATE_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}
