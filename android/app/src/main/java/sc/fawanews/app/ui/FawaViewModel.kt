package sc.fawanews.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import sc.fawanews.app.data.ChannelPage
import sc.fawanews.app.data.EventStatus
import sc.fawanews.app.data.FawaRepository
import sc.fawanews.app.data.ScheduleItem
import sc.fawanews.app.data.ScoreGame
import sc.fawanews.app.data.ScoreRepository
import sc.fawanews.app.data.StreamDetails
import sc.fawanews.app.data.StreamSource
import sc.fawanews.app.data.classifyEventStatus
import sc.fawanews.app.data.displayTitle
import sc.fawanews.app.data.filterScheduleBySearch
import sc.fawanews.app.data.filterScoresBySearch
import sc.fawanews.app.data.leagueLabel
import java.time.Instant

enum class ScheduleStatusFilter(val label: String) {
    ALL("All"),
    LIVE_NOW("Live Now"),
    COMING_SOON("Coming Soon"),
}

class FawaViewModel(
    private val repository: FawaRepository,
    private val scoreRepository: ScoreRepository,
) : ViewModel() {

    private val _scheduleState = MutableStateFlow(ScheduleUiState())
    val scheduleState: StateFlow<ScheduleUiState> = _scheduleState.asStateFlow()

    private val _scoresState = MutableStateFlow(ScoresUiState())
    val scoresState: StateFlow<ScoresUiState> = _scoresState.asStateFlow()

    private val _playerState = MutableStateFlow<PlayerUiState?>(null)
    val playerState: StateFlow<PlayerUiState?> = _playerState.asStateFlow()

    private var scheduleRefreshJob: Job? = null
    private var streamRefreshJob: Job? = null
    private var scoresRefreshJob: Job? = null

    init {
        refreshSchedule(showSpinner = true)
        startScheduleAutoRefresh()
    }

    fun onAppResumed() {
        refreshSchedule(showSpinner = false)
        startScheduleAutoRefresh()
        if (_scheduleState.value.selectedTab == HomeTab.SCORES) {
            refreshScores(showSpinner = false)
            startScoresAutoRefresh()
        }
        val player = _playerState.value
        if (player?.pagePath != null && player.isLiveEvent) {
            refreshPlayerStream(showOverlay = false)
            startStreamAutoRefresh()
        }
    }

    /** Nothing refreshes while the app is out of sight. */
    fun onAppStopped() {
        scheduleRefreshJob?.cancel()
        scoresRefreshJob?.cancel()
        stopStreamAutoRefresh()
    }

    fun onTvItemFocused(itemId: String) {
        _scheduleState.update { it.copy(tvLastFocusedItemId = itemId) }
    }

    fun onTvMenuFocused(menuKey: String) {
        _scheduleState.update { state ->
            val movedInMenu =
                state.tvRestoreContentOnMenuRight &&
                    menuKey != state.tvMenuRightRestoreAnchorKey
            state.copy(
                tvLastFocusedMenuKey = menuKey,
                tvRestoreContentOnMenuRight =
                    if (movedInMenu) false else state.tvRestoreContentOnMenuRight,
            )
        }
    }

    fun onTvLeftFromContent() {
        _scheduleState.update { state ->
            state.copy(
                tvRestoreContentOnMenuRight = true,
                tvMenuRightRestoreAnchorKey = state.tvLastFocusedMenuKey,
            )
        }
    }

    fun onTvScoreGameFocused(gameId: String) {
        _scoresState.update { it.copy(tvLastFocusedGameId = gameId) }
    }

    fun focusContentFromMenuTv() {
        val schedule = _scheduleState.value
        val restore = schedule.tvRestoreContentOnMenuRight
        val request = when (schedule.selectedTab) {
            HomeTab.SCORES -> {
                val games = _scoresState.value.visibleGames(schedule.searchQuery)
                val id = _scoresState.value.tvLastFocusedGameId
                if (restore && id != null && games.any { it.id == id }) {
                    TvFocusRequest(TvFocusTarget.RestoreItem, id)
                } else {
                    TvFocusRequest(TvFocusTarget.FirstContentItem)
                }
            }
            HomeTab.LIVE -> {
                val id = schedule.tvLastFocusedItemId
                if (restore && id != null && schedule.filteredLiveItems.any { it.id == id }) {
                    TvFocusRequest(TvFocusTarget.RestoreItem, id)
                } else {
                    TvFocusRequest(TvFocusTarget.FirstContentItem)
                }
            }
            HomeTab.NEWS -> {
                val id = schedule.tvLastFocusedItemId
                if (restore && id != null && schedule.filteredNewsItems.any { it.id == id }) {
                    TvFocusRequest(TvFocusTarget.RestoreItem, id)
                } else {
                    TvFocusRequest(TvFocusTarget.FirstContentItem)
                }
            }
        }
        _scheduleState.update {
            it.copy(
                tvFocusRequest = request,
                tvRestoreContentOnMenuRight = false,
            )
        }
    }

    fun clearTvFocusRequest() {
        _scheduleState.update { it.copy(tvFocusRequest = null) }
    }

    fun requestTvFocusFirstContent() {
        _scheduleState.update {
            it.copy(tvFocusRequest = TvFocusRequest(TvFocusTarget.FirstContentItem))
        }
    }

    fun selectTab(tab: HomeTab) {
        _scheduleState.update {
            it.copy(selectedTab = tab, tvRestoreContentOnMenuRight = false)
        }
        if (tab == HomeTab.SCORES) {
            refreshScores(showSpinner = _scoresState.value.games.isEmpty())
            startScoresAutoRefresh()
        } else {
            scoresRefreshJob?.cancel()
        }
    }

    fun selectScoreLeague(league: String?) {
        _scheduleState.update { it.copy(tvRestoreContentOnMenuRight = false) }
        _scoresState.update { it.copy(selectedLeague = league) }
    }

    fun selectStatusFilter(filter: ScheduleStatusFilter) {
        _scheduleState.update { state ->
            state.copy(
                statusFilter = filter,
                filteredLiveItems = filterLive(state.liveItems, state.selectedCategory, filter, state.searchQuery),
                tvRestoreContentOnMenuRight = false,
            )
        }
    }

    fun clearFilters() {
        _scheduleState.update { state ->
            state.copy(
                selectedCategory = null,
                statusFilter = ScheduleStatusFilter.ALL,
                searchQuery = "",
                filteredLiveItems = filterLive(state.liveItems, null, ScheduleStatusFilter.ALL, ""),
                filteredNewsItems = filterNews(state.newsItems, ""),
                tvRestoreContentOnMenuRight = false,
            )
        }
    }

    fun refreshScores(showSpinner: Boolean = true) {
        val matches = _scheduleState.value.liveItems
        viewModelScope.launch {
            if (showSpinner) {
                _scoresState.update { it.copy(isLoading = true, error = null) }
            }
            if (matches.isEmpty()) {
                _scoresState.update {
                    it.copy(
                        isLoading = false,
                        games = emptyList(),
                        selectedLeague = null,
                        lastUpdatedMillis = System.currentTimeMillis(),
                        error = null,
                    )
                }
                return@launch
            }
            runCatching { scoreRepository.fetchScoresForMatches(matches) }
                .onSuccess { games ->
                    _scoresState.update {
                        val league = it.selectedLeague?.takeIf { name ->
                            games.any { game -> game.leagueLabel == name }
                        }
                        it.copy(
                            isLoading = false,
                            games = games,
                            selectedLeague = league,
                            lastUpdatedMillis = System.currentTimeMillis(),
                            error = null,
                        )
                    }
                    enrichScheduleWithScores(games)
                }
                .onFailure { error ->
                    _scoresState.update {
                        it.copy(
                            isLoading = false,
                            error = if (it.games.isEmpty()) error.message ?: "Scores unavailable" else it.error,
                        )
                    }
                }
        }
    }

    fun setSearchQuery(query: String) {
        _scheduleState.update { state ->
            state.copy(
                searchQuery = query,
                filteredLiveItems = filterLive(state.liveItems, state.selectedCategory, state.statusFilter, query),
                filteredNewsItems = filterNews(state.newsItems, query),
            )
        }
    }

    fun selectCategory(category: String?) {
        _scheduleState.update { state ->
            state.copy(
                selectedCategory = category,
                filteredLiveItems = filterLive(state.liveItems, category, state.statusFilter, state.searchQuery),
                filteredNewsItems = filterNews(state.newsItems, state.searchQuery),
                tvRestoreContentOnMenuRight = false,
            )
        }
    }

    fun refreshSchedule(showSpinner: Boolean = true) {
        viewModelScope.launch {
            if (showSpinner) {
                _scheduleState.update { it.copy(isLoading = true, error = null) }
            }
            runCatching { repository.fetchSchedule() }
                .onSuccess { items -> applySchedule(items) }
                .onFailure { error ->
                    _scheduleState.update {
                        it.copy(
                            isLoading = false,
                            error = if (it.items.isEmpty()) error.message ?: "Unknown error" else it.error,
                        )
                    }
                }
        }
    }

    fun openScoreGame(game: ScoreGame) {
        val path = game.streamPagePath ?: return
        val item = _scheduleState.value.liveItems.firstOrNull { live ->
            live.pagePath == path ||
                live.id == path ||
                live.allChannelPages.any { it.pagePath == path }
        } ?: return
        openItem(item)
        _scheduleState.update { it.copy(tvLastFocusedItemId = game.id) }
        _scoresState.update { it.copy(tvLastFocusedGameId = game.id) }
    }

    fun openItem(item: ScheduleItem) {
        _scheduleState.update { it.copy(tvLastFocusedItemId = item.id) }
        val schedule = _scheduleState.value
        val openAsArticle =
            !item.isLive ||
                schedule.selectedTab == HomeTab.NEWS ||
                schedule.newsItems.any { it.id == item.id }
        if (openAsArticle) {
            openArticleItem(item)
            return
        }
        viewModelScope.launch {
            _playerState.value = PlayerUiState(
                itemId = item.id,
                title = item.displayTitle(),
                leagueLabel = item.leagueLabel(),
                kickoffEpochMillis = item.kickoffEpochMillis,
                localTimeLabel = item.localTimeLabel,
                imageUrl = item.imageUrl,
                pagePath = item.pagePath,
                channelPages = item.allChannelPages,
                streamSources = emptyList(),
                activeStreamIndex = 0,
                triedStreamIndices = emptySet(),
                isLiveEvent = true,
                isLoading = true,
                playback = StreamPlayback.LOADING,
            )
            loadStreamsForPlayer(preserveIndex = false, showRefreshing = false)
            if (_playerState.value?.isLiveEvent == true) startStreamAutoRefresh()
        }
    }

    private fun openArticleItem(item: ScheduleItem) {
        stopStreamAutoRefresh()
        _scheduleState.update { state ->
            state.copy(
                selectedTab = HomeTab.NEWS,
                tvLastFocusedItemId = item.id,
                tvLastFocusedMenuKey = TvMenuFocusKeys.NEWS,
                filteredNewsItems = filterNews(state.newsItems, state.searchQuery),
            )
        }
        viewModelScope.launch {
            _playerState.value = PlayerUiState(
                itemId = item.id,
                title = item.title,
                pagePath = item.pagePath,
                isLiveEvent = false,
                isLoading = true,
            )
            loadArticleForPlayer(item.pagePath)
        }
    }

    fun closePlayer() {
        stopStreamAutoRefresh()
        val restoreId = _scheduleState.value.tvLastFocusedItemId
        _scheduleState.update { state ->
            state.copy(
                tvFocusRequest = TvFocusRequest(
                    target = TvFocusTarget.RestoreItem,
                    itemId = restoreId,
                ),
            )
        }
        _playerState.value = null
    }

    fun selectStream(index: Int) {
        val current = _playerState.value ?: return
        if (index !in current.streamSources.indices) return
        _playerState.value = current.copy(
            activeStreamIndex = index,
            triedStreamIndices = current.triedStreamIndices + index,
            playback = StreamPlayback.LOADING,
            error = null,
            videoQualityLabel = null,
        )
    }

    fun refreshPlayerStream(showOverlay: Boolean = true) {
        val current = _playerState.value ?: return
        if (current.pagePath == null && current.channelPages.isEmpty()) return
        viewModelScope.launch {
            if (showOverlay) {
                _playerState.update { it?.copy(isRefreshingStream = true) }
            }
            loadStreamsForPlayer(preserveIndex = true, showRefreshing = showOverlay)
        }
    }

    fun onPlayerReady(videoQualityLabel: String?) {
        val current = _playerState.value
        _playerState.update {
            it?.copy(
                playback = StreamPlayback.PLAYING,
                videoQualityLabel = videoQualityLabel,
                error = null,
            )
        }
        // If a game marked Coming Soon started streaming early, promote it to LIVE on the schedule.
        if (current?.itemId != null && current.isLiveEvent) {
            markScheduleItemLive(current.itemId)
        }
    }

    fun onPlayerError() {
        val state = _playerState.value ?: return
        val failedUrl = state.streamUrl
        val failedUrls = if (failedUrl != null) state.failedUrls + failedUrl else state.failedUrls
        val tried = state.triedStreamIndices + state.activeStreamIndex
        val nextIndex = state.streamSources.indices.firstOrNull { it !in tried }
        if (nextIndex != null) {
            _playerState.value = state.copy(
                activeStreamIndex = nextIndex,
                triedStreamIndices = tried + nextIndex,
                failedUrls = failedUrls,
                playback = StreamPlayback.LOADING,
                error = null,
                videoQualityLabel = null,
            )
            return
        }
        val lastFetch = state.lastStreamFetchMillis ?: 0L
        if (state.pagePath != null && System.currentTimeMillis() - lastFetch > RELINK_AFTER_ERROR_MS) {
            _playerState.update {
                it?.copy(
                    playAttempt = it.playAttempt + 1,
                    triedStreamIndices = emptySet(),
                    failedUrls = failedUrls,
                    playback = StreamPlayback.LOADING,
                )
            }
            viewModelScope.launch {
                loadStreamsForPlayer(preserveIndex = false, showRefreshing = true)
            }
            return
        }
        _playerState.update {
            it?.copy(
                failedUrls = failedUrls,
                playback = StreamPlayback.COMING_SOON,
                error = "Stream unavailable right now",
            )
        }
    }

    private suspend fun loadArticleForPlayer(pagePath: String) {
        runCatching { repository.fetchArticleDetails(pagePath) }
            .onSuccess { article -> showArticle(pagePath, article) }
            .onFailure { error ->
                _playerState.update {
                    it?.copy(
                        isLoading = false,
                        error = error.message ?: "Article unavailable",
                    )
                }
            }
    }

    private fun showArticle(pagePath: String, article: sc.fawanews.app.data.ArticleDetails) {
        val textFirst = article.paragraphs.isNotEmpty()
        val useStreamOnly = !textFirst && article.streamUrls.isNotEmpty()
        val sources = if (useStreamOnly) {
            article.streamUrls.mapIndexed { i, url ->
                StreamSource(url = url, label = "Source ${i + 1}", referer = article.pageUrl)
            }
        } else {
            emptyList()
        }
        _playerState.value = PlayerUiState(
            title = article.title,
            pagePath = pagePath,
            streamSources = sources,
            activeStreamIndex = 0,
            triedStreamIndices = if (sources.isNotEmpty()) setOf(0) else emptySet(),
            isLiveEvent = false,
            isLoading = false,
            playback = if (useStreamOnly) StreamPlayback.LOADING else StreamPlayback.PLAYING,
            articleParagraphs = article.paragraphs,
            articleImageUrl = article.imageUrl,
            articleUrl = article.pageUrl,
        )
    }

    private suspend fun loadStreamsForPlayer(preserveIndex: Boolean, showRefreshing: Boolean) {
        val current = _playerState.value ?: return
        val pages = current.channelPages.ifEmpty {
            current.pagePath?.let { listOf(ChannelPage(label = "Source 1", pagePath = it)) }.orEmpty()
        }
        if (pages.isEmpty()) return
        val primaryPage = pages.first().pagePath

        runCatching { repository.fetchStreamsForPages(pages) }
            .onSuccess { details ->
                if (details.sources.isEmpty() && pages.size == 1) {
                    // Only switch to the reader when the page really has article text.
                    // A live game with no link yet shows Coming Soon, never "No article".
                    val article = runCatching { repository.fetchArticleDetails(primaryPage) }.getOrNull()
                    if (article != null && article.paragraphs.isNotEmpty()) {
                        showArticle(primaryPage, article)
                        return@onSuccess
                    }
                }
                applyStreamDetails(details, preserveIndex)
            }
            .onFailure { error ->
                _playerState.update {
                    it?.copy(
                        isLoading = false,
                        isRefreshingStream = false,
                        playback = if (it.isLiveEvent) StreamPlayback.COMING_SOON else it.playback,
                        error = error.message,
                    )
                }
            }
        if (showRefreshing) {
            _playerState.update { it?.copy(isRefreshingStream = false) }
        }
    }

    private fun applySchedule(items: List<ScheduleItem>) {
        val live = sortEvents(items.filter { it.isLive })
        val news = items.filter { !it.isLive }
        val categories = live.map { it.leagueLabel() }.distinct().sorted()
        _scheduleState.update { state ->
            val category = state.selectedCategory?.takeIf { it in categories }
            val existingScores = _scoresState.value.games
            val enrichedLive = if (existingScores.isNotEmpty()) {
                sortEvents(mergeScoresIntoEvents(live, existingScores))
            } else {
                live
            }
            state.copy(
                isLoading = false,
                items = items,
                liveItems = enrichedLive,
                newsItems = news,
                liveCategories = categories,
                selectedCategory = category,
                filteredLiveItems = filterLive(enrichedLive, category, state.statusFilter, state.searchQuery),
                filteredNewsItems = filterNews(news, state.searchQuery),
                lastUpdatedMillis = System.currentTimeMillis(),
                error = null,
            )
        }
        refreshScores(showSpinner = false)
    }

    private fun enrichScheduleWithScores(games: List<ScoreGame>) {
        if (games.isEmpty()) return
        _scheduleState.update { state ->
            if (state.liveItems.isEmpty()) return@update state
            val enriched = sortEvents(mergeScoresIntoEvents(state.liveItems, games))
            state.copy(
                liveItems = enriched,
                filteredLiveItems = filterLive(enriched, state.selectedCategory, state.statusFilter, state.searchQuery),
            )
        }
    }

    private fun markScheduleItemLive(itemId: String) {
        _scheduleState.update { state ->
            val target = state.liveItems.firstOrNull { it.id == itemId } ?: return@update state
            if (target.status == EventStatus.LIVE) return@update state
            val updated = sortEvents(
                state.liveItems.map { item ->
                    if (item.id == itemId) item.copy(status = EventStatus.LIVE) else item
                },
            )
            state.copy(
                liveItems = updated,
                filteredLiveItems = filterLive(updated, state.selectedCategory, state.statusFilter, state.searchQuery),
            )
        }
    }

    private fun mergeScoresIntoEvents(
        events: List<ScheduleItem>,
        games: List<ScoreGame>,
    ): List<ScheduleItem> {
        val byPagePath = games
            .filter { it.streamPagePath != null && (it.homeScore != "-" || it.awayScore != "-" || it.kickoffEpochMillis != null) }
            .associateBy { it.streamPagePath!! }
        val now = Instant.now()
        return events.map { item ->
            val matched = item.allChannelPages.firstNotNullOfOrNull { byPagePath[it.pagePath] }
                ?: byPagePath[item.pagePath]
                ?: return@map item.copy(
                    status = classifyEventStatus(
                        isEvent = true,
                        kickoff = item.kickoffEpochMillis?.let(Instant::ofEpochMilli),
                        now = now,
                    ),
                )
            val hasRealScore = matched.awayTeam.isNotBlank() &&
                (matched.homeScore != "-" || matched.awayScore != "-")
            val scoreSummary = if (hasRealScore && (matched.isLive || matched.isFinished)) {
                "${matched.awayTeam} ${matched.awayScore} - ${matched.homeScore} ${matched.homeTeam}"
            } else {
                null
            }
            val newStatus = when {
                matched.isLive -> EventStatus.LIVE
                matched.isFinished -> EventStatus.FINAL
                else -> EventStatus.COMING_SOON
            }
            item.copy(
                status = newStatus,
                kickoffEpochMillis = matched.kickoffEpochMillis ?: item.kickoffEpochMillis,
                localTimeLabel = matched.startTimeLabel ?: item.localTimeLabel,
                liveScoreSummary = scoreSummary,
                scoreStatusDetail = matched.statusLabel.takeIf { matched.isLive || matched.isFinished },
            )
        }
    }

    private fun sortEvents(events: List<ScheduleItem>): List<ScheduleItem> =
        events.sortedWith(
            compareBy<ScheduleItem>(
                {
                    when (it.status) {
                        EventStatus.LIVE -> 0
                        EventStatus.COMING_SOON -> 1
                        EventStatus.FINAL -> 2
                        EventStatus.NEWS -> 3
                    }
                },
                {
                    if (it.status == EventStatus.COMING_SOON) {
                        it.kickoffEpochMillis ?: Long.MAX_VALUE
                    } else {
                        0L
                    }
                },
            ),
        )

    private fun filterLive(
        live: List<ScheduleItem>,
        category: String?,
        statusFilter: ScheduleStatusFilter,
        query: String,
    ): List<ScheduleItem> {
        val byCategory = if (category == null) live else live.filter { it.leagueLabel() == category }
        val byStatus = when (statusFilter) {
            ScheduleStatusFilter.ALL -> byCategory
            ScheduleStatusFilter.LIVE_NOW -> byCategory.filter { it.status == EventStatus.LIVE }
            ScheduleStatusFilter.COMING_SOON -> byCategory.filter { it.status == EventStatus.COMING_SOON }
        }
        return byStatus.filterScheduleBySearch(query)
    }

    /** News items have no sport category on the site, so keep them visible regardless of Live sport filter. */
    private fun filterNews(
        news: List<ScheduleItem>,
        query: String,
    ): List<ScheduleItem> = news.filterScheduleBySearch(query)

    private fun applyStreamDetails(
        details: StreamDetails,
        preserveIndex: Boolean,
    ) {
        val current = _playerState.value
        val failed = current?.failedUrls.orEmpty()
        // Always prioritize fresh / not-recently-failed URLs ahead of links that already errored.
        val sources = details.sources
            .distinctBy { it.url }
            .sortedBy { if (it.url in failed) 1 else 0 }
        if (sources.isEmpty()) {
            _playerState.value = PlayerUiState(
                itemId = current?.itemId,
                title = current?.title?.takeIf { it.isNotBlank() } ?: details.title,
                leagueLabel = current?.leagueLabel,
                kickoffEpochMillis = current?.kickoffEpochMillis,
                localTimeLabel = current?.localTimeLabel,
                imageUrl = current?.imageUrl,
                pagePath = current?.pagePath,
                channelPages = current?.channelPages.orEmpty(),
                streamSources = emptyList(),
                activeStreamIndex = 0,
                triedStreamIndices = emptySet(),
                isLiveEvent = current?.isLiveEvent == true,
                articleUrl = details.pageUrl,
                isLoading = false,
                isRefreshingStream = false,
                playback = StreamPlayback.COMING_SOON,
                lastStreamFetchMillis = System.currentTimeMillis(),
            )
            return
        }
        val index = when {
            preserveIndex && current != null -> {
                val prev = current.streamSources.getOrNull(current.activeStreamIndex)?.url
                sources.indexOfFirst { it.url == prev }.takeIf { it >= 0 } ?: 0
            }
            else -> 0
        }
        val isSamePlayingUrl = current != null &&
            current.playback == StreamPlayback.PLAYING &&
            current.streamUrl == sources[index].url
        _playerState.value = PlayerUiState(
            itemId = current?.itemId,
            title = current?.title?.takeIf { it.isNotBlank() } ?: details.title,
            leagueLabel = current?.leagueLabel,
            kickoffEpochMillis = current?.kickoffEpochMillis,
            localTimeLabel = current?.localTimeLabel,
            imageUrl = current?.imageUrl,
            pagePath = current?.pagePath,
            channelPages = current?.channelPages.orEmpty(),
            streamSources = sources,
            activeStreamIndex = index,
            triedStreamIndices = setOf(index),
            failedUrls = if (isSamePlayingUrl) failed - sources[index].url else failed,
            isLiveEvent = current?.isLiveEvent == true,
            articleUrl = null,
            isLoading = false,
            isRefreshingStream = false,
            playback = if (isSamePlayingUrl) StreamPlayback.PLAYING else StreamPlayback.LOADING,
            videoQualityLabel = if (isSamePlayingUrl) current?.videoQualityLabel else null,
            lastStreamFetchMillis = System.currentTimeMillis(),
            playAttempt = current?.playAttempt ?: 0,
        )
    }

    private fun startScoresAutoRefresh() {
        scoresRefreshJob?.cancel()
        scoresRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(SCORES_REFRESH_MS)
                if (_scheduleState.value.selectedTab == HomeTab.SCORES && _playerState.value == null) {
                    refreshScores(showSpinner = false)
                }
            }
        }
    }

    private fun startScheduleAutoRefresh() {
        scheduleRefreshJob?.cancel()
        scheduleRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(SCHEDULE_REFRESH_MS)
                if (_playerState.value == null) {
                    refreshSchedule(showSpinner = false)
                }
            }
        }
    }

    private fun startStreamAutoRefresh() {
        streamRefreshJob?.cancel()
        streamRefreshJob = viewModelScope.launch {
            while (isActive) {
                // Links usually appear right at kickoff, so a waiting game checks more often.
                val waiting = _playerState.value?.playback == StreamPlayback.COMING_SOON
                delay(if (waiting) WAITING_FOR_LINK_MS else STREAM_REFRESH_MS)
                if (_playerState.value?.pagePath != null) {
                    refreshPlayerStream(showOverlay = false)
                }
            }
        }
    }

    private fun stopStreamAutoRefresh() {
        streamRefreshJob?.cancel()
        streamRefreshJob = null
    }

    data class ScheduleUiState(
        val isLoading: Boolean = true,
        val items: List<ScheduleItem> = emptyList(),
        val liveItems: List<ScheduleItem> = emptyList(),
        val newsItems: List<ScheduleItem> = emptyList(),
        val filteredNewsItems: List<ScheduleItem> = emptyList(),
        val filteredLiveItems: List<ScheduleItem> = emptyList(),
        val searchQuery: String = "",
        val liveCategories: List<String> = emptyList(),
        val selectedTab: HomeTab = HomeTab.LIVE,
        val selectedCategory: String? = null,
        val statusFilter: ScheduleStatusFilter = ScheduleStatusFilter.ALL,
        val lastUpdatedMillis: Long? = null,
        val error: String? = null,
        val tvLastFocusedItemId: String? = null,
        val tvLastFocusedMenuKey: String = TvMenuFocusKeys.LIVE,
        val tvRestoreContentOnMenuRight: Boolean = false,
        val tvMenuRightRestoreAnchorKey: String = TvMenuFocusKeys.LIVE,
        val tvFocusRequest: TvFocusRequest? = null,
    ) {
        val liveNowCount: Int
            get() = liveItems.count { it.status == EventStatus.LIVE }
        val comingSoonCount: Int
            get() = liveItems.count { it.status == EventStatus.COMING_SOON }
    }

    data class PlayerUiState(
        val itemId: String? = null,
        val title: String,
        val leagueLabel: String? = null,
        val kickoffEpochMillis: Long? = null,
        val localTimeLabel: String? = null,
        val imageUrl: String? = null,
        val pagePath: String? = null,
        val channelPages: List<ChannelPage> = emptyList(),
        val streamSources: List<StreamSource> = emptyList(),
        val activeStreamIndex: Int = 0,
        val triedStreamIndices: Set<Int> = emptySet(),
        val failedUrls: Set<String> = emptySet(),
        val isLiveEvent: Boolean = true,
        val articleUrl: String? = null,
        val articleParagraphs: List<String> = emptyList(),
        val articleImageUrl: String? = null,
        val isLoading: Boolean = false,
        val isRefreshingStream: Boolean = false,
        val playback: StreamPlayback = StreamPlayback.LOADING,
        val videoQualityLabel: String? = null,
        val error: String? = null,
        val lastStreamFetchMillis: Long? = null,
        val playAttempt: Int = 0,
    ) {
        val streamUrls: List<String> get() = streamSources.map { it.url }
        val activeSource: StreamSource? get() = streamSources.getOrNull(activeStreamIndex)
        val streamUrl: String? get() = activeSource?.url
    }

    data class ScoresUiState(
        val selectedLeague: String? = null,
        val games: List<ScoreGame> = emptyList(),
        val isLoading: Boolean = false,
        val lastUpdatedMillis: Long? = null,
        val error: String? = null,
        val tvLastFocusedGameId: String? = null,
    ) {
        val leagues: List<String>
            get() = games.map { it.leagueLabel }.distinct().sorted()

        fun visibleGames(query: String): List<ScoreGame> =
            games
                .filter { selectedLeague == null || it.leagueLabel == selectedLeague }
                .filterScoresBySearch(query)
    }

    class Factory(
        private val repository: FawaRepository,
        private val scoreRepository: ScoreRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return FawaViewModel(repository, scoreRepository) as T
        }
    }

    companion object {
        private const val SCHEDULE_REFRESH_MS = 3 * 60 * 1000L
        private const val STREAM_REFRESH_MS = 2 * 60 * 1000L
        private const val WAITING_FOR_LINK_MS = 30 * 1000L
        private const val RELINK_AFTER_ERROR_MS = 20 * 1000L
        private const val SCORES_REFRESH_MS = 90 * 1000L
    }
}
