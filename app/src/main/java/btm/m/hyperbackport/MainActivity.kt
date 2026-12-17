// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Build
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.*
import btm.m.hyperbackport.SeamlessCard as Card
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.*
import java.time.Year

import btm.m.liquidglass.momentumBackTransform
import btm.m.liquidglass.rememberMomentumPredictiveBack
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        (application as HookApplication).checkTargets()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val language = resources.configuration.locales[0].language
        activeLanguageStrings = if (language == "zh") emptyMap() else {
            val filename = if (language == "ja") "ja" else "en"
            val json = assets.open("languages/$filename.json").bufferedReader().use { JSONObject(it.readText()) }
            val strings = json.getJSONObject("strings")
            strings.keys().asSequence().associateWith { strings.getString(it) }
        }
        val prefs = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var mode by remember { mutableStateOf(prefs.getString("theme", "system") ?: "system") }
            val controller = remember(mode) {
                ThemeController(colorSchemeMode = when (mode) {
                    "light" -> ColorSchemeMode.Light
                    "dark" -> ColorSchemeMode.Dark
                    else -> ColorSchemeMode.System
                })
            }
            MiuixTheme(controller = controller) {
                ApplySystemBarAppearance()
                BackportPages(application as HookApplication, mode) {
                    mode = it
                    prefs.edit().putString("theme", it).apply()
                }
            }
        }
    }
}

private enum class PageId {
    HOME, SETTINGS, ABOUT, GLASS_PRESETS
}

@Composable
private fun BackportPages(app: HookApplication, mode: String, setMode: (String) -> Unit) {
    var pages by rememberSaveable { mutableStateOf(listOf(PageId.HOME)) }
    var closing by remember { mutableStateOf(false) }
    val open: (PageId) -> Unit = { if (!closing && it !in pages) pages = pages + it }
    val back: () -> Unit = { if (pages.size > 1) closing = true }
    // Finish the outgoing page with its gesture, then discard all transform state on pop.
    val gesture = key(pages.last()) {
        rememberMomentumPredictiveBack(enabled = pages.size > 1 && !closing, onBack = back)
    }
    BackHandler(enabled = closing) { /* Consume repeated backs during the exit animation. */ }
    LaunchedEffect(closing) {
        if (closing) {
            delay(207)
            pages = pages.dropLast(1)
            closing = false
        }
    }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        pages.forEachIndexed { index, page ->
            key(page) {
                val top = index == pages.lastIndex
                val revealed = top || (closing && index == pages.lastIndex - 1)
                val blur by animateFloatAsState(if (revealed) 0f else 18f,
                    tween(252, easing = FastOutSlowInEasing), label = "coveredPageBlur")
                val state = remember { MutableTransitionState(index == 0).apply { targetState = true } }
                if (closing && top) state.targetState = false
                val direction = remember(closing) { gesture.exitDirection }
                AnimatedVisibility(
                    visibleState = state,
                    modifier = Modifier.fillMaxSize(),
                    enter = slideInHorizontally(tween(252, easing = FastOutSlowInEasing)) { it / 7 } +
                        fadeIn(tween(189)) + scaleIn(tween(252, easing = FastOutSlowInEasing), initialScale = .985f),
                    exit = slideOutHorizontally(tween(207, easing = FastOutSlowInEasing)) { direction * it / 3 } +
                        fadeOut(tween(162)) + scaleOut(tween(207), targetScale = .975f),
                ) {
                    val transitionBlur by transition.animateFloat(
                        transitionSpec = { tween(207, easing = FastOutSlowInEasing) }, label = "detailBlur",
                    ) { if (it == EnterExitState.Visible) 0f else 12f }
                    val layer = if (top && index > 0) Modifier.momentumBackTransform(gesture) else Modifier
                    val amount = if (top) transitionBlur else if (index == pages.lastIndex - 1) blur * (1f - gesture.progress) else blur
                    Box(layer.fillMaxSize().then(if (amount > .05f) Modifier.blur(amount.dp) else Modifier)) {
                        when (page) {
                            PageId.HOME -> Home(app, { open(PageId.SETTINGS) }, { open(PageId.GLASS_PRESETS) })
                            PageId.GLASS_PRESETS -> SoftGlassPresetsPage(app, back)
                            PageId.SETTINGS -> Settings(mode, setMode, back) { open(PageId.ABOUT) }
                            PageId.ABOUT -> About(back)
                        }
                    }
                }
            }
        }
        RestartFailureDialog()
    }
}

