package io.github.liuran001.mmliquidglass.ui

import android.os.Bundle
import android.view.Window
import android.view.WindowManager
import androidx.lifecycle.ViewModelProvider
import io.github.liuran001.mmliquidglass.ui.update.LocalUpdateChecker
import io.github.liuran001.mmliquidglass.ui.update.UpdateDialogs
import io.github.liuran001.mmliquidglass.ui.update.UpdateViewModel
import androidx.compose.foundation.background
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop as recordGlassLayer
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.rememberCrossWindowBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop

import io.github.liuran001.mmliquidglass.ui.component.LiquidBottomBar
import io.github.liuran001.mmliquidglass.ui.component.StartupTransition
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import android.util.Log
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Settings
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.liuran001.mmliquidglass.ui.component.FloatingBottomBar
import io.github.liuran001.mmliquidglass.ui.component.FloatingBottomBarItem
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.liuran001.mmliquidglass.R
import io.github.liuran001.mmliquidglass.ui.screen.settings.SettingsState
import io.github.liuran001.mmliquidglass.ui.theme.LocalColorMode
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.CustomBackgroundImage
import io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground
import io.github.liuran001.mmliquidglass.ui.theme.LocalGlobalShaderBg
import io.github.liuran001.mmliquidglass.ui.theme.LocalInterfaceOpacity
import io.github.liuran001.mmliquidglass.ui.theme.interfaceSurface
import io.github.liuran001.mmliquidglass.ui.theme.LocalWallpaperBackdrop
import io.github.liuran001.mmliquidglass.ui.screen.colorpalette.BackgroundCropScreen
import io.github.liuran001.mmliquidglass.ui.screen.colorpalette.LocalOpenBackgroundCrop
import io.github.liuran001.mmliquidglass.ui.util.WallpaperNavTransition
import io.github.liuran001.mmliquidglass.ui.util.BlurredBar
import io.github.liuran001.mmliquidglass.ui.util.barBackdrop
import io.github.liuran001.mmliquidglass.ui.util.miuixBarSurface
import io.github.liuran001.mmliquidglass.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import io.github.neoruaa.glasmio.core.LocalGroupedListBackgroundAlpha
import io.github.liuran001.mmliquidglass.ui.theme.LocalEnableBlur
import io.github.liuran001.mmliquidglass.ui.theme.LocalEnableFloatingBottomBar
import io.github.liuran001.mmliquidglass.ui.theme.LocalEnableFloatingBottomBarBlur
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import io.github.liuran001.mmliquidglass.ui.component.LiquidSearchToolbar
import io.github.liuran001.mmliquidglass.ui.component.liquidSearchBottomInset
import io.github.liuran001.mmliquidglass.ui.component.liquidSearchImeVisible
import io.github.neoruaa.glasmio.scaffold.rememberGlasmioSearchTransition
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.NavigationBar as MiuixNavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem as MiuixNavigationBarItem
import top.yukonga.miuix.kmp.basic.Scaffold as MiuixScaffold

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        Config.requestPublish()
        io.github.liuran001.mmliquidglass.TabCatalogProvider.grantHostVisibility(applicationContext)
        RuntimeTabs.refresh()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        io.github.liuran001.mmliquidglass.GlassPreviewConfig.releaseLegacyDirectory(applicationContext)
        Config.init(applicationContext)
        CustomBackground.readSettings()
        SettingsState.refresh()
        val updateChecker = ViewModelProvider(this)[UpdateViewModel::class.java]
        setContent {
            val appSettings = AppSettingsStore.state
            val settings by SettingsState.flow.collectAsStateWithLifecycle()
            val uiMode = Config.uiModeEnum
            var startupReady by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                coroutineScope {
                    launch { CustomBackground.restore(applicationContext) }
                    withTimeoutOrNull(3_000L) {
                        snapshotFlow { Config.serviceConnected }.first { it }
                    }
                }
                startupReady = true
                updateChecker.checkAutomatically()
            }
            val background = CustomBackground.image.takeIf { CustomBackground.enabled }
            val lightEffects = background == null && uiMode.supportsLightEffects && settings.enableGlobalShaderBg &&
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                top.yukonga.miuix.kmp.shader.isRuntimeShaderSupported()
            val opacity = if (background != null || lightEffects) 1f - CustomBackground.transparency / 100f else 1f
            // Pager state lives OUTSIDE the theme-switched subtree: the Mat/
            // Miuix swap re-parents everything below KernelSUTheme, and a
            // pager remembered inside it would reset to page 0 on each flip.
            val pagerState = rememberPagerState(initialPage = 0) { NAV.size }
            CompositionLocalProvider(
                LocalUpdateChecker provides updateChecker,
                LocalUiMode provides uiMode,
                LocalColorMode provides appSettings.colorMode.value,
                LocalEnableBlur provides (uiMode == UiMode.Miuix && settings.enableBlur),
                LocalCustomBackground provides background,
                LocalInterfaceOpacity provides opacity,
                LocalGroupedListBackgroundAlpha provides opacity,
                LocalGlobalShaderBg provides lightEffects,
                LocalEnableFloatingBottomBar provides settings.enableFloatingBottomBar,
                LocalEnableFloatingBottomBarBlur provides settings.enableFloatingBottomBarBlur,
            ) {
                io.github.liuran001.mmliquidglass.ui.theme.KernelSUTheme(appSettings = appSettings) {
                    StartupTransition(startupReady) {
                        UpdateDialogs(updateChecker)
                        if (uiMode == UiMode.LiquidGlass) MainRoot(pagerState, window)
                        else {
                            val base = if (uiMode == UiMode.Miuix) top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surface
                                else androidx.compose.material3.MaterialTheme.colorScheme.background
                            val wallpaperBackdrop = if (uiMode == UiMode.Miuix && background != null &&
                                (settings.enableBlur || settings.enableFloatingBottomBar && settings.enableFloatingBottomBarBlur))
                                rememberLayerBackdrop() else null
                            Box(Modifier.fillMaxSize().background(base)) {
                                if (background != null) {
                                    val record = if (wallpaperBackdrop == null) Modifier else Modifier.layerBackdrop(wallpaperBackdrop)
                                    Box(Modifier.matchParentSize().then(record).background(base)) {
                                        CustomBackgroundImage(Modifier.matchParentSize())
                                    }
                                }
                                CompositionLocalProvider(LocalWallpaperBackdrop provides wallpaperBackdrop) {
                                    MainRoot(pagerState, window)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class NavEntry(
    val labelRes: Int,
    val filled: ImageVector,
    val outlined: ImageVector,
    val miuix: ImageVector,
)

private val NAV = listOf(
    NavEntry(R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home, MiuixIcons.Home),
    NavEntry(R.string.nav_apps, Icons.Filled.Apps, Icons.Outlined.Apps, MiuixIcons.GridView),
    NavEntry(R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings, MiuixIcons.Settings),
)

// Sub-page routes. KSU renders its sub-screens with miuix-nav NavDisplay:
// the slide transition + finger-following predictive back come from the
// library. The old boolean toggle hard-swapped screens (no animation) and
// its plain BackHandler swallowed the system back gesture entirely.
@Serializable
private sealed interface ManagerRoute : NavKey
@Serializable
private data object RouteMain : ManagerRoute
@Serializable
private data object RouteAbout : ManagerRoute
@Serializable
private data object RouteColorPalette : ManagerRoute
@Serializable
private data class RouteBackgroundCrop(val uri: String) : ManagerRoute

@Composable
private fun MainRoot(pager: PagerState, window: Window) {
    val scope = rememberCoroutineScope()
    val backStack = rememberNavBackStack<ManagerRoute>(RouteMain)
    var cropBack by remember { mutableStateOf<(() -> Unit)?>(null) }
    val navigateBack: () -> Unit = {
        if (backStack.lastOrNull() is RouteBackgroundCrop) cropBack?.invoke()
        else backStack.removeLastOrNull()
    }

    val wallpaperBackdrop = LocalWallpaperBackdrop.current
    val hasWallpaper = LocalCustomBackground.current != null

    NavDisplay(
        backStack = backStack,
        onBack = navigateBack,
        transition = if (hasWallpaper) WallpaperNavTransition else NavTransitions.MiuixDefault,
        effects = NavDisplayEffects(dimAmount = if (hasWallpaper) 0f else 0.5f),
    ) {
        entry<RouteMain> {
            val settings = SettingsState.flow.collectAsStateWithLifecycle().value
            val liquid = LocalUiMode.current == UiMode.LiquidGlass
            val enableFloating = LocalUiMode.current == UiMode.Miuix && settings.enableFloatingBottomBar
            val globalShader = LocalGlobalShaderBg.current
            val wallpaper = LocalCustomBackground.current != null
            val backdropSurface = when (LocalUiMode.current) {
                UiMode.Miuix -> top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surface
                UiMode.Material, UiMode.LiquidGlass -> androidx.compose.material3.MaterialTheme.colorScheme.surface
            }
            val liquidContent = io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop()
            val captureSurface by rememberUpdatedState(if (wallpaper) null else backdropSurface)
            val pageBackdrop = rememberLayerBackdrop {
                captureSurface?.let { drawRect(it) }
                drawContent()
            }
            val floatingBackdrop = if (wallpaperBackdrop != null)
                io.github.liuran001.mmliquidglass.ui.component.liquid.rememberCombinedBackdrop(wallpaperBackdrop, pageBackdrop)
            else pageBackdrop
            // KSU: capture only when the floating glass bar actually blurs.
            val captureGlass = enableFloating && settings.enableFloatingBottomBarBlur
            val blurBackdrop = rememberBlurBackdrop(
                enableBlur = LocalUiMode.current == UiMode.Miuix && !enableFloating && settings.enableBlur,
                surface = if (wallpaper) androidx.compose.ui.graphics.Color.Transparent else backdropSurface,
            )
            val bottomBarBackdrop = barBackdrop(blurBackdrop)
            android.util.Log.println(android.util.Log.INFO, "SuperLiquid",
                "dongder.super.liquid glass wiring: uiMode=" + LocalUiMode.current
                        + " floating=" + enableFloating
                        + " glassToggle=" + settings.enableFloatingBottomBarBlur
                        + " capture=" + captureGlass
                        + " shaderSupported=" + top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported())

            // Overlay bars need a full-height backdrop. Reserve their height at
            // the end of the scroll content instead of shrinking the viewport.
            var sliderTouches by remember { mutableIntStateOf(0) }
            var liquidSearchOpen by remember { mutableStateOf(false) }
            var liquidSearchQuery by remember { mutableStateOf(TextFieldValue()) }
            var searchButtonBounds by remember { mutableStateOf<Rect?>(null) }
            var searchOrigin by remember { mutableStateOf<Rect?>(null) }
            val focusManager = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            val closeSearch = {
                focusManager.clearFocus()
                keyboard?.hide()
                liquidSearchOpen = false
                liquidSearchQuery = TextFieldValue()
            }
            val onSliderTouch: (Boolean) -> Unit = remember {
                { pressed -> sliderTouches = (sliderTouches + if (pressed) 1 else -1).coerceAtLeast(0) }
            }
            val pagerContent: @Composable (PaddingValues) -> Unit = { pad ->
                val layoutDirection = LocalLayoutDirection.current
                val drawsBehindBar = liquid || enableFloating || blurBackdrop != null
                val bottomOverlay = if (drawsBehindBar) pad.calculateBottomPadding() else 0.dp
                val viewportPadding = PaddingValues(
                    start = pad.calculateStartPadding(layoutDirection),
                    end = pad.calculateEndPadding(layoutDirection),
                    bottom = if (drawsBehindBar) 0.dp else pad.calculateBottomPadding(),
                )
                // KSU-exact capture structure: the backdrop modifier lives on
                // a wrapping Box, NOT on the pager itself — a scroll container
                // as the record node captures empty layers on some pipelines.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(viewportPadding)
                        .consumeWindowInsets(viewportPadding)
                        .then(
                            if (liquid) Modifier.recordGlassLayer(liquidContent).trackBackdropPosition(liquidContent) else
                            if (captureGlass) Modifier.layerBackdrop(pageBackdrop)
                            else Modifier
                        )
                        .then(
                            if (blurBackdrop != null) Modifier.layerBackdrop(blurBackdrop)
                            else Modifier
                        )
                ) {
                    io.github.liuran001.mmliquidglass.ui.component.miuix.PageShaderBackground(enabled = globalShader && !liquid) {
                        HorizontalPager(
                            pager,
                            beyondViewportPageCount = 2,
                            userScrollEnabled = sliderTouches == 0 && !liquidSearchOpen,
                            modifier = Modifier.fillMaxSize()
                        ) { page ->
                            when (page) {
                                0 -> HomeScreen(
                                    bottomOverlay = bottomOverlay,
                                    onOpenAbout = {
                                        // Rapid double-tap guard: pushing the same NavKey twice
                                        // crashes NavDisplay at reconcile (duplicate route key).
                                        if (backStack.lastOrNull() !is RouteAbout) backStack.add(RouteAbout)
                                    },
                                )
                                1 -> CompositionLocalProvider(LocalSliderTouch provides onSliderTouch) {
                                    AppsScreen(
                                        bottomOverlay = if (liquid && liquidSearchOpen) {
                                            maxOf(bottomOverlay, liquidSearchBottomInset() + 48.dp)
                                        } else bottomOverlay,
                                        liquidSearchQuery = liquidSearchQuery.text.takeIf { liquid && liquidSearchOpen },
                                    )
                                }
                                else -> io.github.liuran001.mmliquidglass.ui.screen.settings.SettingsPage(
                                    bottomOverlay = bottomOverlay,
                                    onOpenTheme = {
                                        if (backStack.lastOrNull() !is RouteColorPalette) backStack.add(RouteColorPalette)
                                    },
                                    onResetDefaults = { Config.resetDefaults() },
                                )
                            }
                        }
                    }
                }
            }

            // KSU MainPagerState pattern: the pill position is set IMMEDIATELY
            // on tap and re-synced from the pager only when it settles.
            // Binding to pager.currentPage double-drove the pill (its own
            // animation + the pager's halfway snap) — the "bounce" at the end
            // of every move.
            var selectedPage by rememberSaveable {
                mutableIntStateOf(0)
            }
            androidx.compose.runtime.LaunchedEffect(pager) {
                androidx.compose.runtime.snapshotFlow { pager.settledPage }
                    .collect {
                        selectedPage = it
                    }
            }

            fun goto(i: Int) {
                if (i != 1 && liquidSearchOpen) closeSearch()
                selectedPage = i
                scope.launch { pager.animateScrollToPage(i) }
            }

            val floatingBar: @Composable () -> Unit = {
                // Centre the hugging pill on screen; FloatingBottomBar hugs
                // its tabs (IntrinsicSize.Min) and would otherwise sit at
                // the container's start edge.
                // Bottom spacing = navigation-bar inset (KSU BottomBarMiuix
                // floating branch: bottom = navigationBars padding).
                val density = LocalDensity.current
                val navInset = with(density) {
                    WindowInsets.navigationBars
                        .getBottom(this).toDp()
                }
                // Some devices (hidden gesture pill) report a zero nav-bar
                // inset — always add a fixed floating margin on top.
                val bottomPad = navInset + 12.dp
                io.github.liuran001.mmliquidglass.ui.util.Diag.log(
                    "floating bar bottomPad=$bottomPad (navInset=$navInset)"
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = bottomPad),
                    contentAlignment = Alignment.Center
                ) {
                    FloatingBottomBar(
                        selectedIndex = selectedPage,
                        onSelected = { goto(it) },
                        backdrop = floatingBackdrop,
                        tabsCount = NAV.size,
                        isBlurEnabled = settings.enableFloatingBottomBarBlur,
                    ) { activateTab ->
                        NAV.forEachIndexed { i, e ->
                            FloatingBottomBarItem(
                                selected = selectedPage == i,
                                onClick = { activateTab(i) },
                                modifier = Modifier.defaultMinSize(minWidth = 76.dp),
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(e.miuix, contentDescription = null, modifier = Modifier.size(22.dp))
                                    Text(stringResource(e.labelRes), fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }

            when (LocalUiMode.current) {
                // The floating glass bar is a Miuix-skin feature (KSU parity):
                // it reads MiuixTheme, which the Mat branch does not provide.
                UiMode.LiquidGlass -> {
                    val searchTransition = rememberGlasmioSearchTransition(liquidSearchOpen)
                    BackHandler(enabled = liquidSearchOpen && !liquidSearchImeVisible(), onBack = closeSearch)
                    val searchActive = liquidSearchOpen
                    DisposableEffect(searchActive, window) {
                        val previousMode = window.attributes.softInputMode
                        if (searchActive) window.setSoftInputMode(
                            (previousMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
                                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
                        )
                        onDispose {
                            if (searchActive) window.setSoftInputMode(previousMode)
                        }
                    }
                    // Only LiquidGlass is hosted by LiquidScene and can read this local.
                    val glassBackground = LocalGlassBackdrop.current
                    val backdrop = rememberCombinedBackdrop(glassBackground, liquidContent)
                    val menuBackdrop = rememberCombinedBackdrop(
                        rememberCrossWindowBackdrop(glassBackground),
                        rememberCrossWindowBackdrop(liquidContent),
                    )
                    Box(Modifier.fillMaxSize()) {
                        Scaffold(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                            bottomBar = {
                                LiquidBottomBar(
                                    selectedPage, ::goto, backdrop,
                                    searchProgress = searchTransition.progressState,
                                    searchActive = liquidSearchOpen,
                                    openSearch = {
                                        searchOrigin = searchButtonBounds
                                        goto(1)
                                        liquidSearchOpen = true
                                    },
                                    onSearchBounds = { searchButtonBounds = it },
                                )
                            },
                        ) { pad ->
                            CompositionLocalProvider(LocalBlurBackdrop provides menuBackdrop) {
                                pagerContent(pad)
                            }
                        }
                        LiquidSearchToolbar(
                            active = liquidSearchOpen, progress = searchTransition.progressState,
                            sourceBounds = searchOrigin, backdrop = backdrop, query = liquidSearchQuery,
                            onQueryChange = { liquidSearchQuery = it },
                            onSubmit = { focusManager.clearFocus(); keyboard?.hide() },
                            onDismiss = closeSearch,
                        )
                    }
                }
                UiMode.Material -> Scaffold(
                    containerColor = if (globalShader || wallpaper) androidx.compose.ui.graphics.Color.Transparent else androidx.compose.material3.MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                    bottomBar = {
                        NavigationBar(containerColor = interfaceSurface(androidx.compose.material3.NavigationBarDefaults.containerColor)) {
                            NAV.forEachIndexed { i, e ->
                                NavigationBarItem(
                                    selected = pager.currentPage == i,
                                    onClick = { goto(i) },
                                    icon = {
                                        Icon(
                                            if (pager.currentPage == i) e.filled else e.outlined,
                                            contentDescription = null
                                        )
                                    },
                                    label = { Text(stringResource(e.labelRes)) },
                                )
                            }
                        }
                    }
                ) { pad -> pagerContent(pad) }

                UiMode.Miuix -> MiuixScaffold(
                    containerColor = if (globalShader || wallpaper) androidx.compose.ui.graphics.Color.Transparent else top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surface,
                    contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
                    bottomBar = {
                        if (enableFloating) floatingBar() else {
                            // KSU BottomBarMiuix non-floating branch: the bar
                            // blurs the content behind it via BlurredBar.
                            val tint = miuixBarSurface(backdropSurface)
                            BlurredBar(
                                backdrop = bottomBarBackdrop,
                                surface = tint,
                            ) {
                                MiuixNavigationBar(
                                    color = when {
                                        blurBackdrop != null -> androidx.compose.ui.graphics.Color.Transparent
                                        globalShader && !wallpaper -> androidx.compose.ui.graphics.Color.Transparent
                                        else -> tint
                                    },
                                ) {
                                    NAV.forEachIndexed { i, e ->
                                        MiuixNavigationBarItem(
                                            modifier = Modifier.weight(1f),
                                            selected = pager.currentPage == i,
                                            onClick = { goto(i) },
                                            icon = e.miuix,
                                            label = stringResource(e.labelRes),
                                        )
                                    }
                                }
                            }
                        }
                    }
                ) { pad -> pagerContent(pad) }
            }
        }

        entry<RouteAbout>(swipeDismiss = NavSwipeDirection.LeftToRight) {
            io.github.liuran001.mmliquidglass.ui.component.ManagerDetailPage {
                io.github.liuran001.mmliquidglass.ui.screen.about.AboutScreen(
                    onBack = { backStack.removeLastOrNull() }
                )
            }
        }

        entry<RouteColorPalette>(swipeDismiss = NavSwipeDirection.LeftToRight) {
            io.github.liuran001.mmliquidglass.ui.component.ManagerDetailPage {
                CompositionLocalProvider(LocalOpenBackgroundCrop provides { uri ->
                    if (backStack.lastOrNull() == RouteColorPalette) backStack.add(RouteBackgroundCrop(uri.toString()))
                }) {
                    io.github.liuran001.mmliquidglass.ui.screen.colorpalette.ColorPaletteScreen(
                        onBack = { backStack.removeLastOrNull() }
                    )
                }
            }
        }

        entry<RouteBackgroundCrop>(swipeDismiss = NavSwipeDirection.None) { route ->
            BackgroundCropScreen(android.net.Uri.parse(route.uri), registerBack = { cropBack = it }) {
                if (backStack.lastOrNull() == route) backStack.removeLastOrNull()
            }
        }
    }

    val gateState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = gateState,
        isBackEnabled = backStack.size > 1,
        onBackCompleted = {
            Log.i("SLBack", "gate: instant pop, stack=${backStack.size}")
            navigateBack()
        },
    )

    // SLBack probe: dispatcher-LEVEL gesture state (input layer — fires whether
    // or not any handler consumes, so it can neither eat the gesture nor be
    // shadowed by one). Answers the predictive-back dead point:
    // - "state=InProgress" lines while edge-swiping -> ROM DOES dispatch
    //   progressive OnBackInvoked events; failure then lives in handler/render
    // - total silence while swiping -> ROM sends nothing; finger-following
    //   must come from navSwipeDismiss (touch-driven, always on)
    val probeDispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    LaunchedEffect(probeDispatcher) {
        Log.i("SLBack", "probe attached dispatcher=${probeDispatcher?.hashCode()}")
        if (probeDispatcher == null) return@LaunchedEffect
        probeDispatcher.transitionState.collect { state ->
            Log.i("SLBack", "gesture state=$state stack=${backStack.size}")
        }
    }
}
