// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.MoreCircle
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

private enum class SaveMode { NEW, CURRENT, COPY }

private fun SoftGlassPreset.displayName() = if (builtIn) tr(name, name) else name

@Composable
internal fun SoftGlassPresetsPage(app: HookApplication, back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(app) { app.getSharedPreferences("glass_presets", Context.MODE_PRIVATE) }
    val builtIns = remember { builtInSoftGlassPresets() }
    var library by remember(prefs) { mutableStateOf(GlassPresetLibrary.read(prefs)) }
    fun find(id: String?) = builtIns.find { it.id == id } ?: library.users.find { it.id == id }
    val applied = find(library.appliedId)
    val current = app.settings.glass
    var saveMode by rememberSaveable { mutableStateOf<SaveMode?>(null) }
    var copyId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmNew by rememberSaveable { mutableStateOf(false) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var qrId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingJson by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingQr by rememberSaveable { mutableStateOf<String?>(null) }
    val coroutine = rememberCoroutineScope()
    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun persist(next: GlassPresetLibrary) {
        next.write(prefs, library)
        library = next
    }
    fun use(preset: SoftGlassPreset, save: Boolean = false) {
        val next = if (save) library.save(preset) else library
        persist(next.copy(appliedId = preset.id))
        val settings = app.settings
        app.update(settings.copy(glass = preset.applyTo(settings.glass)))
    }
    fun hasSpace(): Boolean {
        if (library.users.size < GlassPresetLibrary.MAX_USERS) return true
        toast(tr("presets_full", "已保存 100 个预设，请先删除不需要的预设。"))
        return false
    }
    fun savePreset(name: String) {
        if (!hasSpace()) return
        val glass = when (saveMode) {
            SaveMode.NEW -> SoftGlassSettings().resetParameters()
            SaveMode.CURRENT -> library.snapshot(app.settings.glass, applied)
            SaveMode.COPY -> library.snapshot(app.settings.glass, find(copyId))
            null -> return
        }
        use(SoftGlassPreset(name.trim(), glass), save = true)
        saveMode = null
        toast(tr("预设已保存", "预设已保存"))
    }
    fun beginNewPreset() {
        if (!hasSpace()) return
        val baseline = applied?.settings ?: SoftGlassSettings().resetParameters()
        if (current.matchesSidebar(baseline)) saveMode = SaveMode.NEW else confirmNew = true
    }
    fun importPayload(payload: String) {
        val preset = runCatching { SoftGlassPresetCodec.decode(payload) }.getOrNull()
        if (preset == null) {
            toast(tr("导入失败", "导入失败"))
        } else if (hasSpace()) {
            use(preset, save = true)
            toast(tr("预设已导入", "预设已导入"))
        }
    }
    val jsonImport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) coroutine.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        val buffer = CharArray(SoftGlassPresetCodec.MAX_PAYLOAD_LENGTH + 1)
                        var length = 0
                        while (length < buffer.size) {
                            val count = it.read(buffer, length, buffer.size - length)
                            if (count < 0) break
                            length += count
                        }
                        require(length <= SoftGlassPresetCodec.MAX_PAYLOAD_LENGTH)
                        String(buffer, 0, length)
                    } ?: error("Missing input")
                }
            }.onSuccess(::importPayload).onFailure { toast(tr("导入失败", "导入失败")) }
        }
    }
    val qrImport = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) coroutine.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    require(bounds.outWidth > 0 && bounds.outHeight > 0)
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 1
                        while (bounds.outWidth / inSampleSize > 2048 || bounds.outHeight / inSampleSize > 2048) inSampleSize *= 2
                    }
                    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: error("Missing image")
                    try { readPresetQrCode(bitmap) } finally { bitmap.recycle() }
                }
            }.onSuccess(::importPayload).onFailure { toast(tr("导入失败", "导入失败")) }
        }
    }

    fun exportFile(uri: Uri?, payload: String?, image: Boolean) {
        if (uri == null || payload == null) return
        coroutine.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val stream = requireNotNull(context.contentResolver.openOutputStream(uri))
                    stream.use { writePresetFile(it, payload, image) }
                }
            }.onSuccess { toast(tr("预设已导出", "预设已导出")) }
                .onFailure { toast(tr("导出失败", "导出失败")) }
        }
    }
    val jsonExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        exportFile(it, pendingJson, false)
        pendingJson = null
    }
    val qrExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) {
        exportFile(it, pendingQr, true)
        pendingQr = null
    }
    fun share(preset: SoftGlassPreset, image: Boolean) {
        coroutine.launch {
            runCatching {
                val intent = withContext(Dispatchers.IO) {
                    presetShareIntent(context, SoftGlassPresetCodec.encode(preset), image)
                }
                context.startActivity(Intent.createChooser(intent, tr("share_preset", "分享预设")))
            }.onFailure { toast(tr("share_failed", "分享失败")) }
        }
    }
    AppPage(tr("softGlassPresets", "柔光玻璃预设"), back) { padding, scroll ->
        AppList(padding, scroll) {
            item {
                Group(tr("softGlassPresets", "柔光玻璃预设")) {
                    Text(
                        tr("sidebar_preset_hint", "点按或长按预设可使用、编辑或分享。导入后会自动应用 15 项侧边栏参数，不会更改开关。"),
                        modifier = Modifier.padding(16.dp), style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    ArrowPreference(title = tr("save_current_preset", "保存当前参数"), onClick = {
                        if (hasSpace()) saveMode = SaveMode.CURRENT
                    })
                    ArrowPreference(title = tr("新建预设", "新建预设"), onClick = ::beginNewPreset)
                    ArrowPreference(title = tr("导入预设", "导入预设"), onClick = { if (hasSpace()) showImport = true })
                }
            }
            item {
                PresetGroup(tr("内置预设", "内置预设"), builtIns, applied, current) { selectedId = it }
            }
            item {
                PresetGroup(tr("用户预设", "用户预设"), library.users, applied, current) { selectedId = it }
            }
        }
        SavePresetDialog(saveMode, { saveMode = null }, ::savePreset)
        ImportPresetDialog(showImport, { showImport = false }, {
            showImport = false
            jsonImport.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }, {
            showImport = false
            qrImport.launch("image/*")
        })
        NewPresetConfirmationDialog(confirmNew, { confirmNew = false }) {
            confirmNew = false
            saveMode = SaveMode.NEW
        }
        find(selectedId)?.let { preset ->
            SoftGlassPresetActionDialog(
                preset = preset,
                canSave = !preset.builtIn && !current.matchesSidebar(preset.settings),
                onDismiss = { selectedId = null },
                onSave = {
                    val stored = find(preset.id) ?: preset
                    use(stored.copy(settings = stored.settings.withSidebarValues(app.settings.glass)), save = true)
                    selectedId = null
                    toast(tr("预设已保存", "预设已保存"))
                },
                onSaveAs = {
                    selectedId = null
                    if (hasSpace()) {
                        copyId = preset.id
                        saveMode = SaveMode.COPY
                    }
                },
                onUse = {
                    use(find(preset.id) ?: preset)
                    selectedId = null
                    toast(tr("预设已应用", "预设已应用"))
                },
                onExport = { selectedId = null; exportId = preset.id },
                onShare = { selectedId = null; share(find(preset.id) ?: preset, false) },
                onDelete = { selectedId = null; deleteId = preset.id },
                editableName = !preset.builtIn,
                onRename = { name -> persist(library.save(preset.copy(name = name))) },
            )
        }
        find(deleteId)?.let { preset ->
            PresetDeleteConfirmationDialog(preset.displayName(), { deleteId = null }) {
                persist(library.delete(preset.id))
                deleteId = null
            }
        }
        find(exportId)?.let { preset ->
            ExportPresetDialog(true, preset, { exportId = null }, {
                pendingJson = SoftGlassPresetCodec.encode(preset)
                exportId = null
                jsonExport.launch("HyperBackport-glass-preset.json")
            }, {
                qrId = preset.id
                exportId = null
            })
        }
        find(qrId)?.let { preset ->
            QrShareDialog(preset, { qrId = null }, {
                pendingQr = SoftGlassPresetCodec.encode(preset)
                qrExport.launch("HyperBackport-glass-preset.png")
            }, { share(preset, true) })
        }
    }
}

