package com.example.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.sonoraAmbientGlow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.account.YouTubeLoginScreen
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.SonoraIcons
import com.example.ui.home.HomeScreen
import com.example.ui.library.DownloadsQueueScreen
import com.example.ui.library.LibraryScreen
import com.example.ui.library.PlaylistDetailScreen
import com.example.ui.player.NowPlayingScreen
import com.example.ui.player.PlayerViewModel
import com.example.ui.search.SearchScreen
import com.example.ui.settings.AppUpdateScreen
import com.example.ui.settings.CacheQualityScreen
import com.example.ui.settings.EqualizerScreen
import com.example.ui.settings.SecurityScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.TasteProfileScreen
import com.example.ui.settings.YouTubeAccountScreen
import com.example.ui.settings.YouTubeSignOutConfirmScreen
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.launch

private data class TopLevelDestination(
    val route: SonoraRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelDestinations = listOf(
    TopLevelDestination(
        route = SonoraRoute.Home,
        label = "Главная",
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_home"
    ),
    TopLevelDestination(
        route = SonoraRoute.Search,
        label = "Поиск",
        selectedIcon = Icons.Rounded.Search,
        unselectedIcon = Icons.Outlined.Search,
        testTag = "nav_search"
    ),
    TopLevelDestination(
        route = SonoraRoute.Library,
        label = "Медиатека",
        selectedIcon = SonoraIcons.LibraryMusic,
        unselectedIcon = SonoraIcons.LibraryMusicOutlined,
        testTag = "nav_library"
    ),
    TopLevelDestination(
        route = SonoraRoute.Settings,
        label = "Настройки",
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings"
    )
)

@Composable
fun SonoraNavHost(
    pendingSearchQuery: String? = null,
    pendingSearchAutoPlay: Boolean = false,
    onConsumePendingSearchQuery: () -> Unit = {},
    startupUpdateTag: String? = null,
    onConsumeStartupUpdate: () -> Unit = {},
    playerViewModel: PlayerViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isNowPlayingScreen = currentDestination?.hasRoute<SonoraRoute.NowPlaying>() == true
    val isFullScreenOverlay = isNowPlayingScreen ||
        currentDestination?.hasRoute<SonoraRoute.YouTubeLogin>() == true ||
        currentDestination?.hasRoute<SonoraRoute.EqualizerSettings>() == true ||
        currentDestination?.hasRoute<SonoraRoute.CacheQualitySettings>() == true ||
        currentDestination?.hasRoute<SonoraRoute.YouTubeAccountSettings>() == true ||
        currentDestination?.hasRoute<SonoraRoute.YouTubeSignOutConfirm>() == true ||
        currentDestination?.hasRoute<SonoraRoute.AppUpdateSettings>() == true ||
        currentDestination?.hasRoute<SonoraRoute.SecuritySettings>() == true ||
        currentDestination?.hasRoute<SonoraRoute.DownloadsQueue>() == true ||
        currentDestination?.hasRoute<SonoraRoute.TasteProfile>() == true

    val playerUiState by playerViewModel.uiState.collectAsStateWithLifecycle()
    val youtubeSessionExpiredMessage by playerViewModel.youtubeSessionExpiredMessage.collectAsStateWithLifecycle()
    val playbackState = playerUiState.playbackState
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var pendingLibraryTab by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(playbackState.errorMessage, isNowPlayingScreen) {
        val message = playbackState.errorMessage
        if (!message.isNullOrBlank() && !isNowPlayingScreen) {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Повторить"
            )
            if (result == SnackbarResult.ActionPerformed) {
                playerViewModel.retryCurrentTrack()
            }
        }
    }

    LaunchedEffect(youtubeSessionExpiredMessage) {
        val expiredMsg = youtubeSessionExpiredMessage
        if (!expiredMsg.isNullOrBlank()) {
            val result = snackbarHostState.showSnackbar(
                message = expiredMsg,
                actionLabel = "Войти"
            )
            playerViewModel.dismissYouTubeSessionExpired()
            if (result == SnackbarResult.ActionPerformed) {
                navController.navigate(SonoraRoute.YouTubeLogin(resetSession = true))
            }
        }
    }

    LaunchedEffect(isNowPlayingScreen) {
        if (isNowPlayingScreen) {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    LaunchedEffect(startupUpdateTag) {
        val tag = startupUpdateTag
        if (!tag.isNullOrBlank()) {
            val result = snackbarHostState.showSnackbar(
                message = "Доступно обновление безопасности Sonora $tag",
                actionLabel = "Открыть"
            )
            if (result == SnackbarResult.ActionPerformed) {
                navController.navigate(SonoraRoute.AppUpdateSettings)
            }
            onConsumeStartupUpdate()
        }
    }

    fun showMessage(message: String) {
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun navigateTopLevel(route: SonoraRoute) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pendingSearchQuery) {
        if (!pendingSearchQuery.isNullOrBlank()) {
            navigateTopLevel(SonoraRoute.Search)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 700.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(
                            bottom = if (useNavigationRail && playbackState.currentTrack != null && !isFullScreenOverlay) {
                                84.dp
                            } else {
                                0.dp
                            }
                        )
                )
            },
            bottomBar = {
                if (!isFullScreenOverlay && !useNavigationRail) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MiniPlayerBar(
                            playbackState = playbackState,
                            progressFlow = playerViewModel.playbackProgress,
                            onOpenNowPlaying = { navController.navigate(SonoraRoute.NowPlaying) },
                            onTogglePlayPause = playerViewModel::togglePlayPause,
                            onSkipNext = playerViewModel::skipNext,
                            onSkipPrevious = playerViewModel::skipPrevious,
                            onRetry = playerViewModel::retryCurrentTrack
                        )
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
                            ),
                            shadowElevation = 14.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                topLevelDestinations.forEach { dest ->
                                    val selected = currentDestination?.hasRoute(dest.route::class) == true
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .minimumInteractiveComponentSize()
                                            .clip(CircleShape)
                                            .background(
                                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                                            )
                                            .clickable { navigateTopLevel(dest.route) }
                                            .padding(vertical = 8.dp, horizontal = 4.dp)
                                            .testTag(dest.testTag),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = dest.label,
                                                tint = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = dest.label,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                    letterSpacing = 0.sp
                                                ),
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (!isNowPlayingScreen) Modifier.sonoraAmbientGlow() else Modifier)
            ) {
                if (!isFullScreenOverlay && useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.onBackground,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                ) {
                    AnimatedVisibility(visible = !playerUiState.isOnline && !isFullScreenOverlay) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .testTag("offline_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = SonoraIcons.WifiOff,
                                contentDescription = "Офлайн",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Офлайн-режим • Воспроизведение скачанных и кэшированных треков",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                    ) {
                        val navBarBottom = WindowInsets.navigationBars
                            .asPaddingValues()
                            .calculateBottomPadding()
                        val contentPadding = if (useNavigationRail) {
                            PaddingValues(
                                bottom = navBarBottom + if (playbackState.currentTrack != null) 88.dp else 16.dp
                            )
                        } else {
                            innerPadding
                        }

                        val navModifier = when {
                            isFullScreenOverlay -> Modifier.fillMaxSize()
                            !playerUiState.isOnline -> Modifier.fillMaxSize()
                            else -> Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                        }

                        NavHost(
                            navController = navController,
                            startDestination = SonoraRoute.Home,
                            modifier = navModifier
                        ) {
                            composable<SonoraRoute.Home> {
                                HomeScreen(
                                    onNavigateToSearch = { navigateTopLevel(SonoraRoute.Search) },
                                    onOpenPlaylist = { playlistId ->
                                        navController.navigate(SonoraRoute.PlaylistDetail(playlistId))
                                    },
                                    onOpenSettings = { navigateTopLevel(SonoraRoute.Settings) },
                                    onOpenFavorites = {
                                        pendingLibraryTab = 1
                                        navigateTopLevel(SonoraRoute.Library)
                                    },
                                    onOpenNowPlaying = { navController.navigate(SonoraRoute.NowPlaying) },
                                    onOpenLibraryPlaylists = {
                                        pendingLibraryTab = 0
                                        navigateTopLevel(SonoraRoute.Library)
                                    },
                                    onOpenHistory = {
                                        pendingLibraryTab = 3
                                        navigateTopLevel(SonoraRoute.Library)
                                    },
                                    onOpenTasteProfile = {
                                        navController.navigate(SonoraRoute.TasteProfile)
                                    },
                                    bottomContentPadding = contentPadding,
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.Search> {
                                SearchScreen(
                                    bottomContentPadding = contentPadding,
                                    onShowMessage = ::showMessage,
                                    onOpenPlaylist = { playlistId ->
                                        navController.navigate(SonoraRoute.PlaylistDetail(playlistId))
                                    },
                                    pendingQuery = pendingSearchQuery,
                                    pendingAutoPlay = pendingSearchAutoPlay,
                                    onConsumePendingQuery = onConsumePendingSearchQuery
                                )
                            }

                            composable<SonoraRoute.Library> {
                                LibraryScreen(
                                    onOpenPlaylist = { playlistId ->
                                        navController.navigate(SonoraRoute.PlaylistDetail(playlistId))
                                    },
                                    onOpenYouTubeLogin = {
                                        navController.navigate(SonoraRoute.YouTubeLogin(resetSession = false))
                                    },
                                    onOpenDownloadsQueue = {
                                        navController.navigate(SonoraRoute.DownloadsQueue)
                                    },
                                    onOpenTasteProfile = {
                                        navController.navigate(SonoraRoute.TasteProfile)
                                    },
                                    bottomContentPadding = contentPadding,
                                    onShowMessage = ::showMessage,
                                    requestedTab = pendingLibraryTab,
                                    onConsumeRequestedTab = { pendingLibraryTab = null }
                                )
                            }

                            composable<SonoraRoute.Settings> {
                                SettingsScreen(
                                    onOpenYouTubeLogin = { resetSession ->
                                        navController.navigate(SonoraRoute.YouTubeLogin(resetSession = resetSession))
                                    },
                                    bottomContentPadding = contentPadding,
                                    onShowMessage = ::showMessage,
                                    onOpenAppUpdate = { navController.navigate(SonoraRoute.AppUpdateSettings) },
                                    onOpenEqualizer = { navController.navigate(SonoraRoute.EqualizerSettings) },
                                    onOpenCacheQuality = { navController.navigate(SonoraRoute.CacheQualitySettings) },
                                    onOpenYouTubeAccount = { navController.navigate(SonoraRoute.YouTubeAccountSettings) },
                                    onOpenSignOutConfirm = { navController.navigate(SonoraRoute.YouTubeSignOutConfirm) },
                                    onOpenSecuritySettings = { navController.navigate(SonoraRoute.SecuritySettings) },
                                    onOpenDownloadsQueue = { navController.navigate(SonoraRoute.DownloadsQueue) },
                                    onOpenTasteProfile = { navController.navigate(SonoraRoute.TasteProfile) }
                                )
                            }

                            composable<SonoraRoute.SecuritySettings> {
                                SecurityScreen(
                                    onBack = { navController.popBackStack() },
                                    onOpenAppUpdate = { navController.navigate(SonoraRoute.AppUpdateSettings) },
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.AppUpdateSettings> {
                                AppUpdateScreen(
                                    onBack = { navController.popBackStack() },
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.EqualizerSettings> {
                                EqualizerScreen(
                                    onBack = { navController.popBackStack() },
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.CacheQualitySettings> {
                                CacheQualityScreen(
                                    onBack = { navController.popBackStack() },
                                    onShowMessage = ::showMessage,
                                    onOpenDownloadsQueue = { navController.navigate(SonoraRoute.DownloadsQueue) }
                                )
                            }

                            composable<SonoraRoute.DownloadsQueue> {
                                DownloadsQueueScreen(
                                    onBack = { navController.popBackStack() },
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.TasteProfile> {
                                TasteProfileScreen(
                                    onBack = { navController.popBackStack() },
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.YouTubeAccountSettings> {
                                YouTubeAccountScreen(
                                    onBack = { navController.popBackStack() },
                                    onOpenLogin = { resetSession ->
                                        navController.navigate(SonoraRoute.YouTubeLogin(resetSession = resetSession))
                                    },
                                    onOpenSignOutConfirm = {
                                        navController.navigate(SonoraRoute.YouTubeSignOutConfirm)
                                    },
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.YouTubeSignOutConfirm> {
                                YouTubeSignOutConfirmScreen(
                                    onBack = { navController.popBackStack() },
                                    onCompleted = { message ->
                                        showMessage(message)
                                        navController.popBackStack()
                                    }
                                )
                            }

                            composable<SonoraRoute.PlaylistDetail> {
                                PlaylistDetailScreen(
                                    onBack = { navController.popBackStack() },
                                    bottomContentPadding = contentPadding,
                                    onShowMessage = ::showMessage
                                )
                            }

                            composable<SonoraRoute.NowPlaying> {
                                NowPlayingScreen(
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SonoraRoute.YouTubeLogin> { entry ->
                                val route = entry.toRoute<SonoraRoute.YouTubeLogin>()
                                YouTubeLoginScreen(
                                    resetSession = route.resetSession,
                                    onBack = { navController.popBackStack() },
                                    onLoginSuccess = { message ->
                                        showMessage(message)
                                        navController.popBackStack()
                                    },
                                    onShowMessage = ::showMessage
                                )
                            }
                        }

                        if (!isFullScreenOverlay && useNavigationRail) {
                            MiniPlayerBar(
                                playbackState = playbackState,
                                progressFlow = playerViewModel.playbackProgress,
                                onOpenNowPlaying = { navController.navigate(SonoraRoute.NowPlaying) },
                                onTogglePlayPause = playerViewModel::togglePlayPause,
                                onSkipNext = playerViewModel::skipNext,
                                onSkipPrevious = playerViewModel::skipPrevious,
                                onRetry = playerViewModel::retryCurrentTrack,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
