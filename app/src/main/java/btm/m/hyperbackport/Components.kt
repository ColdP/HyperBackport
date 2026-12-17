// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.items
import btm.m.liquidglass.hook.DampedDragAnimation
import btm.m.liquidglass.hook.InteractiveHighlight
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.runtimeShaderEffect
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import top.yukonga.miuix.kmp.blur.LayerBackdrop as MiuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import androidx.compose.foundation.shape.CornerSize
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.preference.*
import top.yukonga.miuix.kmp.preference.SliderPreference as MiuixSliderPreference
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

val LocalDialogBackdrop = compositionLocalOf<Backdrop?> { null }
internal var activeLanguageStrings by mutableStateOf<Map<String, String>>(emptyMap())

internal fun tr(key: String, fallback: String): String =
    activeLanguageStrings[key] ?: activeLanguageStrings[fallback] ?: fallback
@Composable
private fun RestartScopeDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onRestart: (Set<ScopeApplication>) -> Unit,
    availableTargets: Set<ScopeApplication> = ScopeApplication.entries.toSet(),
    scrollableList: Boolean = false,
    extraActions: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null,
) {
    var selectedTargets by remember(show) {
        mutableStateOf<Set<ScopeApplication>>(emptySet())
    }
    AppMochiSheet(
        show = show,
        onDismissRequest = onDismiss,
        initiallyExpanded = scrollableList,
    ) {
        AppMochiSheetHeader(
            title = tr("\u91cd\u542f\u4f5c\u7528\u57df\u5e94\u7528", "\u91cd\u542f\u4f5c\u7528\u57df\u5e94\u7528"),
            onClose = onDismiss,
            onConfirm = { onRestart(selectedTargets) },
            confirmEnabled = selectedTargets.isNotEmpty(),
            confirmLabel = tr("\u91cd\u542f", "\u91cd\u542f"),
        )
        AppMochiSheetContent(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                tr("\u9009\u62e9\u9700\u8981\u91cd\u542f\u7684\u5e94\u7528", "\u9009\u62e9\u9700\u8981\u91cd\u542f\u7684\u5e94\u7528"),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            AppSheetListCard {
                ScopeApplication.entries.filter { it in availableTargets }.forEach { target ->
                    MochiSheetListRow(
                        title = tr(target.title, target.title),
                        checked = target in selectedTargets,
                        onClick = {
                            selectedTargets = if (target in selectedTargets) selectedTargets - target else selectedTargets + target
                        },
                    )
                }
            }
            if (scrollableList) {
                GlassDialogButton({ selectedTargets = availableTargets }, Modifier.fillMaxWidth()) { Text(tr("全选", "全选")) }
            }
            if (extraActions != null) {
                extraActions(onDismiss)
            }
        }
    }
}

@Composable
internal fun HomeGlassVisibility(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = .96f),
        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = .96f),
    ) { content() }
}

@Composable
internal fun SoftGlassMaterialSliders(
    glass: SoftGlassSettings,
    onChange: ((SoftGlassSettings) -> SoftGlassSettings) -> Unit,
) {
    Column {
        ParameterIntSlide(tr("玻璃模糊", "玻璃模糊"), glass.refractionBlur, 0..200, "%", 100) { value -> onChange { it.copy(refractionBlur = value) } }
        softGlassParameters.forEach { parameter ->
            val default = if (parameter.key == "darker") -100 else 0
            ParameterIntSlide(
                tr(parameter.title, parameter.title),
                glass.adjustments[parameter.key] ?: default,
                parameter.adjustmentRange, "%", default,
            ) { value ->
                onChange { it.copy(adjustments = it.adjustments + (parameter.key to value)) }
            }
        }
    }
}

