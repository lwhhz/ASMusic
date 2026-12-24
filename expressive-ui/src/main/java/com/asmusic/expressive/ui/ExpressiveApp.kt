@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.asmusic.expressive.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.NextPlan
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asmusic.expressive.ui.components.CoverArt
import com.asmusic.expressive.ui.components.ExpressivePlayButton
import com.asmusic.expressive.ui.components.MiniLyricTicker
import com.asmusic.expressive.ui.components.SeekCapsule
import com.asmusic.expressive.ui.components.ShapedIconButton
import com.asmusic.expressive.ui.components.ShapedPanel
import com.asmusic.expressive.ui.design.ExpressiveShapes
import com.asmusic.expressive.ui.design.ExpressiveTheme
import com.asmusic.expressive.ui.design.LocalArtwork
import com.asmusic.expressive.ui.design.LocalReduceMotion
import com.asmusic.expressive.ui.design.LyricsIndex
import com.asmusic.expressive.ui.design.PlaybackShapeGlyph
import com.asmusic.expressive.ui.design.PlayerSheetState
import com.asmusic.expressive.ui.design.coverDerivedColorScheme
import com.asmusic.expressive.ui.design.rememberExpressiveScheme
import com.asmusic.expressive.ui.design.toExpressiveShape
import com.asmusic.expressive.ui.port.CoverColorModeUi
import com.asmusic.expressive.ui.port.LyricsUi
import com.asmusic.expressive.ui.port.MotionModeUi
import com.asmusic.expressive.ui.port.MusicPorts
import com.asmusic.expressive.ui.screens.AccountsScreen
import com.asmusic.expressive.ui.screens.AlbumDetailScreen
import com.asmusic.expressive.ui.screens.ArtistDetailScreen
import com.asmusic.expressive.ui.screens.DiscoverScreen
import com.asmusic.expressive.ui.screens.HomeScreen
import com.asmusic.expressive.ui.screens.LibraryScreen
import com.asmusic.expressive.ui.screens.LikedDetailScreen
import com.asmusic.expressive.ui.screens.LoadState
import com.asmusic.expressive.ui.screens.LocalPlaylistDetailScreen
import com.asmusic.expressive.ui.screens.PlayerScreen
import com.asmusic.expressive.ui.screens.PlaylistDetailScreen
import com.asmusic.expressive.ui.screens.ProfileScreen
import com.asmusic.expressive.ui.screens.SearchScreen
import com.asmusic.expressive.ui.screens.SelfCheckScreen
import com.asmusic.expressive.ui.screens.SettingsScreen
import com.asmusic.expressive.ui.screens.StatsScreen
import com.asmusic.expressive.ui.screens.rememberLoad
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Entry point of the Expressive front end. It only knows the [MusicPorts] contract and never imports
 * the legacy runtime, theme, backdrop or navigation code.
 */
@Composable
fun ExpressiveApp(
    ports: MusicPorts,
    systemMotionReduced: Boolean = false,
    initialTab: AppTab = AppTab.Home,
    onDarkThemeChange: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val controller = remember(ports) { AppController(ports, scope) }
    val state by controller.state.collectAsState()
    val reduceMotion =
        systemMotionReduced ||
            state.player.motionReduced ||
            state.preferences.motionMode == MotionModeUi.Reduced
    val (baseScheme, darkTheme) =
        rememberExpressiveScheme(state.preferences.themeMode, state.preferences.dynamicColor)
    val coverColorMode = state.preferences.coverColorMode
    val coverUrl = state.player.current?.coverUrl
    var coverPalette by remember { mutableStateOf<List<Int>>(emptyList()) }
    LaunchedEffect(coverUrl, coverColorMode) {
        coverPalette =
            if (coverColorMode == CoverColorModeUi.Global && !coverUrl.isNullOrBlank()) {
                runCatching { ports.artwork.palette(coverUrl) }.getOrNull().orEmpty()
            } else {
                emptyList()
            }
    }
    val globalCoverScheme =
        remember(baseScheme, coverPalette, coverColorMode) {
            if (coverColorMode == CoverColorModeUi.Global && coverPalette.isNotEmpty()) {
                coverDerivedColorScheme(baseScheme, coverPalette)
            } else {
                null
            }
        }

    LaunchedEffect(darkTheme) { onDarkThemeChange(darkTheme) }

    LaunchedEffect(Unit) {
        if (initialTab != AppTab.Home) controller.selectTab(initialTab)
    }

    ExpressiveTheme(
        preferences = state.preferences,
        systemMotionReduced = systemMotionReduced || state.player.motionReduced,
        colorSchemeOverride = globalCoverScheme,
    ) {
        CompositionLocalProvider(
            LocalArtwork provides ports.artwork,
            LocalReduceMotion provides reduceMotion,
        ) {
            AppShell(controller = controller, state = state, reduceMotion = reduceMotion)
        }
    }
}

