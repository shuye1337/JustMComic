package com.justmcomic.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.justmcomic.app.core.AppContainer
import com.justmcomic.app.ui.common.viewModelFactory
import com.justmcomic.app.ui.screens.auth.LoginScreen
import com.justmcomic.app.ui.screens.auth.LoginViewModel
import com.justmcomic.app.ui.screens.bookshelf.BookshelfScreen
import com.justmcomic.app.ui.screens.bookshelf.BookshelfViewModel
import com.justmcomic.app.ui.screens.bookshelf.OfflineAlbumDetailScreen
import com.justmcomic.app.ui.screens.checkin.DailyCheckinScreen
import com.justmcomic.app.ui.screens.checkin.DailyCheckinViewModel
import com.justmcomic.app.ui.screens.detail.AlbumDetailScreen
import com.justmcomic.app.ui.screens.detail.AlbumDetailViewModel
import com.justmcomic.app.ui.screens.discover.DiscoverScreen
import com.justmcomic.app.ui.screens.discover.DiscoverViewModel
import com.justmcomic.app.ui.screens.forum.ForumScreen
import com.justmcomic.app.ui.screens.forum.ForumViewModel
import com.justmcomic.app.ui.screens.novel.NovelDetailScreen
import com.justmcomic.app.ui.screens.novel.NovelDetailViewModel
import com.justmcomic.app.ui.screens.novel.NovelReaderScreen
import com.justmcomic.app.ui.screens.novel.NovelReaderViewModel
import com.justmcomic.app.ui.screens.profile.FavoriteTagsScreen
import com.justmcomic.app.ui.screens.profile.FavoriteTagsViewModel
import com.justmcomic.app.ui.screens.profile.ProfileScreen
import com.justmcomic.app.ui.screens.profile.ProfileViewModel
import com.justmcomic.app.ui.screens.promote.PromoteListScreen
import com.justmcomic.app.ui.screens.promote.PromoteListViewModel
import com.justmcomic.app.ui.screens.reader.ReaderScreen
import com.justmcomic.app.ui.screens.reader.ReaderViewModel
import com.justmcomic.app.ui.screens.search.SearchContentMode
import com.justmcomic.app.ui.screens.search.SearchScreen
import com.justmcomic.app.ui.screens.search.SearchViewModel
import com.justmcomic.app.ui.screens.settings.SettingsScreen
import com.justmcomic.app.ui.screens.settings.SettingsViewModel
import com.justmcomic.jm.JmSearchTarget