@Composable
internal fun EditableSliderPreference(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    title: String?,
    valueText: String?,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    defaultValue: Float = valueRange.start,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    centerValue: Float? = null,
) {
    var showValueDialog by remember { mutableStateOf(false) }
    // Asymmetric signed ranges still place their neutral value at the physical midpoint.
    val center = centerValue?.takeIf { it > valueRange.start && it < valueRange.endInclusive }
    val sliderValue = if (center == null) value else if (value <= center) {
        .5f * (value - valueRange.start) / (center - valueRange.start)
    } else {
        .5f + .5f * (value - center) / (valueRange.endInclusive - center)
    }
    MiuixSliderPreference(
        value = sliderValue,
        onValueChange = { position ->
            val adjusted = if (center == null) position else if (position <= .5f) {
                valueRange.start + position * 2f * (center - valueRange.start)
            } else {
                center + (position - .5f) * 2f * (valueRange.endInclusive - center)
            }
            onValueChange(if (center == null) adjusted else normalizeSliderValue(adjusted, valueRange, steps))
        },
        onValueChangeFinished = onValueChangeFinished,
        title = title,
        valueText = valueText,
        valueRange = if (center == null) valueRange else 0f..1f,
        steps = if (center == null) steps else 0,
        enabled = enabled,
        modifier = modifier,
        onClick = if (enabled) ({ showValueDialog = true }) else null,
    )
    if (showValueDialog) {
        SliderValueDialog(
            sliderTitle = title.orEmpty(),
            value = value,
            defaultValue = defaultValue,
            valueRange = valueRange,
            steps = steps,
            onDismiss = { showValueDialog = false },
            onSave = { adjustedValue ->
                onValueChange(adjustedValue)
                onValueChangeFinished()
                showValueDialog = false
            },
        )
    }
}

@Composable
private fun SliderValueDialog(
    sliderTitle: String,
    value: Float,
    defaultValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onDismiss: () -> Unit,
    onSave: (Float) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(formatSliderInput(value)) }
    val enteredValue = draft.trim().toFloatOrNull()
    val canSave = enteredValue != null &&
        enteredValue.isFinite() &&
        enteredValue >= valueRange.start &&
        enteredValue <= valueRange.endInclusive

    AppInputSheet(
        show = true,
        title = tr("数值调整", "数值调整"),
        summary = sliderTitle,
        onDismissRequest = onDismiss,
        onConfirm = { onSave(normalizeSliderValue(enteredValue!!, valueRange, steps)) },
        confirmEnabled = canSave,
        confirmLabel = tr("保存", "保存"),
    ) {
        MochiFormField(
            value = draft,
            onValueChange = { draft = it },
            label = sliderTitle,
            useLabelAsPlaceholder = true,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (canSave) {
                        onSave(normalizeSliderValue(enteredValue!!, valueRange, steps))
                        onDismiss()
                    }
                },
            ),
        )
        AppSheetListCard {
            MochiSheetListRow(
                title = tr("恢复默认数值", "恢复默认数值"),
                onClick = { draft = formatSliderInput(defaultValue.coerceIn(valueRange.start, valueRange.endInclusive)) },
            )
        }
    }
}

private fun normalizeSliderValue(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
): Float {
    if (steps <= 0) return value.coerceIn(valueRange.start, valueRange.endInclusive)
    val interval = (valueRange.endInclusive - valueRange.start) / (steps + 1)
    if (interval <= 0f) return valueRange.start
    return (valueRange.start + ((value - valueRange.start) / interval).roundToInt() * interval)
        .coerceIn(valueRange.start, valueRange.endInclusive)
}

private fun formatSliderInput(value: Float): String {
    val rounded = (value * 100_000f).roundToInt() / 100_000f
    return if (rounded == rounded.roundToInt().toFloat()) rounded.roundToInt().toString()
    else "%.5f".format(Locale.US, rounded).trimEnd('0').trimEnd('.')
}