@Composable
private fun Home(app: HookApplication, openSettings: () -> Unit, openPresets: () -> Unit) {
    val settings = app.settings
    AppPage(
        title = tr("app_name", "HyperBackport"),
        restartScopes = ScopeApplication.entries.toSet(),
        restartScrollableList = true,
        actions = {
            GlassToolbarIconButton(
                icon = MiuixIcons.Symbol.Settings,
                description = tr("设置", "设置"),
                containerPadding = PaddingValues(end = 8.dp),
                onClick = openSettings,
            )
        },
    ) { padding, scroll ->
        VersionNoticeDialog(app)
        AppList(padding, scroll) {
            if (!app.connected) item {
                Text(tr("offline", "尚未连接框架，设置将保存在本机，连接后自动同步。"),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 12.dp))
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = tr("多应用音量调整优化", "多应用音量调整优化"),
                        summary = tr("多个应用同时播放时，展开音量条可单独调节各应用音量", "多个应用同时播放时，展开音量条可单独调节各应用音量"),
                        checked = settings.volume,
                        onCheckedChange = { app.update(app.settings.copy(volume = it)) },
                    )
                    HomeGlassVisibility(settings.volume) {
                        SwitchPreference(
                            title = tr("隐藏原版多应用音量入口", "隐藏原版多应用音量入口"),
                            summary = tr("需在模块作用域中勾选「音质音效」", "需在模块作用域中勾选「音质音效」"),
                            checked = settings.hideEntry,
                            onCheckedChange = { app.update(app.settings.copy(hideEntry = it)) },
                        )
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = tr("stacked", "堆叠信号"),
                        summary = tr("stacked_summary", "使用系统样式，可在设置的「图标显示自定义」中切换双卡信号的排列方式。"),
                        checked = settings.stacked,
                        onCheckedChange = { app.update(app.settings.copy(stacked = it)) },
                    )
                    SwitchPreference(
                        title = tr("hide_mobile_activity", "隐藏移动网络信号提示箭头"),
                        checked = settings.hideMobileActivity,
                        onCheckedChange = { app.update(app.settings.copy(hideMobileActivity = it)) },
                    )
                    SwitchPreference(
                        title = tr("屏幕录制上岛", "屏幕录制上岛"),
                        summary = tr("recorder_summary", "在超级岛显示录屏状态，支持在录制画面中隐藏超级岛。"),
                        checked = settings.recorder,
                        onCheckedChange = { app.update(app.settings.copy(recorder = it)) },
                    )
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = tr("工具箱侧边栏启用柔光玻璃材质", "工具箱侧边栏启用柔光玻璃材质"),
                        summary = tr("工具箱侧边栏启用柔光玻璃材质说明", "适配新版安全服务，为包含视频工具箱等功能的侧边栏重新加入柔光玻璃材质"),
                        checked = settings.glass.enabled,
                        onCheckedChange = { app.update(app.settings.copy(glass = app.settings.glass.copy(enabled = it))) },
                    )
                    HomeGlassVisibility(settings.glass.enabled) {
                        Column {
                            OverlayDropdownPreference(
                                title = tr("glass_source", "柔光玻璃参数"),
                                items = SidebarGlassSource.entries.map { source ->
                                    when (source) {
                                        SidebarGlassSource.CUSTOM -> tr("自定义", "自定义")
                                        SidebarGlassSource.HYPERLIGHT -> tr("sfg", "HyperLight SFG API")
                                        SidebarGlassSource.SYSTEM -> tr("system_default", "系统默认")
                                    }
                                },
                                selectedIndex = settings.glassSource.ordinal,
                                onSelectedIndexChange = { index ->
                                    app.update(app.settings.copy(glassSource = SidebarGlassSource.entries[index]))
                                },
                            )
                            HomeGlassVisibility(settings.glassSource == SidebarGlassSource.CUSTOM) {
                                Column {
                                    ArrowPreference(
                                        title = tr("softGlassPresets", "柔光玻璃预设"),
                                        onClick = openPresets,
                                    )
                                    SoftGlassMaterialSliders(settings.glass) { change ->
                                        app.update(app.settings.copy(glass = change(app.settings.glass).normalized()))
                                    }
                                }
                            }
                            HomeGlassVisibility(settings.glassSource == SidebarGlassSource.HYPERLIGHT) {
                                Text(tr("sfg_help", "跟随 HyperLight 的侧边栏、视频和游戏参数。无法读取时保留系统原始参数。"),
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
                            }
                        }
                    }
                }
            }
            item {
                Text(tr("restart_help", "更改开关后，请点左上角重启对应的作用域应用。"),
                    style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}

@Composable
private fun VersionNoticeDialog(app: HookApplication) {
    val issues = app.versionIssues
    var lastSummary by remember { mutableStateOf("") }
    val summary = issues.joinToString("\n\n") { issue ->
        val scope = issue.required.scope
        val current = issue.installed?.toString() ?: tr("unknown_version", "未安装或无法读取版本")
        tr("version_message", "%s 的当前版本尚未适配，无法开启此功能。\n当前版本：%s\n需要版本：%s")
            .format(tr(scope.title, scope.title), current, issue.required.version)
    }
    SideEffect { if (issues.isNotEmpty()) lastSummary = summary }
    val dismiss = { app.dismissVersionIssues() }
    WindowDialog(
        show = issues.isNotEmpty(),
        title = tr("unsupported_version", "版本未适配"),
        summary = summary.ifEmpty { lastSummary },
        titleTextAlign = TextAlign.Start,
        summaryTextAlign = TextAlign.Start,
        onDismissRequest = dismiss,
    ) {
        GlassDialogButton(
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColorsPrimary(),
            onClick = dismiss,
        ) {
            Text(tr("versionNoticeGotIt", "我知道了"))
        }
    }
}

@Composable
private fun Settings(mode: String, setMode: (String) -> Unit, back: () -> Unit, about: () -> Unit) =
    AppPage(tr("设置", "设置"), back) { padding, scroll ->
        val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
        val dark = mode == "dark" || mode == "system" && systemDark
        AppList(padding, scroll) {
            item {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppearancePreviewTile(R.drawable.appearance_light_mode, tr("light_mode", "浅色模式"),
                        !dark, Modifier.weight(1f)) { setMode("light") }
                    AppearancePreviewTile(R.drawable.appearance_dark_mode, tr("dark_mode", "深色模式"),
                        dark, Modifier.weight(1f)) { setMode("dark") }
                }
                Spacer(Modifier.height(16.dp))
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(title = tr("follow_system", "跟随系统"), checked = mode == "system",
                        onCheckedChange = { setMode(if (it) "system" else if (systemDark) "dark" else "light") })
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    ArrowPreference(title = tr("关于", "关于"), onClick = about)
                }
            }
        }
    }