private data class TopLevelDestination(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val topLevelDestinations = listOf(
    TopLevelDestination(
        route = DiscoverRoute,
        label = "发现",
        selectedIcon = Icons.Rounded.Explore,
        unselectedIcon = Icons.Outlined.Explore,
    ),
    TopLevelDestination(
        route = BookshelfRoute,
        label = "书架",
        selectedIcon = Icons.Rounded.AutoStories,
        unselectedIcon = Icons.Outlined.AutoStories,
    ),
    TopLevelDestination(
        route = ProfileRoute,
        label = "我的",
        selectedIcon = Icons.Rounded.Person,
        unselectedIcon = Icons.Outlined.Person,
    ),
)

@Composable
fun JustMComicNavHost(
    container: AppContainer,
    navController: NavHostController = rememberNavController(),
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val isTopLevel = currentDest == null ||
        currentDest.hasRoute<DiscoverRoute>() ||
        currentDest.hasRoute<BookshelfRoute>() ||
        currentDest.hasRoute<ProfileRoute>()

    val useWideRail = LocalConfiguration.current.screenWidthDp >= 600

    fun navigateTopLevel(dest: TopLevelDestination) {
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val discoverViewModel: DiscoverViewModel = viewModel(
        factory = viewModelFactory {
            DiscoverViewModel(container.jmClientManager, container.offlineDownloadManager)
        },
    )
    val bookshelfViewModel: BookshelfViewModel = viewModel(
        factory = viewModelFactory {
            BookshelfViewModel(
                clientManager = container.jmClientManager,
                authSessionRepository = container.authSessionRepository,
                readingHistoryRepository = container.readingHistoryRepository,
                offlineDownloadManager = container.offlineDownloadManager,
            )
        },
    )
    val profileViewModel: ProfileViewModel = viewModel(
        factory = viewModelFactory {
            ProfileViewModel(
                authSessionRepository = container.authSessionRepository,
                settingsRepository = container.settingsRepository,
                clientManager = container.jmClientManager,
            )
        },
    )

    Scaffold(
        bottomBar = {
            if (isTopLevel && !useWideRail) {
                ShortNavigationBar {
                    topLevelDestinations.forEach { dest ->
                        val selected = when (dest.route) {
                            is DiscoverRoute -> currentDest?.hasRoute<DiscoverRoute>() == true
                            is BookshelfRoute -> currentDest?.hasRoute<BookshelfRoute>() == true
                            is ProfileRoute -> currentDest?.hasRoute<ProfileRoute>() == true
                            else -> false
                        }
                        ShortNavigationBarItem(
                            selected = selected,
                            onClick = { navigateTopLevel(dest) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = dest.label,
                                )
                            },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = if (isTopLevel && !useWideRail) innerPadding.calculateBottomPadding() else androidx.compose.ui.unit.Dp.Hairline),
        ) {
            if (isTopLevel && useWideRail) {
                WideNavigationRail(
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    topLevelDestinations.forEach { dest ->
                        val selected = when (dest.route) {
                            is DiscoverRoute -> currentDest?.hasRoute<DiscoverRoute>() == true
                            is BookshelfRoute -> currentDest?.hasRoute<BookshelfRoute>() == true
                            is ProfileRoute -> currentDest?.hasRoute<ProfileRoute>() == true
                            else -> false
                        }
                        WideNavigationRailItem(
                            railExpanded = false,
                            selected = selected,
                            onClick = { navigateTopLevel(dest) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = dest.label,
                                )
                            },
                            label = { Text(dest.label) },
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = DiscoverRoute,
                ) {
                    composable<DiscoverRoute> {
                        DiscoverScreen(
                            viewModel = discoverViewModel,
                            onOpenSearch = { query, target ->
                                navController.navigate(SearchRoute(query, target.name))
                            },
                            onOpenPromoteList = { promoteId, title ->
                                navController.navigate(PromoteListRoute(promoteId, title))
                            },
                            onOpenAlbum = { albumId, title, author ->
                                navController.navigate(AlbumDetailRoute(albumId, title, author))
                            },
                            onOpenNovel = { novelId, title, author, cover ->
                                navController.navigate(NovelDetailRoute(novelId, title, author, cover))
                            },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<BookshelfRoute> {
                        BookshelfScreen(
                            viewModel = bookshelfViewModel,
                            onOpenAlbum = { albumId, title, author ->
                                navController.navigate(AlbumDetailRoute(albumId, title, author))
                            },
                            onOpenReader = { photoId, albumId, startPage, offlineOnly ->
                                navController.navigate(ReaderRoute(photoId, albumId, startPage, offlineOnly))
                            },
                            onOpenOfflineAlbum = { albumId ->
                                navController.navigate(OfflineAlbumDetailRoute(albumId))
                            },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<ProfileRoute> {
                        ProfileScreen(
                            viewModel = profileViewModel,
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenDailyCheckin = { navController.navigate(DailyCheckinRoute) },
                            onOpenForum = { navController.navigate(ForumRoute) },
                            onOpenFavoriteTags = { navController.navigate(FavoriteTagsRoute) },
                            onOpenSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<SearchRoute> { entry ->
                        val args = entry.toRoute<SearchRoute>()
                        val target = runCatching { JmSearchTarget.valueOf(args.initialTarget) }
                            .getOrDefault(JmSearchTarget.SITE)
                        val vm: SearchViewModel = viewModel(
                            factory = viewModelFactory {
                                SearchViewModel(
                                    initialQuery = args.initialQuery,
                                    initialTarget = target,
                                    initialMode = if (args.initialNovelMode) {
                                        SearchContentMode.NOVEL
                                    } else {
                                        SearchContentMode.COMIC
                                    },
                                    clientManager = container.jmClientManager,
                                    searchHistoryRepository = container.searchHistoryRepository,
                                    offlineDownloadManager = container.offlineDownloadManager,
                                )
                            },
                        )
                        SearchScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = { albumId, title, author ->
                                navController.navigate(AlbumDetailRoute(albumId, title, author))
                            },
                            onOpenNovel = { novelId, title, author, cover ->
                                navController.navigate(NovelDetailRoute(novelId, title, author, cover))
                            },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<PromoteListRoute> { entry ->
                        val args = entry.toRoute<PromoteListRoute>()
                        val vm: PromoteListViewModel = viewModel(
                            factory = viewModelFactory {
                                PromoteListViewModel(
                                    promoteId = args.promoteId,
                                    clientManager = container.jmClientManager,
                                    offlineDownloadManager = container.offlineDownloadManager,
                                )
                            },
                        )
                        PromoteListScreen(
                            title = args.title,
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = { albumId, title, author ->
                                navController.navigate(AlbumDetailRoute(albumId, title, author))
                            },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<AlbumDetailRoute> { entry ->
                        val args = entry.toRoute<AlbumDetailRoute>()
                        val vm: AlbumDetailViewModel = viewModel(
                            factory = viewModelFactory {
                                AlbumDetailViewModel(
                                    albumId = args.albumId,
                                    previewTitle = args.previewTitle,
                                    previewAuthor = args.previewAuthor,
                                    clientManager = container.jmClientManager,
                                    authSessionRepository = container.authSessionRepository,
                                    readingHistoryRepository = container.readingHistoryRepository,
                                    offlineDownloadManager = container.offlineDownloadManager,
                                )
                            },
                        )
                        AlbumDetailScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenReader = { photoId, albumId, startPage, offlineOnly ->
                                navController.navigate(ReaderRoute(photoId, albumId, startPage, offlineOnly))
                            },
                            onOpenSearch = { q, t ->
                                navController.navigate(SearchRoute(q, t.name))
                            },
                            onOpenAlbum = { aid, title, author ->
                                navController.navigate(AlbumDetailRoute(aid, title, author))
                            },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<ReaderRoute> { entry ->
                        val args = entry.toRoute<ReaderRoute>()
                        val appContext = LocalContext.current.applicationContext
                        val vm: ReaderViewModel = viewModel(
                            factory = viewModelFactory {
                                ReaderViewModel(
                                    initialPhotoId = args.photoId,
                                    initialAlbumId = args.albumId,
                                    initialStartPage = args.startPage,
                                    offlineOnly = args.offlineOnly,
                                    context = appContext,
                                    clientManager = container.jmClientManager,
                                    settingsRepository = container.settingsRepository,
                                    readingHistoryRepository = container.readingHistoryRepository,
                                    offlineDownloadManager = container.offlineDownloadManager,
                                    imageLoader = container.imageLoader,
                                    imageDiskStore = container.imageDiskStore,
                                    networkMonitor = container.networkMonitor,
                                    priorityGate = container.readerPriorityGate,
                                )
                            },
                        )
                        ReaderScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<LoginRoute> {
                        val vm: LoginViewModel = viewModel(
                            factory = viewModelFactory { LoginViewModel(container.jmClientManager) },
                        )
                        LoginScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable<DailyCheckinRoute> {
                        val vm: DailyCheckinViewModel = viewModel(
                            factory = viewModelFactory {
                                DailyCheckinViewModel(container.jmClientManager, container.authSessionRepository)
                            },
                        )
                        DailyCheckinScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<ForumRoute> {
                        val vm: ForumViewModel = viewModel(
                            factory = viewModelFactory {
                                ForumViewModel(container.jmClientManager, container.authSessionRepository)
                            },
                        )
                        ForumScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = { albumId -> navController.navigate(AlbumDetailRoute(albumId)) },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<SettingsRoute> {
                        val appContext = LocalContext.current.applicationContext
                        val vm: SettingsViewModel = viewModel(
                            factory = viewModelFactory {
                                SettingsViewModel(
                                    context = appContext,
                                    settingsRepository = container.settingsRepository,
                                    clientManager = container.jmClientManager,
                                    offlineDownloadManager = container.offlineDownloadManager,
                                    imageLoader = container.imageLoader,
                                )
                            },
                        )
                        SettingsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                        )
                    }

                    composable<OfflineAlbumDetailRoute> { entry ->
                        val args = entry.toRoute<OfflineAlbumDetailRoute>()
                        OfflineAlbumDetailScreen(
                            albumId = args.albumId,
                            offlineDownloadManager = container.offlineDownloadManager,
                            onBack = { navController.popBackStack() },
                            onOpenReader = { photoId, albumId, startPage, offlineOnly ->
                                navController.navigate(ReaderRoute(photoId, albumId, startPage, offlineOnly))
                            },
                            onOpenOnlineDetail = { albumId ->
                                navController.navigate(AlbumDetailRoute(albumId))
                            },
                        )
                    }

                    composable<NovelDetailRoute> { entry ->
                        val args = entry.toRoute<NovelDetailRoute>()
                        val vm: NovelDetailViewModel = viewModel(
                            factory = viewModelFactory {
                                NovelDetailViewModel(
                                    novelId = args.novelId,
                                    previewTitle = args.previewTitle,
                                    previewAuthor = args.previewAuthor,
                                    previewCover = args.previewCover,
                                    clientManager = container.jmClientManager,
                                )
                            },
                        )
                        NovelDetailScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenReader = { ncid, novelId, novelTitle, chapterTitle ->
                                navController.navigate(NovelReaderRoute(ncid, novelId, novelTitle, chapterTitle))
                            },
                            onOpenRelatedNovel = { nid, title, author, cover ->
                                navController.navigate(NovelDetailRoute(nid, title, author, cover))
                            },
                            onOpenSearch = { q, t ->
                                navController.navigate(SearchRoute(q, t.name))
                            },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<NovelReaderRoute> { entry ->
                        val args = entry.toRoute<NovelReaderRoute>()
                        val vm: NovelReaderViewModel = viewModel(
                            factory = viewModelFactory {
                                NovelReaderViewModel(
                                    initialNcid = args.ncid,
                                    novelId = args.novelId,
                                    novelTitle = args.novelTitle,
                                    chapterTitle = args.chapterTitle,
                                    clientManager = container.jmClientManager,
                                )
                            },
                        )
                        NovelReaderScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }

                    composable<FavoriteTagsRoute> {
                        val vm: FavoriteTagsViewModel = viewModel(
                            factory = viewModelFactory {
                                FavoriteTagsViewModel(
                                    clientManager = container.jmClientManager,
                                    authSessionRepository = container.authSessionRepository,
                                )
                            },
                        )
                        FavoriteTagsScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                            onOpenSearch = { q, t ->
                                navController.navigate(SearchRoute(q, t.name))
                            },
                            onOpenLogin = { navController.navigate(LoginRoute) },
                            onOpenNetworkSettings = { navController.navigate(SettingsRoute) },
                        )
                    }
                }
            }
        }
    }
}