@Composable
internal fun ParameterIntSlide(
    title: String,
    value: Int,
    range: IntRange,
    suffix: String = "",
    defaultValue: Int = range.first,
    enabled: Boolean = true,
    save: (Int) -> Unit,
) {
    var current by remember(value) { mutableFloatStateOf(value.toFloat()) }
    EditableSliderPreference(
        value = current,
        onValueChange = { current = it },
        onValueChangeFinished = { save(current.toInt().coerceIn(range.first, range.last)) },
        title = title,
        valueText = "${current.toInt()}$suffix",
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first - 1).coerceAtLeast(0),
        defaultValue = defaultValue.toFloat(),
        enabled = enabled,
    )
}

@Composable
internal fun aboutCardColors() = CardDefaults.defaultColors(
    MiuixTheme.colorScheme.surfaceContainer.copy(
        alpha = if (MiuixTheme.colorScheme.surface.luminance() < .5f) .60f else .65f,
    ),
)
@Composable
internal fun DeviceInfoItem(title: String, summary: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = MiuixTheme.textStyles.body1)
        Text(
            summary,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
internal fun AppPage(
    title: String,
    onBack: (() -> Unit)? = null,
    restartScopes: Set<ScopeApplication> = emptySet(),
    restartEnabled: Boolean = true,
    restartScrollableList: Boolean = false,
    restartDialogExtra: (@Composable ColumnScope.(() -> Unit) -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    showLargeTitle: Boolean = true,
    onLargeTitleClick: (() -> Unit)? = null,
    pageBackground: (@Composable BoxScope.() -> Unit)? = null,
    header: @Composable () -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    coveredBlur: Dp = 0.dp,
    content: @Composable (PaddingValues, ScrollBehavior) -> Unit,
) {
    val context = LocalContext.current
    var showRestartScopeDialog by remember { mutableStateOf(false) }
    val scroll = MiuixScrollBehavior()
    val backdrop = rememberLayerBackdrop()
    val surface = MiuixTheme.colorScheme.surface
    val progressiveBackdrop = rememberMiuixLayerBackdrop {
        drawRect(surface)
        drawContent()
    }
    val collapsedFraction = scroll.state.collapsedFraction.coerceIn(0f, 1f)
    val topBarMaterialProgress by animateFloatAsState(
        targetValue = collapsedFraction,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "topBarMaterialProgress",
    )
    CompositionLocalProvider(
        LocalToolbarBackdrop provides backdrop,
        LocalToolbarCollapsed provides collapsedFraction,
        LocalDialogBackdrop provides backdrop,
        LocalMiuixBackdrop provides progressiveBackdrop,
    ) {
    val mochiActive = usesMochiGlass(followAppGlassMaterial = false)
    Box(Modifier.fillMaxSize().background(surface)) {
    pageBackground?.let {
        Box(
            Modifier.fillMaxSize()
                .then(if (mochiActive) Modifier.appMochiLayerBackdrop(backdrop) else Modifier.layerBackdrop(backdrop))
                .miuixLayerBackdrop(progressiveBackdrop),
        ) { it() }
    }
    Scaffold(
        modifier = Modifier.blur(coveredBlur),
        containerColor = ComposeColor.Transparent,
        topBar = {
            ProgressiveTopBarMaterial(
                backdrop = progressiveBackdrop,
                collapsedFraction = topBarMaterialProgress,
                legacyBackdrop = pageBackground?.let { backdrop },
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth()) {
                        TopAppBar(
                            title = "",
                            largeTitle = if (showLargeTitle) title else "",
                            color = ComposeColor.Transparent,
                            scrollBehavior = scroll,
                            navigationIcon = {
                                if (restartScopes.isNotEmpty()) {
                                    GlassRefreshButton(backdrop, collapsedFraction, restartEnabled) {
                                        showRestartScopeDialog = true
                                    }
                                } else onBack?.let { GlassBackButton(backdrop, collapsedFraction, it) }
                            },
                            actions = {
                                actions()
                            },
                        )
                        // Overlay the collapsed title without contributing another row's height.
                        Box(Modifier.matchParentSize()) {
                            if (showLargeTitle && onLargeTitleClick != null && collapsedFraction < 1f / 3f) {
                                // Restrict taps to the expanded title area, below navigation/actions.
                                Box(
                                    Modifier.matchParentSize()
                                        .windowInsetsPadding(WindowInsets.statusBars)
                                        .padding(top = TopAppBarDefaults.CollapsedHeight)
                                        .padding(horizontal = TopAppBarDefaults.TitlePadding)
                                        .clickable(
                                            interactionSource = null,
                                            indication = null,
                                            onClickLabel = title,
                                            onClick = onLargeTitleClick,
                                        ),
                                )
                            }
                            Box(
                                Modifier.windowInsetsPadding(WindowInsets.statusBars).height(52.dp).fillMaxWidth()
                                    .graphicsLayer { alpha = scroll.state.collapsedFraction }
                                    .padding(horizontal = 64.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(title, style = MiuixTheme.textStyles.title3, maxLines = 1)
                            }
                        }
                    }
                    header()
                }
            }
        }
    ) { padding ->
        val contentModifier = Modifier.fillMaxSize()
            .then(if (mochiActive) Modifier.appMochiLayerBackdrop(backdrop) else Modifier.layerBackdrop(backdrop))
            .then(if (usesMochiGlass()) Modifier.graphicsLayer() else Modifier)
        Box(
            if (pageBackground == null) contentModifier.miuixLayerBackdrop(progressiveBackdrop) else contentModifier
        ) {
            content(padding, scroll)
        }
        RestartScopeDialog(
            show = showRestartScopeDialog,
            onDismiss = { showRestartScopeDialog = false },
            onRestart = { targets ->
                SystemUiRestarter.restart(context, targets)
                showRestartScopeDialog = false
            },
            availableTargets = restartScopes,
            scrollableList = restartScrollableList,
            extraActions = restartDialogExtra,
        )
    }
    overlay()
    }
    }
}

@Composable
internal fun AboutAdvancedMaterialHeader(onLogoClick: () -> Unit, onVersionClick: () -> Unit) {
    val density = LocalDensity.current
    val dark = MiuixTheme.colorScheme.surface.luminance() < .5f
    val versionColor = MiuixTheme.colorScheme.onSurface.copy(alpha = .78f).toArgb()
    BoxWithConstraints(Modifier.fillMaxWidth().height(310.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        val width = maxWidth - 18.dp
        val logoSize = width * (.94f / 3.91f) * 2.78f * .8f * .95f
        val textWidth = width * (2.97f / 3.91f)
        AndroidView(factory = { BackportBrandView(it) }, update = { view ->
            view.configure(with(density) { logoSize.roundToPx() }, with(density) { textWidth.roundToPx() }, "${BuildConfig.VERSION_NAME}-${BuildConfig.BUILD_DATE}", versionColor, dark, onLogoClick, onVersionClick)
        }, modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun GlassToolbarIconButton(
    icon: VariableSymbol,
    description: String,
    backdrop: LayerBackdrop? = LocalToolbarBackdrop.current,
    collapsedFraction: Float = LocalToolbarCollapsed.current,
    containerPadding: PaddingValues = PaddingValues(horizontal = 2.dp),
    iconTranslationX: Dp = 0.dp,
    onClick: () -> Unit,
) = GlassToolbarIconButton(
    painter = rememberSymbolPainter(icon),
    description = description,
    backdrop = backdrop,
    collapsedFraction = collapsedFraction,
    containerPadding = containerPadding,
    iconTranslationX = iconTranslationX,
    onClick = onClick,
)

@Composable
internal fun GlassToolbarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    backdrop: LayerBackdrop? = LocalToolbarBackdrop.current,
    collapsedFraction: Float = LocalToolbarCollapsed.current,
    containerPadding: PaddingValues = PaddingValues(horizontal = 2.dp),
    iconTranslationX: Dp = 0.dp,
    onClick: () -> Unit,
) = GlassToolbarIconButton(
    painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(icon),
    description = description,
    backdrop = backdrop,
    collapsedFraction = collapsedFraction,
    containerPadding = containerPadding,
    iconTranslationX = iconTranslationX,
    onClick = onClick,
)

@Composable
private fun GlassToolbarIconButton(
    painter: androidx.compose.ui.graphics.painter.Painter,
    description: String,
    backdrop: LayerBackdrop? = LocalToolbarBackdrop.current,
    collapsedFraction: Float = LocalToolbarCollapsed.current,
    containerPadding: PaddingValues = PaddingValues(horizontal = 2.dp),
    iconTranslationX: Dp = 0.dp,
    onClick: () -> Unit,
) {
    val animationScope = rememberCoroutineScope()
    val drag = remember(animationScope) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = 0f,
            valueRange = -1f..1f,
            visibilityThreshold = .001f,
            initialScale = 1f,
            pressedScale = 1.08f,
            onDragStopped = { animateToValue(0f) },
            onDrag = { size, amount -> updateValue((targetValue + amount.x / size.width.coerceAtLeast(1)).coerceIn(-1f, 1f)) },
        )
    }
    val highlight = remember(animationScope) {
        InteractiveHighlight(animationScope) { size, offset ->
            androidx.compose.ui.geometry.Offset(offset.x.coerceIn(0f, size.width), offset.y.coerceIn(0f, size.height))
        }
    }
    val glassTint = MiuixTheme.colorScheme.surface.copy(alpha = TOOLBAR_GLASS_SURFACE_ALPHA)
    val iconColor = MiuixTheme.colorScheme.onSurface
    val glassAlpha by animateFloatAsState(collapsedFraction, tween(180), label = "toolbarButtonGlassAlpha")
    Box(
        Modifier.padding(containerPadding)
            .then(Modifier.size(46.dp))
            .then(highlight.gestureModifier)
            .then(drag.modifier)
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val hyperOsGlass = isHyperOsGlassEnabled()
        val toolbarCircleGlass = if (hyperOsGlass) {
            val circleGlassShape = remember { GlassShape(CornerSize(50), CornerSize(50), CornerSize(50), CornerSize(50)) }
            val fallbackFill = GlassTopAppBarDefaults.buttonFill()
            Modifier
                .graphicsLayer {
                    alpha = glassAlpha
                    scaleX = drag.scaleX
                    scaleY = drag.scaleY
                    val velocity = abs(drag.velocity.coerceIn(-1f, 1f))
                    scaleX *= 1f + velocity * .12f
                    scaleY /= 1f + velocity * .08f
                    translationX = drag.value * 5.dp.toPx()
                }
                .glassPanel(
                    backdrop = LocalMiuixBackdrop.current,
                    shape = circleGlassShape,
                    material = GlassTopAppBarDefaults.buttonMaterial().translucentHyperGlass(),
                    stroke = GlassTopAppBarDefaults.buttonStroke(),
                    shadow = GlassShadows.Float,
                    shading = false,
                    fallback = Modifier.clip(circleGlassShape).background(fallbackFill, circleGlassShape),
                )
        } else {
            Modifier
                .graphicsLayer { alpha = glassAlpha }
                .then(if (backdrop != null) Modifier.drawAppGlassBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(TOOLBAR_GLASS_BLUR_RADIUS.toPx())
                        toolbarGlassLens(drag.pressProgress)
                    },
                    highlight = { toolbarGlassHighlight(drag.pressProgress) },
                    shadow = { Shadow.Default.copy(radius = 5.dp, color = ComposeColor.Black, alpha = .24f) },
                    innerShadow = null,
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = abs(drag.velocity.coerceIn(-1f, 1f))
                        scaleX *= 1f + velocity * .12f
                        scaleY /= 1f + velocity * .08f
                        translationX = drag.value * 5.dp.toPx()
                    },
                    onDrawSurface = { drawCircle(glassTint) },
                ) else Modifier.background(glassTint, CircleShape))
        }
        Box(
            Modifier.matchParentSize()
                .then(toolbarCircleGlass)
                .then(highlight.modifier),
        ) {
        }
        Image(
            painter,
            description,
            Modifier.size(22.dp).graphicsLayer { translationX = iconTranslationX.toPx() },
            colorFilter = ColorFilter.tint(iconColor),
        )
    }
}

