package io.github.liuran001.mmliquidglass.ui

import androidx.compose.runtime.collectAsState
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import io.github.liuran001.mmliquidglass.ConfigDefaults
import io.github.liuran001.mmliquidglass.TabItemSizes
import io.github.liuran001.mmliquidglass.R
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.liuran001.mmliquidglass.ui.component.LiquidPreference
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import androidx.compose.ui.graphics.Color
import io.github.liuran001.mmliquidglass.ui.component.ManagerPinnedListPage
import io.github.liuran001.mmliquidglass.ui.component.material.embeddedSegmentedColors
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.Search
import io.github.liuran001.mmliquidglass.ui.component.ManagerArrow
import kotlin.math.roundToInt

private data class Target(val key: String, val label: String, val pkg: String)

private enum class GlobalGlassSection(val title: Int) {
    Appearance(R.string.apps_glass_params),
    Color(R.string.apps_bar_color),
    Geometry(R.string.apps_bar_geometry),
    ItemDisplay(R.string.apps_item_display),
    Collapse(R.string.apps_bar_collapse),
}

private val TARGETS = listOf(
    Target("mm", "微信", "com.tencent.mm"),
    Target("qq", "QQ", "com.tencent.mobileqq"),
    Target("bili", "哔哩哔哩", "tv.danmaku.bili"),
    Target("xhs", "小红书", "com.xingin.xhs"),
    Target("idlefish", "闲鱼", "com.taobao.idlefish"),
    Target("heybox", "小黑盒", "com.max.xiaoheihe"),
    Target("kugou", "酷狗音乐", "com.kugou.android"),
    Target("qqmusic", "QQ 音乐", "com.tencent.qqmusic"),
    Target("netease", "网易云音乐", "com.netease.cloudmusic"),
    Target("pinduoduo", "拼多多", "com.xunmeng.pinduoduo"),
    Target("taobao", "淘宝", "com.taobao.taobao"),
    Target("alipay", "支付宝", "com.eg.android.AlipayGphone"),
    Target("railway", "铁路 12306", "com.MobileTicket"),
    Target("steam", "Steam", "com.valvesoftware.android.steam.community"),
    Target("twitter", "X", "com.twitter.android"),
    Target("youtube", "YouTube", "com.google.android.youtube"),
    Target("spotify", "Spotify", "com.spotify.music"),
    Target("douyin", "抖音", "com.ss.android.ugc.aweme"),
)

private data class AppIdentity(val installed: Boolean, val label: String?, val icon: ImageBitmap?)

private val itemSizesSaver = listSaver<TabItemSizes, Int>(
    save = { listOf(it.item(), it.icon(), it.text()) },
    restore = { TabItemSizes.of(it[0], it[1], it[2]) },
)

private val opticsSaver = listSaver<Config.GlassOptics, Float>(
    save = { listOf(it.blur.toFloat(), it.tint, it.saturation, it.gloss, it.border, it.clarity) },
    restore = {
        Config.GlassOptics(
            it[0].toInt(), it[1], it[2], it[3], it[4],
            it.getOrElse(5) { ConfigDefaults.GLASS_CLARITY },
        )
    },
)