@Composable
private fun AppShell(
    controller: AppController,
    state: AppUiState,
    reduceMotion: Boolean,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val message = state.message
    LaunchedEffect(message) {
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            controller.consumeMessage()
        }
    }
    val activeRoute = state.backStack.lastOrNull()
    val sheetScope = rememberCoroutineScope()
    val sheet = remember(sheetScope) { PlayerSheetState(sheetScope) }
    var miniBarBounds by remember { mutableStateOf<Rect?>(null) }

    // One progress drives open and close for every entry point (dock swipe, page swipe, arrow, back).
    LaunchedEffect(state.playerExpanded) {
        if (state.playerExpanded) {
            sheet.settle(1f, reduceMotion)
        } else if (sheet.overlayActive || sheet.progress > 0f) {
            sheet.settle(0f, reduceMotion)
        }
    }
    LaunchedEffect(state.player.current == null) {
        if (state.player.current == null) sheet.snap(0f)
    }

    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = !state.playerExpanded) { progressFlow ->
        try {
            progressFlow.collect { event ->
                backProgress = event.progress.coerceIn(0f, 1f)
            }
            if (state.backStack.isNotEmpty()) controller.back() else controller.ports.player.sendAppToBack()
        } finally {
            backProgress = 0f
        }
    }

    Surface(
        modifier =
            Modifier.fillMaxSize().graphicsLayer {
                val progress = if (reduceMotion) 0f else backProgress
                scaleX = 1f - 0.04f * progress
                scaleY = 1f - 0.04f * progress
                alpha = 1f - 0.06f * progress
            },
        color = MaterialTheme.colorScheme.background,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            val panelWidth =
                if (maxWidth >= 840.dp) {
                    420.dp
                } else {
                    (maxWidth * 0.42f).coerceAtLeast(280.dp)
                }
            val baseSnackbarPadding =
                if (state.playerExpanded) {
                    20.dp
                } else if (!wide) {
                    102.dp
                } else {
                    96.dp
                }

            if (wide) {
                // Medium/expanded windows keep the list visible and dock the player as a side panel.
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Row(Modifier.fillMaxSize()) {
                        AppNavigationRail(
                            selectedTab = state.tab,
                            onSelect = controller::selectTab,
                        )
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            AppContent(
                                controller = controller,
                                state = state,
                                activeRoute = activeRoute,
                                reduceMotion = reduceMotion,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                            if (state.player.current != null && !state.playerExpanded) {
                                MiniPlayerBar(
                                    controller = controller,
                                    state = state,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = state.playerExpanded,
                            enter =
                                if (reduceMotion) {
                                    fadeIn(tween(0))
                                } else {
                                    slideInVertically(tween(320)) { it } + fadeIn(tween(220))
                                },
                            exit =
                                if (reduceMotion) {
                                    fadeOut(tween(0))
                                } else {
                                    slideOutVertically(tween(260)) { it } + fadeOut(tween(180))
                                },
                        ) {
                            Surface(
                                modifier = Modifier.width(panelWidth).fillMaxHeight(),
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 2.dp,
                                shadowElevation = 3.dp,
                            ) {
                                PlayerScreen(controller = controller, state = state, dockSidePanel = true)
                            }
                        }
                    }
                }
            } else {
                val sheetUpTravelPx = with(LocalDensity.current) { (maxHeight * 0.5f).toPx() }
                val baseSemanticsModifier =
                    if (sheet.overlayActive) Modifier.clearAndSetSemantics {} else Modifier
                // The app, dock and navigation bar stay composed underneath the player sheet so the
                // dock can grow continuously into the full-screen player and collapse back into place.
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).then(baseSemanticsModifier)) {
                    Column(Modifier.fillMaxSize()) {
                        AppContent(
                            controller = controller,
                            state = state,
                            activeRoute = activeRoute,
                            reduceMotion = reduceMotion,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        if (state.player.current != null) {
                            MiniPlayerBar(
                                controller = controller,
                                state = state,
                                sheet = sheet,
                                sheetTravelPx = sheetUpTravelPx,
                                onBarBounds = { miniBarBounds = it },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                        if (activeRoute == null) {
                            AppNavigationBar(selectedTab = state.tab, onSelect = controller::selectTab)
                        }
                    }
                }
                if (sheet.overlayActive && state.player.current != null) {
                    PlayerSheetOverlay(
                        controller = controller,
                        state = state,
                        sheet = sheet,
                        miniBarBounds = miniBarBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = baseSnackbarPadding),
            )
        }
    }
}

@Composable
private fun AppContent(
    controller: AppController,
    state: AppUiState,
    activeRoute: AppRoute?,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    Crossfade(
        targetState = activeRoute ?: state.tab,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 220),
        label = "app-content",
        modifier = modifier,
    ) { target ->
        when (target) {
            AppTab.Home -> HomeScreen(controller, state)
            AppTab.Discover -> DiscoverScreen(controller, state)
            AppTab.Library -> LibraryScreen(controller, state)
            AppTab.Profile -> ProfileScreen(controller, state)
            AppRoute.Search -> SearchScreen(controller)
            is AppRoute.PlaylistDetail -> PlaylistDetailScreen(target, controller, state)
            is AppRoute.AlbumDetail -> AlbumDetailScreen(target, controller, state)
            is AppRoute.ArtistDetail -> ArtistDetailScreen(target, controller, state)
            is AppRoute.LocalPlaylistDetail -> LocalPlaylistDetailScreen(target, controller, state)
            AppRoute.LikedDetail -> LikedDetailScreen(controller, state)
            AppRoute.Settings -> SettingsScreen(controller, state)
            AppRoute.Accounts -> AccountsScreen(controller, state)
            AppRoute.Stats -> StatsScreen(controller, state)
            AppRoute.SelfCheck -> SelfCheckScreen(controller, state)
            else -> HomeScreen(controller, state)
        }
    }
}