@Composable
private fun ProgressiveTopBarMaterial(
    backdrop: MiuixLayerBackdrop,
    collapsedFraction: Float,
    legacyBackdrop: LayerBackdrop? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val minimumContentHeightPx = with(density) { PROGRESSIVE_TOP_BAR_MINIMUM_CONTENT_HEIGHT.dp.roundToPx() }
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val foreground = subcompose("progressive-top-bar-foreground") {
            Box(Modifier.fillMaxWidth(), content = content)
        }.map { measurable -> measurable.measure(constraints.copy(minHeight = 0)) }
        val width = (foreground.maxOfOrNull { it.width } ?: constraints.minWidth)
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (foreground.maxOfOrNull { it.height } ?: constraints.minHeight)
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        // Extend only the Miuix material; keep the title-bar layout height unchanged.
        val baseMaterialHeight = height.coerceAtLeast(minimumContentHeightPx)
        val materialHeight = if (legacyBackdrop == null) {
            (baseMaterialHeight * PROGRESSIVE_TOP_BAR_HEIGHT_FACTOR).toInt()
        } else {
            baseMaterialHeight
        }
        val background = subcompose("progressive-top-bar-background") {
            if (legacyBackdrop != null) {
                LegacyProgressiveTopBarBackground(
                    backdrop = legacyBackdrop,
                    progress = collapsedFraction,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                ProgressiveTopBarBackground(
                    backdrop = backdrop,
                    progress = collapsedFraction,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }.map { measurable -> measurable.measure(Constraints.fixed(width, materialHeight)) }
        layout(width, height) {
            background.forEach { it.placeRelative(0, 0) }
            foreground.forEach { it.placeRelative(0, 0) }
        }
    }
}

@Composable
private fun LegacyProgressiveTopBarBackground(
    backdrop: LayerBackdrop,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    if (progress <= 0f) return
    Box(modifier.graphicsLayer { alpha = progress }) {
        Box(
            Modifier.matchParentSize()
                .expandDrawHeight(TOP_BAR_MATERIAL_HEIGHT_FACTOR)
                .drawPlainBackdrop(
                    backdrop = backdrop,
                    shape = { androidx.compose.ui.graphics.RectangleShape },
                    effects = {
                        blur(8.dp.toPx())
                        runtimeShaderEffect(
                            key = "about-progressive-blur-alpha-mask",
                            shaderString = PROGRESSIVE_BLUR_ALPHA_MASK_SHADER,
                            uniformShaderName = "content",
                        ) { setFloatUniform("size", size.width, size.height) }
                    },
                )
        )
    }
}

@Composable
private fun ProgressiveTopBarBackground(
    backdrop: MiuixLayerBackdrop,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    if (progress <= 0f) return
    val surface = MiuixTheme.colorScheme.surface
    Box(modifier.graphicsLayer { alpha = progress }) {
        Box(
            Modifier.matchParentSize().progressiveTextureBlur(
                backdrop = backdrop,
                shape = androidx.compose.ui.graphics.RectangleShape,
                blurRadius = PROGRESSIVE_TOP_BAR_BLUR_RADIUS,
                gradient = ProgressiveBlur.Top.copy(startFraction = PROGRESSIVE_TOP_BAR_BLUR_FADE_START),
            )
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to surface.copy(alpha = PROGRESSIVE_TOP_BAR_OVERLAY_ALPHA),
                    PROGRESSIVE_TOP_BAR_OVERLAY_END to ComposeColor.Transparent,
                    1f to ComposeColor.Transparent,
                )
            )
        )
    }
}