@Composable
private fun rememberAppIdentities(): Map<String, AppIdentity> {
    val pm = LocalContext.current.packageManager
    val iconPx = with(LocalDensity.current) { 38.dp.roundToPx() }.coerceAtLeast(1)
    return remember(pm, iconPx) {
        TARGETS.associate { target ->
            val info = try {
                pm.getApplicationInfo(target.pkg, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
            val label = info?.loadLabel(pm)?.toString()
            val icon = info?.let {
                runCatching {
                    val drawable = it.loadIcon(pm)
                    val bitmap = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
                    drawable.setBounds(0, 0, iconPx, iconPx)
                    drawable.draw(Canvas(bitmap))
                    bitmap.asImageBitmap()
                }.getOrNull()
            }
            target.key to AppIdentity(info != null, label, icon)
        }
    }
}

@Composable
fun AppsScreen(
    bottomOverlay: Dp,
    liquidSearchQuery: String? = null,
) {
    var tabDialogKey by remember { mutableStateOf<String?>(null) }
    var tabDialogVisible by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var globalExpanded by rememberSaveable { mutableStateOf(false) }
    val globalMode = Config.performanceMode
    var globalApplySection by rememberSaveable(globalMode) { mutableStateOf<GlobalGlassSection?>(null) }
    val lastApplied = Config.globalOptics
    val lastAppliedColor = Config.globalSelectedIconColor
    var globalDraft by rememberSaveable(globalMode, lastApplied, stateSaver = opticsSaver) { mutableStateOf(lastApplied) }
    var globalColorDraft by rememberSaveable(globalMode, lastAppliedColor) { mutableStateOf(lastAppliedColor) }
    val lastCapsuleSize = Config.globalCapsuleSize
    val lastItemSizes = Config.globalItemSizes
    var capsuleDraft by rememberSaveable(globalMode, lastCapsuleSize) { mutableStateOf(lastCapsuleSize) }
    var itemSizeDraft by rememberSaveable(globalMode, lastItemSizes, stateSaver = itemSizesSaver) {
        mutableStateOf(lastItemSizes)
    }
    val lastAppliedCollapse = Config.globalCollapseOnScroll
    var globalCollapseDraft by rememberSaveable(globalMode, lastAppliedCollapse) { mutableStateOf(lastAppliedCollapse) }
    val liquid = LocalUiMode.current == UiMode.LiquidGlass
    val identities = rememberAppIdentities()
    AppConfigConfirmationDialog(
        visible = globalApplySection != null,
        title = stringResourceCompat(R.string.apps_global_apply_confirm_title),
        message = stringResourceCompat(if (globalApplySection == GlobalGlassSection.Collapse)
            R.string.apps_global_collapse_confirm_message else R.string.apps_global_apply_confirm_message),
        confirm = stringResourceCompat(R.string.apps_global_apply_confirm),
        onDismiss = { globalApplySection = null },
        onConfirm = {
            when (globalApplySection) {
                GlobalGlassSection.Appearance -> Config.applyGlobalOptics(globalDraft)
                GlobalGlassSection.Color -> Config.applyGlobalColor(globalColorDraft)
                GlobalGlassSection.Geometry -> Config.applyGlobalCapsuleSize(capsuleDraft)
                GlobalGlassSection.ItemDisplay -> Config.applyGlobalItemSizes(itemSizeDraft)
                GlobalGlassSection.Collapse -> Config.applyGlobalScrollCollapse(globalCollapseDraft)
                null -> Unit
            }
            globalApplySection = null
        },
    )
    val cardState = rememberSaveableStateHolder()
    val uiSettings by io.github.liuran001.mmliquidglass.ui.screen.settings.SettingsState.flow.collectAsState()
    // Expanded cards in open order (oldest first); the limit collapses the oldest.
    var expandedKeys by rememberSaveable { mutableStateOf(listOf<String>()) }
    val expandLimit = if (uiSettings.enableAppExpandLimit) uiSettings.appExpandLimit.coerceAtLeast(1) else Int.MAX_VALUE
    LaunchedEffect(expandLimit) { if (expandedKeys.size > expandLimit) expandedKeys = expandedKeys.takeLast(expandLimit) }
    fun toggleCard(k: String) {
        expandedKeys = if (k in expandedKeys) expandedKeys - k else (expandedKeys + k).takeLast(expandLimit)
    }
    val term = (if (liquid) liquidSearchQuery.orEmpty() else query).trim()
    val targets = TARGETS.filter { t ->
        t.label.contains(term, ignoreCase = true) || t.pkg.contains(term, ignoreCase = true) ||
            identities.getValue(t.key).label?.contains(term, ignoreCase = true) == true ||
            (t.key == "bili" && "Bilibili".contains(term, ignoreCase = true)) ||
            (t.key == "mm" && "WeChat".contains(term, ignoreCase = true)) ||
            (t.key == "heybox" && "Heybox".contains(term, ignoreCase = true))
    }
    tabDialogKey?.let { appKey ->
        key(appKey) {
            TabLayoutDialog(
                appKey = appKey,
                show = tabDialogVisible,
                onApply = { cfg -> Config.setTabLayout(appKey, cfg) },
                onDismiss = { tabDialogVisible = false },
                onDismissFinished = { if (!tabDialogVisible) tabDialogKey = null },
            )
        }
    }
    val app: @Composable (Target) -> Unit = { t ->
        cardState.SaveableStateProvider(t.key) {
            AppCard(t, identities.getValue(t.key), t.key in expandedKeys, { toggleCard(t.key) }) {
            val cfg = Config.appConfig(t.key)
            AppGlassControls(
                checked = cfg.enabled,
                onCheckedChange = { enabled ->
                    Config.setAppEnabled(t.key, enabled)
                },
            )
            val tabs = RuntimeTabs.snapshot(t.key)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                LText(tabs.status, subtitle = true)
                if (tabs.current) LText(
                    tabs.items.joinToString(" · ") { item ->
                        Config.tabLayout(t.key).takeIf { it.catalogToken == tabs.token }
                            ?.labels?.get(item.key) ?: item.label
                    }, subtitle = true,
                )
            }
            key(Config.effectiveMode(t.key)) {
                AppParams(
                    appKey = t.key,
                    cfg = cfg,
                    set = { Config.setApp(t.key, it) },
                    // The Heybox pill overruns its frame at a width of 1.0.
                    widthRange = if (t.key == "heybox") 0.2f..0.9f else 0.5f..1.2f,
                    offsetLabel = if (t.key == "netease") R.string.apps_netease_bar_lift else R.string.apps_bar_offset,
                    onEditTabs = {
                        tabDialogKey = t.key
                        tabDialogVisible = true
                    },
                )
            }
        }
        }
    }
    val globalCard: @Composable () -> Unit = {
        key(globalMode) {
            GlobalGlassParams(
                optics = globalDraft,
                selectedIconColor = globalColorDraft,
                capsuleSize = capsuleDraft,
                itemSizes = itemSizeDraft,
                collapseOnScroll = globalCollapseDraft,
                expanded = globalExpanded,
                onToggle = { globalExpanded = !globalExpanded },
                onChange = { globalDraft = it },
                onColorChange = { globalColorDraft = it },
                onCapsuleSizeChange = { capsuleDraft = it },
                onItemSizesChange = { itemSizeDraft = it },
                onCollapseChange = { globalCollapseDraft = it },
                onApply = { globalApplySection = it },
            )
        }
    }
    val emptyResults: @Composable () -> Unit = {
        if (targets.isEmpty()) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                LText(stringResourceCompat(R.string.apps_search_empty), subtitle = true)
            }
        }
    }
    if (liquid) {
        val effects = io.github.liuran001.mmliquidglass.ui.theme.LocalGlobalShaderBg.current ||
            io.github.liuran001.mmliquidglass.ui.theme.LocalCustomBackground.current != null
        val list = rememberLazyListState()
        val searching = liquidSearchQuery != null
        LaunchedEffect(searching) {
            if (searching) list.scrollToItem(0)
        }
        ManagerPinnedListPage(
            title = stringResourceCompat(R.string.apps_title),
            bottomPadding = bottomOverlay,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            backgroundColor = if (effects) Color.Transparent else null,
            list = list,
        ) {
            item(key = "global_optics") { globalCard() }
            if (targets.isEmpty()) item(key = "empty_results") { emptyResults() }
            items(targets, key = { it.key }) { app(it) }
        }
    } else {
        LScreen(
            title = stringResourceCompat(R.string.apps_title),
            bottomOverlay = bottomOverlay,
            actions = {
                AppSearchButton(searchOpen) {
                    searchOpen = !searchOpen
                    if (!searchOpen) query = ""
                }
            },
            belowTopBar = { if (searchOpen) AppSearchField(query) { query = it } },
        ) {
            globalCard()
            if (LocalUiMode.current != UiMode.Material) Spacer(Modifier.height(12.dp))
            emptyResults()
            targets.forEach { target ->
                key(target.key) {
                    app(target)
                    if (LocalUiMode.current != UiMode.Material) Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun AppSearchButton(open: Boolean, onClick: () -> Unit) {
    val description = stringResourceCompat(if (open) R.string.apps_search_close else R.string.apps_search)
    when (LocalUiMode.current) {
        UiMode.Material -> IconButton(onClick = onClick) {
            Icon(if (open) Icons.Filled.Close else Icons.Filled.Search, description)
        }
        UiMode.LiquidGlass -> Unit
        UiMode.Miuix -> MiuixIconButton(onClick = onClick, minWidth = 48.dp, minHeight = 48.dp) {
            MiuixIcon(if (open) MiuixIcons.Close else MiuixIcons.Search, description, Modifier.size(24.dp))
        }
    }
}

@Composable
private fun AppSearchField(query: String, onQueryChange: (String) -> Unit) {
    val focusRequester = remember { FocusRequester() }
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        .focusRequester(focusRequester)
    val hint = stringResourceCompat(R.string.apps_search_hint)
    val clearDescription = stringResourceCompat(R.string.apps_search_clear)
    when (LocalUiMode.current) {
        UiMode.Material -> OutlinedTextField(
            value = query, onValueChange = onQueryChange, modifier = modifier,
            placeholder = { LText(hint, subtitle = true) }, singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, clearDescription)
                    }
                }
            },
        )
        UiMode.LiquidGlass -> Unit
        UiMode.Miuix -> MiuixTextField(
            value = query, onValueChange = onQueryChange, modifier = modifier,
            label = hint, useLabelAsPlaceholder = true, singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    MiuixIconButton(onClick = { onQueryChange("") }, minWidth = 48.dp, minHeight = 48.dp) {
                        MiuixIcon(MiuixIcons.Close, clearDescription, Modifier.size(24.dp))
                    }
                }
            },
        )
    }
    LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
}

