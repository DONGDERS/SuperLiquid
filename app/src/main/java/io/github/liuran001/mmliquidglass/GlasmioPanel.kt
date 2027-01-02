package io.github.liuran001.mmliquidglass

import android.content.ComponentCallbacks
import android.content.Context
import android.content.ContextWrapper

import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.view.ViewTreeObserver
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.Alignment
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.icons.SfIcon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer

import android.widget.FrameLayout
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioNavigationBar
import io.github.liuran001.mmliquidglass.glasmionav.GlasmioTabItem
import io.github.liuran001.mmliquidglass.glasmionav.LocalNavigationViewContent
import io.github.liuran001.mmliquidglass.glasmionav.LocalNavigationTextOnly
import io.github.liuran001.mmliquidglass.glasmionav.LocalNativeNavigationSelection
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.core.glasmioColorScheme
import android.view.View
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.glass.rememberSettledBackdrop
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.sampleBackdropLuminance
import java.util.WeakHashMap

/** The complete Glasmio bottom navigation, including its own input handling. */
internal class GlasmioPanel(
    context: Context, private var page: ViewGroup, night: Boolean,
    private val onSelected: (View) -> Unit,
    private val failed: (Throwable) -> Unit,
    private val onAdd: Runnable? = null,
    private val actionIconColor: Int? = null,
    actionDrawOutsetPx: Int = 0,
    private val navigationTextOnly: Boolean = false,
    private val backgroundOnly: Boolean = false,
    private val navigationArt: ((View, Canvas, Float, Float) -> Unit)? = null,
    private val onProbedDark: ((Boolean) -> Unit)? = null,
    private val actionLabel: String = "发布",
    captureSource: BackdropCaptureSource = BackdropCaptureSource.UNSPECIFIED,
    private val collapsePage: ViewGroup? = null,
) : FrameLayout(context) {
    private companion object {
        val compactSize = 44.dp
        val dockProgress = WeakHashMap<ViewGroup, DockProgress>()

        fun collapseFor(page: ViewGroup): DockProgress? =
            if (ConfigDefaults.supportsScrollCollapse(GlassConfig.key())) {
                dockProgress.getOrPut(page) { DockProgress() }
            } else null
    }

    private class DockProgress {
        var animation by mutableStateOf<State<Float>?>(null)
        val fraction: Float get() = animation?.value?.coerceIn(0f, 1f) ?: 0f
    }

    var hasDrawnAction = false
        private set
    var hasDrawnNavigation = false
        private set
    var hasDrawnSurface = false
        private set
    private var dark by mutableStateOf(night)
    private var actionArtwork by mutableStateOf<Drawable?>(null)
    private var customIconColor by mutableStateOf(GlassConfig.selectedIconColor(0))
    private var actionLongClick by mutableStateOf<Runnable?>(null)
    private var actionOutsetPx by androidx.compose.runtime.mutableIntStateOf(actionDrawOutsetPx)
    private var compactRequested by mutableStateOf(false)
    private var expandedByTap by mutableStateOf(false)
    private var pairedCollapse by mutableStateOf(collapseFor(collapsePage ?: page))
    private val scrollCollapse = if (onAdd == null && !backgroundOnly && onProbedDark == null &&
        GlassConfig.usesGestureScrollCollapse()) PageScrollCollapse(this, ::setNativeCompact) else null

    fun setActionDrawable(drawable: Drawable?) { actionArtwork = drawable }
    fun updateActionLongClick(callback: Runnable?) { actionLongClick = callback }
    fun updateActionOutset(outset: Int) { actionOutsetPx = outset }
    fun setNativeCompact(compact: Boolean) {
        if (compactRequested == compact) return
        compactRequested = compact
        expandedByTap = false
    }
    private var adaptive by mutableStateOf(false)
    fun setAdaptiveAppearance(enabled: Boolean) { adaptive = enabled }
    private var blur by mutableStateOf(configuredBlur())
    private var clarity by mutableStateOf(GlassConfig.clarity)
    private var capsuleSizePercent by androidx.compose.runtime.mutableIntStateOf(GlassConfig.capsuleSizePercent)
    private var itemSizes by mutableStateOf(GlassConfig.tabItemSizes)
    private var surfaceHeightPx by androidx.compose.runtime.mutableIntStateOf(0)
    private var navigationOutsetPx by androidx.compose.runtime.mutableIntStateOf(0)
    fun updateSurfaceHeight(px: Int) { surfaceHeightPx = px }
    fun updateNavigationGeometry(height: Int, outset: Int) {
        updateSurfaceHeight(height)
        navigationOutsetPx = outset
    }
    fun layoutNavigationWidthPx(): Int = (width - 2 * navigationOutsetPx).coerceAtLeast(0)
    fun navigationTopInWindow(): Float? = if (hasDrawnNavigation && isShown && isLaidOut && alpha > 0f)
        BottomClearance.edge(this, navigationOutsetPx) else null
    private val nativeArtworkPositions = WeakHashMap<View, LayoutCoordinates>()
    private val recordNativeArtworkPosition: ((View, LayoutCoordinates) -> Unit)? =
        if (LiquidGlassModule.app() == HostApp.TAOBAO) ::recordArtworkPosition else null

    private fun recordArtworkPosition(tab: View, coordinates: LayoutCoordinates) {
        nativeArtworkPositions[tab] = coordinates
    }

    fun copyArtworkCenterInWindow(tab: View, out: FloatArray): Boolean {
        val coordinates = nativeArtworkPositions[tab]?.takeIf { it.isAttached } ?: return false
        val center = coordinates.localToWindow(Offset(coordinates.size.width / 2f, coordinates.size.height / 2f))
        if (!center.x.isFinite() || !center.y.isFinite()) return false
        out[0] = center.x
        out[1] = center.y
        return true
    }

    private fun configuredBlur() = (5f * GlassConfig.blurRadius.coerceIn(1, 8) / 3f).dp
    fun updateButton(night: Boolean) {
        blur = configuredBlur()
        clarity = GlassConfig.clarity
        customIconColor = GlassConfig.selectedIconColor(0)
        if (dark == night) return
        dark = night
        source.refresh()
    }
    private var items by mutableStateOf(emptyList<GlasmioTabItem<View>>())
    private var selected by mutableStateOf<View?>(null)
    private var accent by mutableStateOf<Int?>(null)
    private var contentColor by mutableStateOf<Int?>(null)
    private var biliIconRevision = -1
    private val contentRevision = androidx.compose.runtime.mutableIntStateOf(0)

    fun refreshTabContent() { contentRevision.intValue++ }
    private var owner: GlasmioOwner? = null
    private val source = GlasmioViewBackdrop(page, this, { dark }, failed, captureSource)
    private var requested = false
    private val position = IntArray(2)
    private var geometry = ""
    private val beforeDraw = ViewTreeObserver.OnPreDrawListener {
        val visible = isShown && alpha > 0f && page.isShown
        if (visible && hasWindowFocus() && hasDrawnNavigation && GlassConfig.collapseOnScroll) scrollCollapse?.bind(page)
        else scrollCollapse?.unbind()
        if (visible) {
            ViewGeom.unscaledScreenPos(this, position)
            val key = "${position[0]}:${position[1]}:$width:$height:${ViewGeom.cumulativeScale(this)}"
            val stale = page.isDirty || key != geometry || !requested
            geometry = key
            requested = stale
            if (stale) source.refresh()
        } else requested = false
        true
    }
    init {
        clipChildren = false
        clipToPadding = false
    }
    fun updatePage(page: ViewGroup) {
        if (this.page === page) return
        scrollCollapse?.unbind()
        this.page = page
        pairedCollapse = collapseFor(collapsePage ?: page)
        requested = false
        source.updatePage(page)
    }
    fun setSamplingEnabled(enabled: Boolean): Boolean = source.setSamplingEnabled(enabled)
    fun refreshBackdrop() { source.refreshPixelSource() }
    fun update(tabs: List<GlasmioTabItem<View>>, key: View?, night: Boolean, accent: Int?, content: Int?, tintOwner: View = this) {
        val iconRevision = if (LiquidGlassModule.app() == HostApp.BILIBILI) BiliHomeBar.iconRevision() else -1
        val tinted = !navigationTextOnly && TabIconTint.update(tintOwner, key)
        val selectedAccent = if (navigationTextOnly) GlassConfig.selectedIconColor(accent ?: 0).takeIf { it != 0 }
            else accent
        if (tinted || items != tabs || selected !== key || dark != night || this.accent != selectedAccent ||
            contentColor != content || biliIconRevision != iconRevision || tabs.any { it.key.isDirty }
        ) refreshTabContent()
        biliIconRevision = iconRevision
        blur = configuredBlur()
        items = tabs
        if (selected !== key) {
            scrollCollapse?.reset()
            expandedByTap = false
        }
        selected = key
        capsuleSizePercent = GlassConfig.capsuleSizePercent
        itemSizes = GlassConfig.tabItemSizes
        this.accent = selectedAccent
        contentColor = content
        updateButton(night)
    }
    private val moduleContext = try {
        GlasmioResourceContext(
            context,
            LiquidGlassModule.moduleResources(context),
            requireNotNull(context.applicationContext) { "Host application context unavailable" },
        )
    } catch (error: Exception) {
        throw IllegalStateException("Glasmio module resource context unavailable", error)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeAllViews()
        hasDrawnAction = false
        hasDrawnNavigation = false
        hasDrawnSurface = false
        val local = GlasmioOwner().also { owner = it }
        setViewTreeLifecycleOwner(local)
        setViewTreeSavedStateRegistryOwner(local)
        val compose = ComposeView(moduleContext)
        var firstDraw = true
        var lastDrawnCompact = false
        var lastDrawnProgress = 0f
        try {
            compose.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            compose.setContent {
                val tabs = items
                val appearance = remember(adaptive, clarity) {
                    GlassAppearance(adaptiveColorScheme = adaptive, glassDiffusion = 1f - clarity / 100f)
                }
                if (onProbedDark != null) {
                    GlasmioTheme(isDark = dark, colorScheme = glasmioColorScheme(dark), appearance = appearance) {
                        val material = rememberGlassMaterialContext(inheritLuminance = false)
                        val probe = material.luminanceState
                        if (probe != null) Box(Modifier.fillMaxSize().sampleBackdropLuminance(source, probe))
                        SideEffect { onProbedDark.invoke(material.isDark) }
                    }
                    return@setContent
                }
                if (backgroundOnly) {
                    GlasmioTheme(isDark = dark, colorScheme = glasmioColorScheme(dark), appearance = appearance) {
                        io.github.neoruaa.glasmio.glass.GlassSurface(
                            modifier = Modifier.fillMaxSize().drawWithContent {
                                drawContent()
                                if (firstDraw && size.width > 0f && size.height > 0f) {
                                    firstDraw = false
                                    hasDrawnSurface = true
                                    postInvalidateOnAnimation()
                                }
                            },
                            backdrop = source,
                            shape = com.kyant.shapes.Capsule(),
                            frostRadius = blur,
                        ) {}
                    }
                    return@setContent
                }
                if (onAdd != null) {
                    GlasmioTheme(isDark = dark, colorScheme = glasmioColorScheme(dark), appearance = appearance) {
                        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            val outset = with(LocalDensity.current) { actionOutsetPx.toDp() }
                            val fullSize = (minOf(maxWidth, maxHeight) - outset * 2f).coerceAtLeast(1.dp)
                            val buttonSize = androidx.compose.ui.unit.lerp(
                                fullSize, minOf(fullSize, compactSize), pairedCollapse?.fraction ?: 0f,
                            )
                            val glyphSize = minOf(36.dp, buttonSize * 0.69f)
                            GlasmioIconButton(onClick = { onAdd.run() }, backdrop = source,
                                onLongClick = actionLongClick?.let { callback -> { callback.run() } },
                                size = buttonSize, modifier = Modifier.drawWithContent {
                                    drawContent()
                                    if (firstDraw && size.width > 0f && size.height > 0f) {
                                        firstDraw = false
                                        hasDrawnAction = true
                                        postInvalidateOnAnimation()
                                        LiquidGlassModule.log(android.util.Log.INFO, "Glasmio publish first draw")
                                    }
                                }) {
                                val artwork = actionArtwork
                                if (artwork != null) {
                                    val artworkDark = if (adaptive) rememberGlassMaterialContext().isDark else dark
                                    val artworkColor = customIconColor.takeIf { it != 0 }
                                        ?: if (artworkDark) 0xffeff3f4.toInt() else 0xff0f1419.toInt()
                                    val artworkFilter = remember(artwork, artworkColor) {
                                        TabIconTint.artworkFilter(artwork, resources, artworkColor)
                                    }
                                    androidx.compose.foundation.Canvas(
                                        Modifier.size(24.dp).semantics { contentDescription = actionLabel }
                                    ) {
                                        artwork.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                                        artwork.colorFilter = artworkFilter
                                        artwork.draw(drawContext.canvas.nativeCanvas)
                                    }
                                } else if (customIconColor != 0 || actionIconColor != null) {
                                    SfIcon("plus", actionLabel, tint = Color(customIconColor.takeIf { it != 0 } ?: actionIconColor!!), size = glyphSize)
                                } else {
                                    SfIcon("plus", actionLabel, size = glyphSize)
                                }
                            }
                        }
                    }
                    return@setContent
                }
                if (tabs.isEmpty()) return@setContent
                val compact = compactRequested && !expandedByTap
                val compactProgress = animateFloatAsState(
                    targetValue = if (compact) 1f else 0f,
                    animationSpec = spring(
                        dampingRatio = if (LiquidGlassModule.app() == HostApp.YOUTUBE) 1f else .8f,
                        stiffness = 438.64908f,
                    ),
                    label = "Navigation compact progress",
                )
                val paired = pairedCollapse
                DisposableEffect(paired, compactProgress) {
                    paired?.animation = compactProgress
                    onDispose { if (paired != null && paired.animation === compactProgress) paired.animation = null }
                }
                val readOnly = Backdrop.hasReadOnlyPixelSource(page)
                @Suppress("RestrictedApi")
                val morphBackdrop = if (readOnly) {
                    rememberSettledBackdrop(source, page) { !compact && compactProgress.value != 0f }
                } else source
                val scheme = accent?.let { glasmioColorScheme(dark, Color(it)) } ?: glasmioColorScheme(dark)
                val defaults = defaultGlassColors(dark, scheme.primary)
                val colors = defaults.copy(
                    content = contentColor?.let { Color(it) } ?: defaults.content,
                    accent = if (navigationTextOnly) accent?.let { Color(it) } ?: defaults.accent else defaults.accent,
                )
                GlasmioTheme(isDark = dark, colorScheme = scheme, colors = colors, appearance = appearance) {
                    val drawCell: @androidx.compose.runtime.Composable (Any?) -> Unit = { key ->
                        val themedDark = if (key is YoutubeHomeBar.ThemedArtwork && adaptive)
                            rememberGlassMaterialContext().isDark else dark
                        if (key is View) ComposeCanvas(Modifier.fillMaxSize()) {
                            // Read in the draw phase to invalidate every recorded tab on selection changes.
                            contentRevision.intValue
                            val sizes = itemSizes
                            (key as? QqMusicTab)?.observeArtwork()
                            val width = key.width
                            val height = key.height
                            if (key.visibility == View.VISIBLE && width > 0 && height > 0) {
                                val app = LiquidGlassModule.app()
                                val canvas = drawContext.canvas.nativeCanvas
                                if (navigationArt != null) {
                                    navigationArt.invoke(key, canvas, size.width, size.height)
                                    return@ComposeCanvas
                                }
                                if (key is NeteaseHomeBar.NativeSizedTab) {
                                    key.drawArt(canvas, size.width, size.height)
                                    return@ComposeCanvas
                                }
                                val snapshot = (key as? ViewGroup)?.getChildAt(0)
                                if (app == HostApp.BILIBILI && key is ViewGroup &&
                                    drawBiliTab(canvas, key, size.width, size.height, sizes)) return@ComposeCanvas
                                val heybox = app == HostApp.HEYBOX && snapshot is android.widget.ImageView &&
                                    snapshot.width > 0 && snapshot.height > 0
                                val art = if (heybox) snapshot!! else key
                                val scale = minOf(if (heybox) 1.5f else 1f,
                                    size.width / art.width, size.height / art.height)
                                val save = canvas.save()
                                try {
                                    canvas.translate((size.width - scale * art.width) / 2,
                                        (size.height - scale * art.height) / 2)
                                    canvas.scale(scale, scale)
                                    when {
                                        art is YoutubeHomeBar.ThemedArtwork -> art.drawThemed(canvas, themedDark)
                                        // The snapshot already contains both adjusted parts.
                                        heybox -> TabItemDisplay.drawUnbound(canvas, art)
                                        else -> TabItemDisplay.drawSource(canvas, art, sizes)
                                    }
                                } finally { canvas.restoreToCount(save) }
                            }
                        }
                    }
                    CompositionLocalProvider(
                        LocalNavigationViewContent provides if (navigationTextOnly) null else drawCell,
                        LocalNavigationTextOnly provides navigationTextOnly,
                        LocalNativeNavigationSelection provides (LiquidGlassModule.app() == HostApp.QQMUSIC ||
                            LiquidGlassModule.app() == HostApp.NETEASE || LiquidGlassModule.app() == HostApp.IDLEFISH ||
                            customIconColor != 0),
                    ) {
                        val outset = with(LocalDensity.current) { navigationOutsetPx.toDp() }
                        Box(Modifier.fillMaxSize().padding(outset), contentAlignment = Alignment.TopCenter) {
                            GlasmioNavigationBar(
                                items = tabs,
                                selectedKey = selected,
                                onSelected = onSelected,
                                onExpand = { if (compactRequested) expandedByTap = true },
                                compactProgress = compactProgress,
                                compactSize = compactSize,
                                modifier = Modifier.fillMaxWidth().drawWithContent {
                                    drawContent()
                                    if (readOnly) {
                                        val progress = compactProgress.value
                                        if (!compact && (lastDrawnCompact || progress != lastDrawnProgress)) {
                                            Backdrop.requestReadOnlyPixelFrame(page)
                                        }
                                        lastDrawnCompact = compact
                                        lastDrawnProgress = progress
                                    }
                                    if (firstDraw && size.width > 0f && size.height > 0f) {
                                        firstDraw = false
                                        hasDrawnNavigation = true
                                        postInvalidateOnAnimation()
                                        LiquidGlassModule.log(android.util.Log.INFO, "Glasmio navigation first draw")
                                    }
                                },
                                backdrop = source,
                                morphBackdrop = morphBackdrop,
                                blurRadius = blur,
                                fitCapsuleToSurface = LiquidGlassModule.app() == HostApp.QQ,
                                capsuleSizePercent = capsuleSizePercent,
                                itemSizes = itemSizes,
                                onItemArtworkPositioned = recordNativeArtworkPosition,
                                surfaceHeight = with(androidx.compose.ui.platform.LocalDensity.current) {
                                    surfaceHeightPx.takeIf { it > 0 }?.toDp()
                                        ?: io.github.liuran001.mmliquidglass.glasmionav.NavigationBarSurfaceHeight
                                },
                            )
                        }
                    }
                }
            }
            // The native content root has no Compose lifecycle. Keep the recomposer local.
            compose.createComposition(ComposeViewContext(
                view = this,
                compositionContext = createLifecycleAwareWindowRecomposer(lifecycle = local.lifecycle),
                lifecycleOwner = local,
                savedStateRegistryOwner = local,
            ))
            addView(compose, LayoutParams(-1, -1))
            local.start()
        } catch (error: Throwable) {
            compose.disposeComposition()
            removeView(compose)
            local.stop()
            owner = null
            failed(error)
            return
        }
        viewTreeObserver.addOnPreDrawListener(beforeDraw)
    }
    override fun onDetachedFromWindow() {
        scrollCollapse?.unbind()
        TabIconTint.clear(this)
        nativeArtworkPositions.clear()
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(beforeDraw)
        super.onDetachedFromWindow()
        owner?.stop()
        owner = null
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY ||
            MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) setMeasuredDimension(0, 0)
        else super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (onProbedDark != null) return false
        val down = event.actionMasked == android.view.MotionEvent.ACTION_DOWN
        val progress = if (onAdd != null && down) pairedCollapse?.fraction ?: 0f else 0f
        if (down && onAdd != null && (actionOutsetPx > 0 || progress > 0f)) {
            val fullSize = minOf(width, height) - 2 * actionOutsetPx
            val compactPx = compactSize.value * resources.displayMetrics.density
            val radius = (fullSize + (minOf(fullSize.toFloat(), compactPx) - fullSize) * progress) / 2f
            if (radius <= 0f || kotlin.math.abs(event.x - width / 2f) >= radius ||
                kotlin.math.abs(event.y - height / 2f) >= radius) return false
        }
        val outset = navigationOutsetPx
        if (outset > 0 && down &&
            (event.x < outset || event.x >= width - outset ||
                event.y < outset || event.y >= height - outset)) return false
        return super.dispatchTouchEvent(event)
    }
    override fun dispatchDraw(canvas: Canvas) {
        val save = canvas.save()
        try { super.dispatchDraw(canvas) }
        catch (error: Throwable) { failed(error) }
        finally { canvas.restoreToCount(save) }
    }
}

