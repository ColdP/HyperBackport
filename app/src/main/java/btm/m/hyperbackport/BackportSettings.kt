// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.Executors

internal const val REMOTE_PREFERENCE_GROUP = "hyper_system_ui_hook"
internal const val KEY_STACKED_MOBILE_SIGNAL_ENABLED = "stacked_mobile_signal_enabled"
internal const val KEY_OS4100_SCREEN_RECORDER_ISLAND = "os4100_screen_recorder_island_v1"
internal const val KEY_OS4100_MULTI_APP_VOLUME_OPT = "os4100_multi_app_volume_opt_v1"
internal const val KEY_OS4100_HIDE_VOLUME_ENTRY = "os4100_hide_volume_entry_v1"

internal const val SIDEBAR_PREFIX = "sidebar_glass_v1_"
internal const val KEY_SIDEBAR_TOOLBOX_GLASS = "sidebar_toolbox_glass_v1_enabled"
private const val RADIUS = SIDEBAR_PREFIX + "refraction_blur"

internal fun isSystemStackedSignalSelected(p: SharedPreferences) =
    p.getBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, false)

internal data class BackportSettings(
    val volume: Boolean = false,
    val hideEntry: Boolean = true,
    val stacked: Boolean = false,
    val recorder: Boolean = false,
    val glassSource: SidebarGlassSource = SidebarGlassSource.CUSTOM,
    val glass: SoftGlassSettings = SoftGlassSettings().resetParameters(),
    val hideMobileActivity: Boolean = false,
)

private val SoftGlassParameter.storageKey get() =
    SIDEBAR_PREFIX + if (key == "edge_feather") "edge_feather_inverse" else key

internal fun readSettings(p: SharedPreferences, fallback: SharedPreferences = p): BackportSettings {
    fun source(key: String) = if (p.contains(key)) p else fallback
    fun flag(key: String, default: Boolean = false) = source(key).getBoolean(key, default)
    return BackportSettings(
        volume = flag(KEY_OS4100_MULTI_APP_VOLUME_OPT),
        hideEntry = flag(KEY_OS4100_HIDE_VOLUME_ENTRY, true),
        hideMobileActivity = p.hideMobileActivity(fallback),
        stacked = flag(KEY_STACKED_MOBILE_SIGNAL_ENABLED),
        recorder = flag(KEY_OS4100_SCREEN_RECORDER_ISLAND),
        glassSource = SidebarGlassSource.read(p, fallback),
        glass = SoftGlassSettings(
            enabled = flag(KEY_SIDEBAR_TOOLBOX_GLASS),
            refractionBlur = source(RADIUS).getInt(RADIUS, 100),
            adjustments = softGlassParameters.associate {
                it.key to source(it.storageKey).getInt(it.storageKey, if (it.key == "darker") -100 else 0)
            },
        ).normalized(),
    )
}

private fun BackportSettings.writeTo(prefs: SharedPreferences) = prefs.edit().apply {
    putBoolean(KEY_OS4100_MULTI_APP_VOLUME_OPT, volume)
    putBoolean(KEY_OS4100_HIDE_VOLUME_ENTRY, hideEntry)
    writeMobileActivity(hideMobileActivity)
    putBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, stacked)
    putBoolean(KEY_OS4100_SCREEN_RECORDER_ISLAND, recorder)
    putBoolean(KEY_SIDEBAR_TOOLBOX_GLASS, glass.enabled)
    glassSource.writeTo(this)
    putInt(RADIUS, glass.refractionBlur)
    softGlassParameters.forEach { putInt(it.storageKey, glass.adjustments.getValue(it.key)) }
}

class HookApplication : Application(), XposedServiceHelper.OnServiceListener {
    private val local by lazy { getSharedPreferences(REMOTE_PREFERENCE_GROUP, MODE_PRIVATE) }
    private val publisher = Executors.newSingleThreadExecutor()
    private val sfg by lazy { sfgClient(this) }
    internal var versionIssues by mutableStateOf(emptyList<VersionIssue>())
        private set

    private var service: XposedService? = null
    internal var settings by mutableStateOf(BackportSettings())
        private set
    internal var connected by mutableStateOf(false)
        private set

    override fun onCreate() {
        super.onCreate()
        settings = readSettings(local)
        XposedServiceHelper.registerListener(this)
    }

    override fun onServiceBind(service: XposedService) {
        mainExecutor.execute {
            this.service = service
            publisher.execute {
                runCatching { service.getRemotePreferences(REMOTE_PREFERENCE_GROUP) }
                    .onSuccess { remote ->
                        mainExecutor.execute {
                            if (this.service === service) applySettings(readSettings(local, remote), Change.RESTORE)
                        }
                    }.onFailure { Log.w("HyperBackport", "Remote preferences unavailable", it) }
            }
        }
    }

    override fun onServiceDied(service: XposedService) {
        mainExecutor.execute {
            if (this.service === service) {
                this.service = null
                connected = false
            }
        }
    }

    internal fun dismissVersionIssues() {
        versionIssues = emptyList()
    }

    private enum class Change { EDIT, RESTORE, RESUME }

    internal fun checkTargets() = applySettings(settings, Change.RESUME)

    internal fun update(requested: BackportSettings) = applySettings(requested, Change.EDIT)

    private fun applySettings(requested: BackportSettings, change: Change) {
        val issues = mutableListOf<VersionIssue>()
        val value = requested.checkVersions(
            previous = if (change == Change.EDIT) settings else null,
            lookup = { it.installed(packageManager) },
            onMismatch = { issues.add(it) },
        )
        if (issues.isNotEmpty()) versionIssues = issues
        if (value.usesSfg && (!settings.usesSfg || change == Change.RESUME)) sfg.probeAsync()
        if (!value.usesSfg && settings.usesSfg) sfg.stop()
        // Avoid filling missing local keys before the framework supplies their fallback.
        if (value == settings && change != Change.RESTORE) return
        settings = value
        value.writeTo(local).apply()
        val bound = service ?: return
        publisher.execute {
            val ok = runCatching { value.writeTo(bound.getRemotePreferences(REMOTE_PREFERENCE_GROUP)).commit() }
                .onFailure { Log.w("HyperBackport", "Remote sync failed", it) }.getOrDefault(false)
            mainExecutor.execute { if (service === bound) connected = ok }
        }
    }
}