@Composable
private fun AppCard(
    t: Target,
    identity: AppIdentity,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val title = t.label + (if (identity.installed) "" else " · " + stringResourceCompat(R.string.apps_not_installed))
    ExpandableConfigCard(title, t.pkg, expanded, onToggle, { AppIcon(identity.icon) }, content)
}

@Composable
private fun ExpandableConfigCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    icon: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    when (LocalUiMode.current) {
        UiMode.LiquidGlass -> Column {
            GlasmioGroupedList {
                LiquidPreference(
                    title, summary = summary, startAction = icon,
                    onClick = onToggle, showDisclosure = false, showTopSeparator = false,
                    trailing = { Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null) },
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content,
                )
            }
        }
        UiMode.Miuix -> io.github.liuran001.mmliquidglass.ui.component.miuix.ShaderCard(modifier = Modifier.fillMaxWidth()) {
            ManagerArrow(
                title = title,
                summary = summary,
                startAction = icon,
                onClick = onToggle,
            )
            AnimatedVisibility(visible = expanded) {
                Column(content = content)
            }
        }

        UiMode.Material -> Card(Modifier.fillMaxWidth().padding(vertical = 6.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor =
                io.github.liuran001.mmliquidglass.ui.theme.interfaceSurface(MaterialTheme.colorScheme.surfaceContainerHighest))) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle)
                    .heightIn(min = 70.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                icon()
                Column(Modifier.weight(1f)) {
                    LText(title)
                    LText(summary, subtitle = true)
                }
                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), content = content)
            }
        }
    }
}

