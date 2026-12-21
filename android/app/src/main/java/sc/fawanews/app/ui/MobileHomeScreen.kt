package sc.fawanews.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Scoreboard
import androidx.compose.material.icons.filled.Sports
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sc.fawanews.app.R
import sc.fawanews.app.data.ScheduleItem
import sc.fawanews.app.ui.components.CategoryChips
import sc.fawanews.app.ui.components.EventCard
import sc.fawanews.app.ui.components.FawaIcon
import sc.fawanews.app.ui.components.FawaIconSizes
import sc.fawanews.app.ui.components.FawaSearchBar
import sc.fawanews.app.ui.components.LastUpdatedLabel
import sc.fawanews.app.ui.components.StatusFilterChips
import sc.fawanews.app.ui.theme.PlexColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileHomeScreen(
    state: FawaViewModel.ScheduleUiState,
    scoresState: FawaViewModel.ScoresUiState,
    onRefresh: () -> Unit,
    onScoresRefresh: () -> Unit,
    onTabSelect: (HomeTab) -> Unit,
    onCategorySelect: (String?) -> Unit,
    onStatusFilterSelect: (ScheduleStatusFilter) -> Unit,
    onClearFilters: () -> Unit,
    onScoreLeagueSelect: (String?) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onItemClick: (ScheduleItem) -> Unit,
    onScoreGameClick: (sc.fawanews.app.data.ScoreGame) -> Unit,
    appVersionLabel: String = "",
    updateBadgeLabel: String? = null,
    onCheckUpdates: () -> Unit = {},
) {
    val listItems = when (state.selectedTab) {
        HomeTab.LIVE -> state.filteredLiveItems
        HomeTab.NEWS -> state.filteredNewsItems
        HomeTab.SCORES -> emptyList()
    }
    val isScores = state.selectedTab == HomeTab.SCORES
    val refreshing = if (isScores) scoresState.isLoading else state.isLoading
    val gridCellMin = MobileLayout.eventGridMinCellSize()
    val drawerState = rememberDrawerState(initialValue = androidx.compose.material3.DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val closeDrawer: () -> Unit = {
        scope.launch { drawerState.close() }
    }
    val hasActiveFilters = state.selectedCategory != null ||
        state.statusFilter != ScheduleStatusFilter.ALL ||
        state.searchQuery.isNotBlank()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            MobileNavigationDrawer(
                selectedTab = state.selectedTab,
                liveCategories = state.liveCategories,
                selectedCategory = state.selectedCategory,
                selectedScoreLeague = scoresState.selectedLeague,
                scoreLeagues = scoresState.leagues,
                onTabSelect = onTabSelect,
                onCategorySelect = onCategorySelect,
                onScoreLeagueSelect = onScoreLeagueSelect,
                onNavigate = closeDrawer,
                appVersionLabel = appVersionLabel,
                updateBadgeLabel = updateBadgeLabel,
                onCheckUpdates = onCheckUpdates,
            )
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.size(FawaIconSizes.touchTarget),
                        ) {
                            FawaIcon(
                                Icons.Default.Menu,
                                contentDescription = stringResource(R.string.open_menu),
                            )
                        }
                    },
                    title = {
                        Image(
                            painter = painterResource(R.drawable.clutch_wordmark),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.height(22.dp),
                            contentScale = ContentScale.Fit,
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = { if (isScores) onScoresRefresh() else onRefresh() },
                            modifier = Modifier.size(FawaIconSizes.touchTarget),
                        ) {
                            FawaIcon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = PlexColors.canvas,
                    ),
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = PlexColors.sidebar,
                    tonalElevation = 0.dp,
                ) {
                    NavigationBarItem(
                        selected = state.selectedTab == HomeTab.LIVE,
                        onClick = { onTabSelect(HomeTab.LIVE) },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (state.liveNowCount > 0) {
                                        Badge(containerColor = PlexColors.liveRed) {
                                            Text("${state.liveNowCount}")
                                        }
                                    }
                                },
                            ) {
                                FawaIcon(Icons.Default.Sports, contentDescription = null)
                            }
                        },
                        label = { Text(stringResource(R.string.menu_live)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = PlexColors.accentBright,
                            selectedTextColor = PlexColors.accentBright,
                            indicatorColor = PlexColors.accent.copy(alpha = 0.16f),
                            unselectedIconColor = PlexColors.textSecondary,
                            unselectedTextColor = PlexColors.textSecondary,
                        ),
                    )
                    NavigationBarItem(
                        selected = state.selectedTab == HomeTab.SCORES,
                        onClick = { onTabSelect(HomeTab.SCORES) },
                        icon = { FawaIcon(Icons.Default.Scoreboard, contentDescription = null) },
                        label = { Text(stringResource(R.string.menu_scores)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = PlexColors.accentBright,
                            selectedTextColor = PlexColors.accentBright,
                            indicatorColor = PlexColors.accent.copy(alpha = 0.16f),
                            unselectedIconColor = PlexColors.textSecondary,
                            unselectedTextColor = PlexColors.textSecondary,
                        ),
                    )
                    NavigationBarItem(
                        selected = state.selectedTab == HomeTab.NEWS,
                        onClick = { onTabSelect(HomeTab.NEWS) },
                        icon = { FawaIcon(Icons.Default.Newspaper, contentDescription = null) },
                        label = { Text(stringResource(R.string.menu_news)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = PlexColors.accentBright,
                            selectedTextColor = PlexColors.accentBright,
                            indicatorColor = PlexColors.accent.copy(alpha = 0.16f),
                            unselectedIconColor = PlexColors.textSecondary,
                            unselectedTextColor = PlexColors.textSecondary,
                        ),
                    )
                }
            },
            containerColor = PlexColors.canvas,
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                FawaSearchBar(
                    query = state.searchQuery,
                    onQueryChange = onSearchQueryChange,
                )
                if (state.selectedTab == HomeTab.LIVE && state.liveItems.isNotEmpty()) {
                    StatusFilterChips(
                        selected = state.statusFilter,
                        liveNowCount = state.liveNowCount,
                        comingSoonCount = state.comingSoonCount,
                        onSelect = onStatusFilterSelect,
                    )
                    CategoryChips(
                        categories = state.liveCategories,
                        selected = state.selectedCategory,
                        onSelect = onCategorySelect,
                    )
                }
                PullToRefreshBox(
                    isRefreshing = refreshing,
                    onRefresh = { if (isScores) onScoresRefresh() else onRefresh() },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (isScores) {
                        ScoresScreen(
                            state = scoresState,
                            searchQuery = state.searchQuery,
                            onLeagueSelect = onScoreLeagueSelect,
                            onScoreGameClick = onScoreGameClick,
                        )
                    } else when {
                        state.error != null && state.items.isEmpty() -> {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    stringResource(R.string.error_load),
                                    color = MaterialTheme.colorScheme.error,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = onRefresh,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = PlexColors.accent,
                                        contentColor = PlexColors.canvas,
                                    ),
                                ) {
                                    Text(stringResource(R.string.retry), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        state.isLoading && state.items.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = PlexColors.accent)
                            }
                        }
                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = gridCellMin),
                                contentPadding = PaddingValues(
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 4.dp,
                                    bottom = 24.dp,
                                ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    LastUpdatedLabel(
                                        updatedAtMillis = state.lastUpdatedMillis,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }
                                if (listItems.isEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Column(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 32.dp, horizontal = 16.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Text(
                                                if (state.searchQuery.isNotBlank()) {
                                                    stringResource(R.string.search_empty)
                                                } else if (state.selectedTab == HomeTab.LIVE) {
                                                    stringResource(R.string.empty_live)
                                                } else {
                                                    stringResource(R.string.empty_news)
                                                },
                                                textAlign = TextAlign.Center,
                                                color = PlexColors.textSecondary,
                                            )
                                            if (hasActiveFilters) {
                                                OutlinedButton(onClick = onClearFilters) {
                                                    Text(stringResource(R.string.reset_filters))
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    items(listItems, key = { it.id }) { item ->
                                        EventCard(
                                            item = item,
                                            onClick = { onItemClick(item) },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