@Composable
private fun PresetGroup(
    title: String,
    presets: List<SoftGlassPreset>,
    applied: SoftGlassPreset?,
    current: SoftGlassSettings,
    select: (String) -> Unit,
) {
    Group(title) {
        if (presets.isEmpty()) {
            Text(tr("暂无保存的用户预设", "暂无保存的用户预设"), Modifier.padding(16.dp), style = MiuixTheme.textStyles.body2)
        }
        presets.forEach { preset ->
            val active = applied?.id == preset.id
            PresetRow(preset, active, active && !current.matchesSidebar(preset.settings)) { select(preset.id) }
        }
    }
}

@Composable
private fun Group(
    title: String,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        SmallTitle(title, insideMargin = PaddingValues(start = 12.dp, top = 4.dp, end = 12.dp, bottom = 4.dp))
        SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = insideMargin) { content() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetRow(
    preset: SoftGlassPreset,
    applied: Boolean = false,
    modified: Boolean = false,
    onSelect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onSelect, onLongClick = onSelect).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(preset.displayName(), modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body1)
        val icon = when {
            !applied -> MiuixIcons.Symbol.ChevronForward
            modified -> MiuixIcons.Symbol.MoreCircle
            else -> MiuixIcons.Symbol.Ok
        }
        val color = when {
            modified -> ComposeColor(0xFFFFB200)
            applied -> ComposeColor(0xFF0088FF)
            else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
        }
        val status = when {
            modified -> tr("preset_modified", "已修改，尚未保存")
            applied -> tr("preset_active", "正在使用")
            else -> null
        }
        Image(rememberSymbolPainter(icon), status, Modifier.size(22.dp), colorFilter = ColorFilter.tint(color))
    }
}