@Composable
private fun AppearancePreviewTile(
    drawableRes: Int,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    previewBackground: ComposeColor = ComposeColor.Transparent,
    imageFraction: Float = 1f,
    previewAspectRatio: Float = 1f,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = when {
            selected -> colors.primary
            focused -> colors.onBackground.copy(alpha = 0.6f)
            else -> ComposeColor.Transparent
        },
        animationSpec = tween(180),
        label = "appearance-preview-border",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.onBackground,
        animationSpec = tween(180),
        label = "appearance-preview-label",
    )
    val outerShape = SmoothRoundedCornerShape(28.dp, smoothing = 0.6f)
    val innerShape = SmoothRoundedCornerShape(23.dp, smoothing = 0.6f)

    Column(
        modifier = modifier
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(previewAspectRatio)
                .border(width = if (focused) 4.dp else 2.5.dp, color = borderColor, shape = outerShape)
                .padding(5.dp)
                .clip(innerShape)
                .background(previewBackground),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(drawableRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(imageFraction),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MiuixTheme.textStyles.body1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ApplySystemBarAppearance() {
    val activity = LocalContext.current as? Activity ?: return
    val view = LocalView.current
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val sheetLightNavBars = AppSheetSystemBars.lightNavigationBars
    SideEffect {
        activity.window.statusBarColor = Color.TRANSPARENT
        activity.window.navigationBarColor = Color.TRANSPARENT
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = sheetLightNavBars ?: !isDark
        }
    }
}

@Composable
internal fun AppList(padding: PaddingValues, scroll: ScrollBehavior, bottom: Int = 28,
    state: LazyListState = rememberLazyListState(), items: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface).nestedScroll(scroll.nestedScrollConnection),
        state = state,
        contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + bottom.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = items
    )
}