@Composable
private fun AppNavigationBar(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
    ) {
        AppTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = null,
                    )
                },
                label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}

@Composable
private fun AppNavigationRail(
    selectedTab: AppTab,
    onSelect: (AppTab) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        header = { Spacer(Modifier.height(12.dp)) },
    ) {
        AppTab.entries.forEach { tab ->
            val selected = tab == selectedTab
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(tab) },
                icon = {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.label,
                    )
                },
                label = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}

private fun tabIcon(
    tab: AppTab,
    selected: Boolean,
): ImageVector =
    when (tab) {
        AppTab.Home -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
        AppTab.Discover -> if (selected) Icons.Rounded.Explore else Icons.Outlined.Explore
        AppTab.Library -> if (selected) Icons.Rounded.LibraryMusic else Icons.Outlined.LibraryMusic
        AppTab.Profile -> if (selected) Icons.Rounded.Person else Icons.Outlined.Person
    }

@Composable
private fun MiniPlayerBar(
    controller: AppController,
    state: AppUiState,
    sheet: PlayerSheetState? = null,
    sheetTravelPx: Float = 0f,
    onBarBounds: ((Rect) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val track = state.player.current ?: return
    val prefs = state.preferences
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val openThresholdPx = with(density) { 60.dp.toPx() }
    var upwardDrag by remember { mutableFloatStateOf(0f) }
    val settleLift = remember { Animatable(0f) }
    val wideDragUpModifier =
        Modifier
            .graphicsLayer {
                val lift = if (reduceMotion) 0f else upwardDrag + settleLift.value
                translationY = -lift * 0.42f
                val growth = 1f + (lift / (openThresholdPx * 4f)).coerceIn(0f, 0.03f)
                scaleX = growth
                scaleY = growth
            }.pointerInput(openThresholdPx, reduceMotion) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        val next = (upwardDrag - dragAmount).coerceAtLeast(0f)
                        if (next > 0f) {
                            change.consume()
                            upwardDrag = next
                        }
                    },
                    onDragEnd = {
                        if (upwardDrag > openThresholdPx) {
                            upwardDrag = 0f
                            controller.openPlayer()
                        } else {
                            scope.launch {
                                settleLift.snapTo(upwardDrag)
                                upwardDrag = 0f
                                if (reduceMotion) {
                                    settleLift.snapTo(0f)
                                } else {
                                    settleLift.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 520f))
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            settleLift.snapTo(upwardDrag)
                            upwardDrag = 0f
                            if (reduceMotion) {
                                settleLift.snapTo(0f)
                            } else {
                                settleLift.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 520f))
                            }
                        }
                    },
                )
            }
    val sharedSheetDragModifier =
        if (sheet != null) {
            Modifier
                .graphicsLayer {
                    val p = sheet.progress.coerceIn(0f, 1f)
                    alpha = (1f - p / 0.16f).coerceIn(0f, 1f)
                }.pointerInput(sheet, sheetTravelPx, reduceMotion) {
                    detectVerticalDragGestures(
                        onDragStart = { sheet.beginDrag() },
                        onVerticalDrag = { change, dragAmount ->
                            val travel = sheetTravelPx.coerceAtLeast(1f)
                            val next = (sheet.progress - dragAmount / travel).coerceIn(0f, 1f)
                            if (next > sheet.progress || sheet.progress > 0f) {
                                change.consume()
                                sheet.dragTo(next)
                            }
                        },
                        onDragEnd = {
                            if (sheet.progress >= 0.24f) {
                                controller.openPlayer()
                            } else {
                                sheet.settle(0f, reduceMotion)
                            }
                        },
                        onDragCancel = {
                            if (sheet.progress >= 0.24f) {
                                controller.openPlayer()
                            } else {
                                sheet.settle(0f, reduceMotion)
                            }
                        },
                    )
                }
        } else {
            wideDragUpModifier
        }
    val duration = state.progress.durationMs.takeIf { it > 0L } ?: track.durationMs
    val trackCoverShape = ExpressiveShapes.trackCover(track.key).toExpressiveShape()
    val barShape = ExpressiveShapes.playerBarShape
    val artist = track.artist.ifBlank { "未知歌手" }
    val showMiniLyrics = prefs.showMiniLyrics
    val lyricsLoad =
        rememberLoad("mini-player-lyrics", track.key, showMiniLyrics) {
            if (showMiniLyrics) controller.ports.lyrics.lyrics(track) else LyricsUi(track.key)
        }
    val lines = (lyricsLoad as? LoadState.Success)?.value?.lines.orEmpty()
    val lyricIndex = if (showMiniLyrics) LyricsIndex.currentLine(lines, state.progress.positionMs) else -1
    val currentLine = lines.getOrNull(lyricIndex)
    val fallbackLyric =
        when (lyricsLoad) {
            LoadState.Loading -> "歌词加载中…"
            is LoadState.Failure -> "暂无歌词"
            is LoadState.Success -> "暂无歌词"
        }
    // Shadowless dock in a deeper theme role instead of pure black: light themes use primary
    // (tone 40), dark themes use primaryContainer (tone 30), each paired with its on-* role.
    val darkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val barColor =
        if (darkTheme) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    val onBar =
        if (darkTheme) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary
    val playContainer =
        if (darkTheme) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary
    val playContent =
        if (darkTheme) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
    val playedColor = lerp(barColor, onBar, 0.28f)
    val boundsModifier =
        if (onBarBounds != null) {
            Modifier.onGloballyPositioned { onBarBounds(it.boundsInRoot()) }
        } else {
            Modifier
        }
    ShapedPanel(
        onClick = controller::openPlayer,
        modifier = modifier.then(boundsModifier).then(sharedSheetDragModifier).fillMaxWidth(),
        shape = barShape,
        color = barColor,
        contentColor = onBar,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wideBar = maxWidth >= 560.dp
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = if (wideBar) 8.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArt(
                        url = track.coverUrl,
                        contentDescription = null,
                        modifier = Modifier.size(if (wideBar) 46.dp else 44.dp),
                        shape = trackCoverShape,
                        edgeDp = 256,
                    )
                    Spacer(Modifier.width(if (wideBar) 10.dp else 8.dp))
                    if (wideBar) {
                        Column(Modifier.widthIn(max = 220.dp)) {
                            MiniTrackTitleRow(
                                title = track.title,
                                playing = state.player.isPlaying,
                                glyphColor = onBar,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.labelMedium,
                                color = onBar.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (showMiniLyrics) {
                            Spacer(Modifier.width(16.dp))
                            MiniLyricTicker(
                                line = currentLine,
                                fallback = fallbackLyric,
                                showTranslation = prefs.showTranslation,
                                alignEnd = true,
                                modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    } else {
                        // Compact dock: lyrics live in the open span between the title block and
                        // the control group, right-aligned against the controls rather than
                        // stacking under the title.
                        Column(Modifier.widthIn(max = 112.dp)) {
                            MiniTrackTitleRow(
                                title = track.title,
                                playing = state.player.isPlaying,
                                glyphColor = onBar,
                                showGlyph = false,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.labelMedium,
                                color = onBar.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (showMiniLyrics) {
                            Spacer(Modifier.width(8.dp))
                            MiniLyricTicker(
                                line = currentLine,
                                fallback = fallbackLyric,
                                showTranslation = prefs.showTranslation,
                                alignEnd = true,
                                modifier = Modifier.weight(1f).heightIn(min = 38.dp),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    // Controls group: previous / play-pause / next, always kept together.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val sideSize = if (wideBar) 44.dp else 40.dp
                        val sideIcon = if (wideBar) 24.dp else 22.dp
                        val gap = if (wideBar) 4.dp else 2.dp
                        ShapedIconButton(
                            icon = Icons.Rounded.SkipPrevious,
                            contentDescription = "上一首",
                            onClick = controller::previous,
                            modifier = Modifier.size(sideSize),
                            shape = MaterialShapes.Cookie6Sided.toShape(),
                            containerColor = onBar.copy(alpha = 0.14f),
                            contentColor = onBar,
                            iconSize = sideIcon,
                        )
                        Spacer(Modifier.width(gap))
                        ExpressivePlayButton(
                            isPlaying = state.player.isPlaying,
                            onClick = controller::togglePlay,
                            size = if (wideBar) 48.dp else 44.dp,
                            containerColor = playContainer,
                            contentColor = playContent,
                        )
                        Spacer(Modifier.width(gap))
                        ShapedIconButton(
                            icon = Icons.Rounded.SkipNext,
                            contentDescription = "下一首",
                            onClick = controller::next,
                            modifier = Modifier.size(sideSize),
                            shape = MaterialShapes.Cookie4Sided.toShape(),
                            containerColor = onBar.copy(alpha = 0.14f),
                            contentColor = onBar,
                            iconSize = sideIcon,
                        )
                    }
                }
                SeekCapsule(
                    isPlaying = state.player.isPlaying,
                    positionMs = state.progress.positionMs,
                    durationMs = duration,
                    onTogglePlay = controller::togglePlay,
                    onSeekFraction = controller::seekToFraction,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 2.dp, bottom = if (wideBar) 8.dp else 6.dp),
                    capsuleHeight = 24.dp,
                    shape = RoundedCornerShape(percent = 50),
                    baseColor = barColor,
                    playedColor = playedColor,
                    contentColor = onBar,
                    showIcon = false,
                    scrubScale = 1.08f,
                    handleHeightFraction = 0.58f,
                    bubbleWidth = 118.dp,
                    bubbleHeight = 30.dp,
                    bubbleGap = 6.dp,
                    reserveBubbleSpace = false,
                    semanticsDescription = "播放进度",
                )
            }
        }
    }
}

@Composable
private fun MiniTrackTitleRow(
    title: String,
    playing: Boolean,
    glyphColor: Color,
    showGlyph: Boolean = true,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showGlyph && playing) {
            PlaybackShapeGlyph(
                isPlaying = true,
                modifier = Modifier.size(14.dp),
                color = glyphColor,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