@Composable
private fun SavePresetDialog(mode: SaveMode?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable(mode) { mutableStateOf("") }
    AppInputSheet(
        show = mode != null,
        title = when (mode) {
            SaveMode.NEW -> tr("新建预设", "新建预设")
            SaveMode.CURRENT -> tr("save_current_preset", "保存当前参数")
            SaveMode.COPY -> tr("另存为", "另存为")
            null -> ""
        },
        onDismissRequest = onDismiss,
        onConfirm = { onSave(name) },
        confirmEnabled = name.isNotBlank(),
        confirmLabel = tr("确定", "确定"),
    ) {
        MochiFormField(
            value = name,
            onValueChange = { name = it.take(40) },
            label = tr("预设名", "预设名"),
            useLabelAsPlaceholder = true,
            singleLine = true,
        )
    }
}

@Composable
private fun ImportPresetDialog(show: Boolean, onDismiss: () -> Unit, onJson: () -> Unit, onQr: () -> Unit) {
    AppActionSheet(
        show = show,
        title = tr("导入预设", "导入预设"),
        onDismissRequest = onDismiss,
        showCloseButton = true,
    ) {
        AppSheetListCard {
            MochiSheetListRow(title = tr("JSON", "JSON"), chevron = true, onClick = onJson)
            MochiSheetListRow(title = tr("二维码", "二维码"), chevron = true, onClick = onQr)
        }
    }
}