private const val PROGRESSIVE_TOP_BAR_BLUR_RADIUS = 3.6f
private const val PROGRESSIVE_TOP_BAR_BLUR_FADE_START = 0.60f
private const val PROGRESSIVE_TOP_BAR_OVERLAY_ALPHA = 0.94f
private const val PROGRESSIVE_TOP_BAR_OVERLAY_END = 0.80f
private const val PROGRESSIVE_TOP_BAR_MINIMUM_CONTENT_HEIGHT = 56f
private const val PROGRESSIVE_TOP_BAR_HEIGHT_FACTOR = 1.22f
private const val TOP_BAR_MATERIAL_HEIGHT_FACTOR = 1.4926275f
private const val TOOLBAR_GLASS_SURFACE_ALPHA = .80f
internal val TOOLBAR_GLASS_BLUR_RADIUS = 2.dp
private val TOOLBAR_GLASS_LENS_HEIGHT = 16.dp
private val TOOLBAR_GLASS_LENS_AMOUNT = 32.dp

private const val PROGRESSIVE_BLUR_ALPHA_MASK_SHADER = """
uniform shader content;
uniform float2 size;
half4 main(float2 coord) {
    float blurAlpha = smoothstep(size.y, size.y * 0.5, coord.y);
    return content.eval(coord) * blurAlpha;
}
"""