// The module is not an Application in the host process. Keep module resources,
// but use the running Application for process-wide services and callbacks.
private class GlasmioResourceContext(
    host: Context,
    private val moduleResources: android.content.res.Resources,
    private val hostApplication: Context,
) : ContextWrapper(host) {
    override fun getResources(): android.content.res.Resources = moduleResources
    override fun getAssets(): android.content.res.AssetManager = moduleResources.assets
    override fun getApplicationContext(): Context = hostApplication

    override fun registerComponentCallbacks(callback: ComponentCallbacks) {
        hostApplication.registerComponentCallbacks(callback)
    }

    override fun unregisterComponentCallbacks(callback: ComponentCallbacks) {
        hostApplication.unregisterComponentCallbacks(callback)
    }
}

/** Fit the glyph and label as one visual unit, excluding the source cell padding. */
private fun drawBiliTab(canvas: Canvas, cell: ViewGroup, width: Float, height: Float, sizes: TabItemSizes): Boolean {
    val icon = cell.getChildAt(0) as? ImageView ?: return false
    val label = cell.getChildAt(1) as? TextView ?: return false
    if (icon.visibility != View.VISIBLE || icon.width <= 0 || icon.height <= 0) return false
    val hasLabel = label.visibility == View.VISIBLE && label.width > 0 && label.height > 0
    val labelTop = if (hasLabel) maxOf(icon.height, label.top - icon.top) else icon.height
    val artHeight = labelTop + if (hasLabel) label.height else 0
    val artWidth = if (hasLabel) maxOf(icon.width, label.width) else icon.width
    val scale = minOf(1.5f, width / artWidth, height / artHeight)
    if (scale <= 0f) return false
    val save = canvas.save()
    try {
        canvas.translate((width - artWidth * scale) / 2f, (height - artHeight * scale) / 2f)
        canvas.scale(scale, scale)
        val iconSave = canvas.save()
        try {
            canvas.translate((artWidth - icon.width) / 2f, 0f)
            TabItemDisplay.drawPart(canvas, icon, sizes.iconScale())
        } finally { canvas.restoreToCount(iconSave) }
        if (hasLabel) {
            canvas.translate((artWidth - label.width) / 2f, labelTop.toFloat())
            TabItemDisplay.drawPart(canvas, label, sizes.textScale())
        }
    } finally { canvas.restoreToCount(save) }
    return true
}