@Composable
private fun GlobalGlassParams(
    optics: Config.GlassOptics,
    selectedIconColor: Int,
    capsuleSize: Int,
    itemSizes: TabItemSizes,
    collapseOnScroll: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onChange: (Config.GlassOptics) -> Unit,
    onColorChange: (Int) -> Unit,
    onCapsuleSizeChange: (Int) -> Unit,
    onItemSizesChange: (TabItemSizes) -> Unit,
    onCollapseChange: (Boolean) -> Unit,
    onApply: (GlobalGlassSection) -> Unit,
) {
    val title = stringResourceCompat(R.string.apps_global_params)
    val summary = stringResourceCompat(R.string.apps_global_params_summary)
    ExpandableConfigCard(title, summary, expanded, onToggle, { AppIcon(null) }) {
        CollapsibleGlassParams(GlobalGlassSection.Geometry.title) { grouped ->
            SizePercentSlider("global", R.string.apps_capsule_size, capsuleSize, grouped, onCapsuleSizeChange)
            GlobalGlassApplyButton(GlobalGlassSection.Geometry, onApply)
        }
        CollapsibleGlassParams(GlobalGlassSection.ItemDisplay.title) { grouped ->
            ItemDisplaySliders("global", itemSizes, grouped, set = onItemSizesChange)
            GlobalGlassApplyButton(GlobalGlassSection.ItemDisplay, onApply)
        }
        CollapsibleGlassParams(GlobalGlassSection.Appearance.title) { grouped ->
            GlassOpticsSliders("global", optics, grouped, set = onChange)
            GlobalGlassApplyButton(GlobalGlassSection.Appearance, onApply)
        }
        CollapsibleGlassParams(GlobalGlassSection.Color.title) {
            TabIconColorPreference(null, selectedIconColor, onColorChange)
            GlobalGlassApplyButton(GlobalGlassSection.Color, onApply)
        }
        if (Config.performanceMode == ModeProfiles.EXTREME) CollapsibleGlassParams(GlobalGlassSection.Collapse.title) {
            ScrollCollapsePreference(collapseOnScroll, onCollapseChange)
            GlobalGlassApplyButton(GlobalGlassSection.Collapse, onApply)
        }
    }
}