@Composable
private fun SoftGlassPresetActionDialog(
    preset: SoftGlassPreset,
    canSave: Boolean,
    editableName: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onUse: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
) {
    var name by rememberSaveable(preset.id) { mutableStateOf(preset.displayName()) }
    fun commitName() {
        if (!editableName) return
        val normalized = name.trim().take(40)
        if (normalized.isNotBlank() && normalized != preset.displayName()) {
            onRename(normalized)
        }
    }
    AppInputSheet(
        show = true,
        title = preset.displayName(),
        onDismissRequest = onDismiss,
        onConfirm = {
            if (editableName) commitName()
            onUse()
        },
        confirmEnabled = !editableName || name.trim().isNotBlank(),
        confirmLabel = tr("使用", "使用"),
    ) {
        if (editableName) {
            MochiFormField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = tr("预设名", "预设名"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commitName() }),
            )
        }
        AppSheetListCard {
            MochiSheetListRow(title = tr("使用", "使用"), chevron = true, onClick = { commitName(); onUse() })
            if (editableName) {
                val renamed = name.isNotBlank() && name.trim() != preset.name
                MochiSheetListRow(
                    title = if (renamed) tr("rename_preset", "重命名") else tr("保存", "保存"),
                    enabled = name.isNotBlank() && (canSave || renamed),
                    onClick = {
                        if (renamed) commitName() else onSave()
                    },
                )
            }
            MochiSheetListRow(title = tr("另存为", "另存为"), chevron = true, onClick = onSaveAs)
            MochiSheetListRow(title = tr("share_preset", "分享预设"), chevron = true, onClick = { commitName(); onShare() })
            MochiSheetListRow(title = tr("导出", "导出"), chevron = true, onClick = { commitName(); onExport() })
            if (!preset.builtIn) {
                MochiSheetListRow(title = tr("删除", "删除"), destructive = true, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun NewPresetConfirmationDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    WindowDialog(
        show = show,
        title = tr("新建预设确认", "新建预设确认"),
        summary = tr("新建预设确认内容", "当前预设有未保存的修改。继续新建预设将恢复默认参数，是否继续？"),
        onDismissRequest = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassDialogButton(onDismiss, Modifier.weight(1f)) { Text(tr("取消", "取消")) }
            GlassDialogButton(onConfirm, Modifier.weight(1f), colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr("继续", "继续")) }
        }
    }
}

@Composable
private fun PresetDeleteConfirmationDialog(
    name: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    WindowDialog(
        show = true,
        title = tr("确认删除预设", "确认删除预设"),
        summary = String.format(Locale.getDefault(), tr("确认删除预设内容", "确定要删除预设“%s”吗？删除后无法恢复。"), name),
        onDismissRequest = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassDialogButton(onDismiss, Modifier.weight(1f)) { Text(tr("取消", "取消")) }
            GlassDialogButton(onConfirm, Modifier.weight(1f), colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr("删除", "删除")) }
        }
    }
}

@Composable
private fun ExportPresetDialog(
    show: Boolean,
    preset: SoftGlassPreset,
    onDismiss: () -> Unit,
    onJson: () -> Unit,
    onQr: () -> Unit,
) {
    WindowDialog(
        show = show,
        title = String.format(Locale.getDefault(), tr("export_preset_named", "导出 %s"), preset.displayName()),
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassDialogButton(onJson, Modifier.fillMaxWidth()) { Text(tr("JSON", "JSON")) }
            GlassDialogButton(onQr, Modifier.fillMaxWidth()) { Text(tr("二维码", "二维码")) }
            GlassDialogButton(onDismiss, Modifier.fillMaxWidth()) { Text(tr("取消", "取消")) }
        }
    }
}

@Composable
private fun QrShareDialog(preset: SoftGlassPreset, onDismiss: () -> Unit, onSave: () -> Unit, onShare: () -> Unit) {
    val bitmap = remember(preset) { createPresetQrCode(SoftGlassPresetCodec.encode(preset)) }
    AppMochiSheet(show = true, onDismissRequest = onDismiss) {
        AppMochiSheetHeader(
            title = preset.displayName(),
            onClose = onDismiss,
            onConfirm = onSave,
            confirmLabel = tr("保存", "保存"),
        )
        AppMochiSheetContent(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .clip(SmoothRoundedCornerShape(24.dp, smoothing = 0.6f))
                    .background(ComposeColor.White)
                    .padding(16.dp),
            ) {
                Image(bitmap = bitmap.asImageBitmap(), contentDescription = tr("预设二维码", "预设二维码"), modifier = Modifier.size(240.dp))
            }
            GlassDialogButton(onShare, Modifier.fillMaxWidth()) { Text(tr("share_qr", "分享二维码")) }
        }
    }
}
