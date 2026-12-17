// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager

internal data class AppVersion(val name: String, val code: Long) {
    override fun toString() = "$name ($code)"
}

internal data class VersionIssue(val required: RequiredVersion, val installed: AppVersion?)

private fun PackageInfo.version() = versionName?.let { AppVersion(it, longVersionCode) }

internal enum class RequiredVersion(val scope: ScopeApplication, val version: AppVersion) {
    RECORDER(ScopeApplication.SCREEN_RECORDER, AppVersion("4.16.3.9.1", 41603091L)),
    SIDEBAR(ScopeApplication.SECURITY_CENTER, AppVersion("14.2.1-261211.0.1", 40001421L));

    fun installed(pm: PackageManager): AppVersion? = runCatching {
        pm.getPackageInfo(scope.packageName, 0).version()
    }.getOrNull()

    // PackageLoaded runs before currentApplication is available. Check the actual
    // host APK, including the metadata fallback path, even if remote prefs are stale.
    fun matchesApk(info: ApplicationInfo): Boolean {
        if (info.packageName != scope.packageName) return false
        return runCatching {
            val type = Class.forName("android.app.ActivityThread")
            val thread = type.getMethod("currentActivityThread").invoke(null)
            val context = type.getMethod("getSystemContext").invoke(thread) as Context
            val archive = context.packageManager.getPackageArchiveInfo(info.sourceDir, 0)
            archive?.packageName == scope.packageName && archive.version() == version
        }.getOrDefault(false)
    }
}

// Validate newly enabled switches and revalidate both on restore or resume.
// Slider updates must not make package-manager calls.
internal fun BackportSettings.checkVersions(
    previous: BackportSettings?,
    lookup: (RequiredVersion) -> AppVersion?,
    onMismatch: (VersionIssue) -> Unit,
): BackportSettings {
    fun supported(target: RequiredVersion): Boolean {
        val actual = lookup(target)
        if (actual == target.version) return true
        onMismatch(VersionIssue(target, actual))
        return false
    }
    val blockRecorder = recorder && previous?.recorder != true && !supported(RequiredVersion.RECORDER)
    val blockSidebar = glass.enabled && previous?.glass?.enabled != true && !supported(RequiredVersion.SIDEBAR)
    if (!blockRecorder && !blockSidebar) return this
    return copy(
        recorder = recorder && !blockRecorder,
        glass = if (blockSidebar) glass.copy(enabled = false) else glass,
    )
}