@Composable
private fun GlobalGlassApplyButton(section: GlobalGlassSection, onApply: (GlobalGlassSection) -> Unit) {
    val title = stringResource(R.string.apps_apply_global_params, stringResourceCompat(section.title))
    val apply = { onApply(section) }
    when (LocalUiMode.current) {
        UiMode.LiquidGlass -> LiquidPreference(title, onClick = apply)
        UiMode.Miuix -> ManagerArrow(title = title, onClick = apply)
        UiMode.Material -> Button(onClick = apply, modifier = Modifier.fillMaxWidth()) { Text(title) }
    }
}

@Composable
private fun ScrollCollapsePreference(enabled: Boolean, set: (Boolean) -> Unit) {
    GlassConfigDropdown(
        title = stringResourceCompat(R.string.apps_scroll_collapse),
        summary = stringResourceCompat(R.string.apps_scroll_collapse_summary),
        items = listOf(stringResourceCompat(R.string.apps_scroll_collapse_off),
            stringResourceCompat(R.string.apps_scroll_collapse_on)),
        index = if (enabled) 1 else 0,
        select = { set(it == 1) },
    )
}

@Composable
private fun GlassConfigDropdown(title: String, summary: String, items: List<String>, index: Int, select: (Int) -> Unit) {
    if (LocalUiMode.current == UiMode.Material) {
        io.github.liuran001.mmliquidglass.ui.component.material.SegmentedDropdownItem(
            title = title, summary = summary, items = items, selectedIndex = index, onItemSelected = select,
            colors = embeddedSegmentedColors(),
        )
    } else {
        io.github.liuran001.mmliquidglass.ui.component.ManagerDropdown(
            title = title, summary = summary, items = items, selectedIndex = index, onSelectedIndexChange = select,
        )
    }
}

@Composable
private fun AppIcon(bitmap: ImageBitmap?) {
    val modifier = Modifier.size(38.dp)
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = modifier)
    } else when (LocalUiMode.current) {
        UiMode.Material -> Icon(Icons.Filled.Apps, null, modifier, MaterialTheme.colorScheme.onSurfaceVariant)
        UiMode.Miuix, UiMode.LiquidGlass -> MiuixIcon(MiuixIcons.GridView, null, modifier)
    }
}

