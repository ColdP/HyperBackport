// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream
import java.util.UUID

class PresetFileProvider : FileProvider()

internal fun writePresetFile(stream: OutputStream, payload: String, image: Boolean) {
    if (!image) {
        stream.write(payload.toByteArray(Charsets.UTF_8))
        return
    }
    val bitmap = createPresetQrCode(payload)
    try {
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
    } finally {
        bitmap.recycle()
    }
}

internal fun presetShareIntent(context: Context, payload: String, image: Boolean): Intent {
    val dir = File(context.cacheDir, "shared-presets")
    check(dir.isDirectory || dir.mkdirs())
    val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
    dir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
    val extension = if (image) ".png" else ".json"
    val file = File(dir, "HyperBackport-glass-" + UUID.randomUUID() + extension)
    file.outputStream().use { writePresetFile(it, payload, image) }
    val uri = FileProvider.getUriForFile(context, BuildConfig.APPLICATION_ID + ".presets", file)
    return Intent(Intent.ACTION_SEND).apply {
        type = if (image) "image/png" else "application/json"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newUri(context.contentResolver, file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