private fun openUrl(context: android.content.Context, url: String) = runCatching {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

@Composable
private fun About(back: () -> Unit) = AppPage(
    tr("关于", "关于"), back, showLargeTitle = false,
    pageBackground = { AboutMaterialBackground(Modifier.matchParentSize()) },
) { padding, scroll ->
    val context = LocalContext.current
    val unavailable = tr("未检测到", "未检测到")
    val marketName = remember { OsCompatibility.systemProperty("ro.product.marketname").ifBlank { unavailable } }
    val systemVersion = remember {
        OsCompatibility.systemProperty("ro.mi.os.version.incremental")
            .removePrefix("OS")
            .ifBlank { unavailable }
    }
    val androidVersion = remember { "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})" }
    var versionTaps by remember { mutableIntStateOf(0) }
    var confettiKey by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection), state = listState, contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 4.dp, 16.dp, padding.calculateBottomPadding() + 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                AboutAdvancedMaterialHeader(
                    onLogoClick = {},
                    onVersionClick = {
                        versionTaps++
                        if (versionTaps >= 5) {
                            versionTaps = 0
                            confettiKey++
                        }
                    },
                )
            }
            item {
                Card(Modifier.fillMaxWidth(), cornerRadius = 26.dp, colors = aboutCardColors()) {
                    Row(Modifier.fillMaxWidth().clickable { openUrl(context, "https://coldp.github.io/OfficialSite") }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.btm_m_avatar), tr("author", "btm_m"), Modifier.size(52.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        Column(Modifier.padding(start = 14.dp).weight(1f)) {
                            Text(tr("author", "btm_m"), style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Bold)
                            Text(tr("officialWebsiteUrl", "coldp.github.io/OfficialSite"), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 3.dp))
                        }
                        Image(rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary))
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth(), cornerRadius = 26.dp, colors = aboutCardColors()) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        DeviceInfoItem(marketName, tr("设备型号", "设备型号"))
                        DeviceInfoItem(androidVersion, tr("Android 版本", "Android 版本"))
                        DeviceInfoItem(systemVersion, tr("HyperOS 版本", "HyperOS 版本"))
                        DeviceInfoItem(tr("target_os", "HyperOS 4 (Android 17)"), tr("HyperBackport 适配版本", "HyperBackport 适配版本"))
                    }
                }
            }
            item { Text(tr("copyright", "© %d btm_m").format(Year.now().value), style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = .56f), modifier = Modifier.padding(start = 12.dp)) }
        }
        if (confettiKey > 0) {
            CompletionConfetti(
                playKey = confettiKey,
                modifier = Modifier.fillMaxSize(),
                pieceCount = 200,
                restingCountRange = 3..7,
                durationMillis = 7_000,
            )
        }
    }
}