@Composable
private fun AppParams(
    appKey: String,
    cfg: Config.AppCfg,
    set: (Config.AppCfg) -> Unit,
    widthRange: ClosedFloatingPointRange<Float>,
    onEditTabs: (() -> Unit)? = null,
    offsetLabel: Int = R.string.apps_bar_offset,
) {
    val mode = LocalUiMode.current
    val modes = listOf("follow", "standard", "extreme")
    val items = listOf(stringResourceCompat(R.string.performance_follow),
        stringResourceCompat(R.string.performance_standard), stringResourceCompat(R.string.performance_extreme))
    val title = stringResourceCompat(R.string.performance_title)
    val effectiveMode = Config.effectiveMode(appKey)
    val activeLabel = items[if (effectiveMode == ModeProfiles.EXTREME) 2 else 1]
    val summary = stringResource(R.string.apps_active_glass_profile, activeLabel)
    val index = modes.indexOf(cfg.performance).coerceAtLeast(0)
    val select: (Int) -> Unit = { Config.setAppPerformance(appKey, modes[it]) }
    val editTitle = stringResourceCompat(R.string.apps_tab_layout)
    val editSummary = stringResourceCompat(R.string.apps_tab_layout_summary)
    val iconColor: @Composable () -> Unit = {
        TabIconColorPreference(appKey, cfg.selectedIconColor) { set(cfg.copy(selectedIconColor = it)) }
    }
    val performance: @Composable () -> Unit = {
        GlassConfigDropdown(title, summary, items, index, select)
        AnimatedVisibility(visible = ConfigDefaults.supportsScrollCollapse(appKey) && effectiveMode == "extreme") {
            ScrollCollapsePreference(cfg.collapseOnScroll) { set(cfg.copy(collapseOnScroll = it)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (mode == UiMode.LiquidGlass) 12.dp else 0.dp)) {
        if (mode == UiMode.LiquidGlass) {
            GlasmioGroupedList {
                if (onEditTabs != null) LiquidPreference(editTitle, editSummary,
                    showTopSeparator = false, onClick = onEditTabs)
                performance()
                iconColor()
            }
        } else {
            if (onEditTabs != null) LActionRow(editTitle, editSummary, onClick = onEditTabs)
            performance()
            iconColor()
        }
        CollapsibleGlassParams(R.string.apps_bar_geometry) { grouped ->
            LSliderRow(appKey, R.string.apps_width_scale, cfg.widthScale, widthRange, grouped = grouped) {
                set(cfg.copy(widthScale = (it * 100).roundToInt() / 100f))
            }
            LSliderRow(appKey, R.string.apps_pill_scale, cfg.pillScale, 0.1f..3f, grouped = grouped) {
                set(cfg.copy(pillScale = (it * 100).roundToInt() / 100f))
            }
            SizePercentSlider(appKey, R.string.apps_capsule_size, cfg.capsuleSizePercent, grouped) {
                set(cfg.copy(capsuleSizePercent = it))
            }
            LSliderRow(appKey, offsetLabel, cfg.offsetDp.toFloat(), 0f..24f, steps = 23, grouped = grouped) {
                set(cfg.copy(offsetDp = it.toInt()))
            }
            LSliderRow(appKey, R.string.apps_bar_offset_x, cfg.offsetXdp.toFloat(), -120f..120f,
                grouped = grouped, wholeNumber = true) {
                set(cfg.copy(offsetXdp = it.toInt()))
            }
        }
        CollapsibleGlassParams(R.string.apps_item_display) { grouped ->
            ItemDisplaySliders(
                appKey, cfg.itemSizes, grouped,
                showIcon = !ConfigDefaults.hasTextOnlyTabs(appKey),
                showText = !ConfigDefaults.hasIconOnlyTabs(appKey),
            ) {
                set(cfg.copy(itemSizes = it))
            }
        }
        CollapsibleGlassParams(R.string.apps_glass_params) { grouped ->
            GlassOpticsSliders(appKey, cfg.optics, grouped) { set(it.applyTo(cfg)) }
        }
        AppLiftSection(appKey)
        when (appKey) {
            "bili" -> PlusParams(appKey, Config.bili.plus, Config::setBiliPlus)
            "xhs" -> PlusParams(appKey, Config.xhsPlus, Config::setXhsPlus)
            "heybox" -> PlusParams(appKey, Config.heyboxPlus, Config::setHeyboxPlus)
            "idlefish" -> PlusParams(appKey, Config.idlefishPlus, Config::setIdlefishPlus)
            "youtube" -> PlusParams(appKey, Config.youtubePlus, Config::setYoutubePlus)
            "twitter" -> PlusParams(appKey, Config.twitterPlus, Config::setTwitterPlus)
            "spotify" -> PlusParams(appKey, Config.spotifyPlus, Config::setSpotifyPlus)
            "douyin" -> PlusParams(appKey, Config.douyinPlus, Config::setDouyinPlus)
            else -> Unit
        }
    }
}

@Composable
private fun ItemDisplaySliders(
    scope: String,
    sizes: TabItemSizes,
    grouped: Boolean,
    showIcon: Boolean = true,
    showText: Boolean = true,
    set: (TabItemSizes) -> Unit,
) {
    SizePercentSlider(scope, R.string.apps_item_size, sizes.item(), grouped) {
        set(TabItemSizes.of(it, sizes.icon(), sizes.text()))
    }
    if (showIcon) SizePercentSlider(scope, R.string.apps_item_icon_size, sizes.icon(), grouped) {
        set(TabItemSizes.of(sizes.item(), it, sizes.text()))
    }
    if (showText) SizePercentSlider(scope, R.string.apps_item_text_size, sizes.text(), grouped) {
        set(TabItemSizes.of(sizes.item(), sizes.icon(), it))
    }
}

@Composable
private fun SizePercentSlider(scope: String, title: Int, value: Int, grouped: Boolean, set: (Int) -> Unit) {
    val range = ConfigDefaults.MIN_CAPSULE_SIZE_PERCENT.toFloat()..ConfigDefaults.MAX_CAPSULE_SIZE_PERCENT.toFloat()
    LSliderRow(scope, title, value.toFloat(), range, grouped = grouped, wholeNumber = true, format = {
        val percent = it.roundToInt()
        if (percent == 0) "0" else "$percent%"
    }) { set(ConfigDefaults.normalizeSizePercent(it.roundToInt())) }
}

@Composable
private fun CollapsibleGlassParams(titleId: Int, content: @Composable (Boolean) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val mode = LocalUiMode.current
    val title = stringResourceCompat(titleId)
    val arrow = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore
    if (mode == UiMode.LiquidGlass) {
        GlasmioGroupedList {
            LiquidPreference(
                title, onClick = { expanded = !expanded }, showTopSeparator = false,
                trailing = { Icon(arrow, null) },
            )
            AnimatedVisibility(visible = expanded) {
                Column { content(true) }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
                .heightIn(min = 48.dp).padding(horizontal = if (mode == UiMode.Miuix) 12.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) { LText(title) }
            if (mode == UiMode.Miuix) MiuixIcon(arrow, null) else Icon(arrow, null)
        }
        AnimatedVisibility(visible = expanded) {
            Column { content(false) }
        }
    }
}

@Composable
private fun GlassOpticsSliders(scope: String, optics: Config.GlassOptics, grouped: Boolean, set: (Config.GlassOptics) -> Unit) {
    LSliderRow(scope, R.string.apps_blur, optics.blur.toFloat(), 1f..8f, steps = 6, grouped = grouped) {
        set(optics.copy(blur = it.toInt()))
    }
    LSliderRow(scope, R.string.apps_glass_clarity, optics.clarity, 0f..100f,
        format = { "${it.roundToInt()}%" }, grouped = grouped, wholeNumber = true, nonNegative = true) {
        set(optics.copy(clarity = ConfigDefaults.normalizeClarity(it).roundToInt().toFloat()))
    }
    LSliderRow(scope, R.string.apps_tint, optics.tint, 0.2f..2f, grouped = grouped) {
        set(optics.copy(tint = (it * 100).roundToInt() / 100f))
    }
    LSliderRow(scope, R.string.apps_saturation, optics.saturation, 1.0f..1.3f, grouped = grouped) {
        set(optics.copy(saturation = (it * 100).roundToInt() / 100f))
    }
    LSliderRow(scope, R.string.apps_gloss, optics.gloss, 0f..2f, grouped = grouped) {
        set(optics.copy(gloss = (it * 100).roundToInt() / 100f))
    }
    LSliderRow(scope, R.string.apps_border, optics.border, 0.5f..2f, grouped = grouped) {
        set(optics.copy(border = (it * 100).roundToInt() / 100f))
    }
}

@Composable
private fun AppLiftSection(appKey: String) {
    val sliders: @Composable (Boolean) -> Unit = when (appKey) {
        "taobao" -> { grouped ->
            LiftSlider(appKey, R.string.apps_taobao_banner_lift,
                Config.taobaoBannerLiftDp, grouped, max = ConfigDefaults.MAX_TAOBAO_BANNER_LIFT_DP.toFloat(),
                set = Config::setTaobaoBannerLiftDp)
        }
        "railway" -> { grouped ->
            LiftSlider(appKey, R.string.apps_railway_notice_lift,
                Config.railwayNoticeLiftDp, grouped, set = Config::setRailwayNoticeLiftDp)
        }
        "kugou" -> { grouped ->
            LiftSlider(appKey, R.string.apps_kugou_player_lift,
                Config.kugouPlayerLiftDp, grouped, set = Config::setKugouPlayerLiftDp)
        }
        "netease" -> { grouped ->
            LiftSlider(appKey, R.string.apps_kugou_player_lift,
                Config.neteasePlayerLiftDp, grouped, set = Config::setNeteasePlayerLiftDp)
        }
        "qqmusic" -> { grouped ->
            LiftSlider(appKey, R.string.apps_kugou_player_lift,
                Config.qqMusicPlayerLiftDp, grouped, set = Config::setQqMusicPlayerLiftDp)
            LiftSlider(appKey, R.string.apps_qqmusic_video_lift,
                Config.qqMusicVideoLiftDp, grouped, max = 96f, set = Config::setQqMusicVideoLiftDp)
        }
        "twitter" -> { grouped ->
            LiftSlider(appKey, R.string.apps_twitter_grok_lift,
                Config.twitterGrokLiftDp, grouped, set = Config::setTwitterGrokLiftDp)
        }
        "spotify" -> { grouped ->
            LiftSlider(appKey, R.string.apps_kugou_player_lift,
                Config.spotifyPlayerLiftDp, grouped, set = Config::setSpotifyPlayerLiftDp)
        }
        "douyin" -> { grouped ->
            LiftSlider(appKey, R.string.apps_qqmusic_video_lift,
                Config.douyinVideoLiftDp, grouped, max = 96f, set = Config::setDouyinVideoLiftDp)
        }
        else -> return
    }
    CollapsibleGlassParams(R.string.apps_content_lift, content = sliders)
}

@Composable
private fun LiftSlider(appKey: String, title: Int, value: Int, grouped: Boolean, max: Float = 48f, set: (Int) -> Unit) {
    LSliderRow(appKey, title, value.toFloat(), 0f..max, wholeNumber = true, nonNegative = true, grouped = grouped) {
        set(it.toInt())
    }
}

@Composable
private fun PlusParams(
    appKey: String,
    cfg: Config.PlusCfg,
    set: (Config.PlusCfg) -> Unit,
) {
    CollapsibleGlassParams(R.string.apps_plus_section) { grouped ->
        LSliderRow(appKey, R.string.apps_plus_scale, cfg.scale, 0.5f..2f, grouped = grouped) {
            set(cfg.copy(scale = (it * 100).roundToInt() / 100f))
        }
        LSliderRow(appKey, R.string.apps_plus_bottom, cfg.bottomDp.toFloat(), 0f..48f, steps = 47, grouped = grouped) {
            set(cfg.copy(bottomDp = it.toInt()))
        }
        LSliderRow(appKey, R.string.apps_plus_side, cfg.sideDp.toFloat(), 0f..64f, steps = 63, grouped = grouped) {
            set(cfg.copy(sideDp = it.toInt()))
        }
    }
}