private fun Modifier.expandDrawHeight(factor: Float) = layout { measurable, constraints ->
    val expandedHeight = (constraints.maxHeight * factor).toInt()
    val placeable = measurable.measure(constraints.copy(minHeight = expandedHeight, maxHeight = expandedHeight))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.placeRelative(0, 0) }
}

internal fun BackdropEffectScope.toolbarGlassLens(progress: Float = 0f) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    lens(
        (TOOLBAR_GLASS_LENS_HEIGHT + 4.dp * clampedProgress).toPx(),
        (TOOLBAR_GLASS_LENS_AMOUNT + 8.dp * clampedProgress).toPx(),
        depthEffect = true,
        chromaticAberration = true,
    )
}

internal fun toolbarGlassHighlight(progress: Float = 0f): Highlight {
    val clampedProgress = progress.coerceIn(0f, 1f)
    return Highlight.Default.copy(
        width = .75.dp,
        blurRadius = .4.dp,
        alpha = .76f + clampedProgress * .24f,
    )
}

@Composable
private fun GlassBackButton(backdrop: LayerBackdrop, collapsedFraction: Float, onClick: () -> Unit) {
    GlassToolbarIconButton(
        icon = MiuixIcons.Symbol.ChevronBackward,
        description = tr("\u8fd4\u56de", "\u8fd4\u56de"),
        onClick = onClick,
        backdrop = backdrop,
        collapsedFraction = collapsedFraction,
        containerPadding = PaddingValues(start = 8.dp),
        iconTranslationX = -1.15.dp,
    )
}

@Composable
private fun GlassRefreshButton(
    backdrop: LayerBackdrop,
    collapsedFraction: Float,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val animationScope = rememberCoroutineScope()
    val drag = remember(animationScope) {
        DampedDragAnimation(
            animationScope = animationScope,
            initialValue = 0f,
            valueRange = -1f..1f,
            visibilityThreshold = .001f,
            initialScale = 1f,
            pressedScale = 1.08f,
            onDragStopped = { animateToValue(0f) },
            onDrag = { size, amount -> updateValue((targetValue + amount.x / size.width.coerceAtLeast(1)).coerceIn(-1f, 1f)) }
        )
    }
    val highlight = remember(animationScope) {
        InteractiveHighlight(animationScope) { size, offset -> androidx.compose.ui.geometry.Offset(offset.x.coerceIn(0f, size.width), offset.y.coerceIn(0f, size.height)) }
    }
    val glassTint = MiuixTheme.colorScheme.surface.copy(alpha = TOOLBAR_GLASS_SURFACE_ALPHA)
    val iconColor = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .38f)
    val glassAlpha by animateFloatAsState(collapsedFraction, tween(180), label = "refreshButtonGlassAlpha")
    Box(
        Modifier.padding(start = 8.dp).size(46.dp)
            .then(if (enabled) highlight.gestureModifier else Modifier)
            .then(if (enabled) drag.modifier else Modifier)
            .clickable(enabled = enabled, interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val refreshCircleGlass = if (isHyperOsGlassEnabled()) {
            val circleGlassShape = remember { GlassShape(CornerSize(50), CornerSize(50), CornerSize(50), CornerSize(50)) }
            val fallbackFill = GlassTopAppBarDefaults.buttonFill()
            Modifier
                .graphicsLayer {
                    alpha = glassAlpha
                    scaleX = drag.scaleX
                    scaleY = drag.scaleY
                    val velocity = abs(drag.velocity.coerceIn(-1f, 1f))
                    scaleX *= 1f + velocity * .12f
                    scaleY /= 1f + velocity * .08f
                    translationX = drag.value * 5.dp.toPx()
                }
                .glassPanel(
                    backdrop = LocalMiuixBackdrop.current,
                    shape = circleGlassShape,
                    material = GlassTopAppBarDefaults.buttonMaterial().translucentHyperGlass(),
                    stroke = GlassTopAppBarDefaults.buttonStroke(),
                    shadow = GlassShadows.Float,
                    shading = false,
                    fallback = Modifier.clip(circleGlassShape).background(fallbackFill, circleGlassShape),
                )
        } else {
            Modifier
                .graphicsLayer { alpha = glassAlpha }
                .drawAppGlassBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(TOOLBAR_GLASS_BLUR_RADIUS.toPx())
                        toolbarGlassLens(drag.pressProgress)
                    },
                    highlight = { toolbarGlassHighlight(drag.pressProgress) },
                    shadow = {
                        Shadow.Default.copy(
                            radius = 5.dp,
                            color = ComposeColor.Black,
                            alpha = .24f,
                        )
                    },
                    innerShadow = null,
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = abs(drag.velocity.coerceIn(-1f, 1f))
                        scaleX *= 1f + velocity * .12f
                        scaleY /= 1f + velocity * .08f
                        translationX = drag.value * 5.dp.toPx()
                    },
                    onDrawSurface = { drawCircle(glassTint) }
                )
        }
        Box(
            Modifier.matchParentSize()
                .then(refreshCircleGlass)
                .then(highlight.modifier)
        )
        Image(
            rememberSymbolPainter(MiuixIcons.Symbol.Refresh),
            tr("重启作用域应用", "重启作用域应用"),
            Modifier.size(22.dp),
            colorFilter = ColorFilter.tint(iconColor),
        )
    }
}

val LocalToolbarBackdrop = compositionLocalOf<LayerBackdrop?> { null }
private val LocalToolbarCollapsed = compositionLocalOf { 1f }

@Composable
internal fun OverlayDropdownPreference(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showValueOnEnd: Boolean = false,
    disabledIndices: Set<Int> = emptySet(),
    onSelectedIndexChange: (Int) -> Unit,
) {
    val hapticFeedback = LocalHapticFeedback.current
    val isEnabled = enabled && items.isNotEmpty()
    GlassDropdownPreference(
        title = title,
        items = items,
        selectedIndex = selectedIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0)),
        enabled = isEnabled,
        modifier = modifier,
        backdrop = LocalToolbarBackdrop.current,
        showValueOnEnd = showValueOnEnd,
        disabledIndices = disabledIndices,
        onSelectedIndexChange = { selected ->
            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
            onSelectedIndexChange(selected)
        },
    )
}
