// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

private const val TAG = "HyperBackport"
private const val SYSTEM_UI = "com.android.systemui"
private const val PLUGIN = "miui.systemui.plugin"

internal object HookModuleLogger {
    fun log(module: XposedModule, level: Int, tag: String, message: String, error: Throwable? = null) {
        if (error == null) module.log(level, tag, message) else module.log(level, tag, message, error)
    }
}

class HyperSystemUiModule : XposedModule() {
    private val others by lazy { OthersHooks(this, TAG) }
    private val signals by lazy { StatusBarHooks(this, ::hookDeoptimized, TAG) }
    private val discovering = ThreadLocal<Boolean>()
    private var discoveryInstalled = false

    private val os4100ScreenRecorderIslandHook by lazy { Os4100ScreenRecorderIslandHook(this, TAG) }
    private val os4100MultiAppVolumeHook by lazy { Os4100MultiAppVolumeHook(this, TAG) }

    internal fun hookDeoptimized(member: java.lang.reflect.Executable) = runCatching {
        deoptimize(member)
    }.let { hook(member) }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        val name = param.packageName
        if (!OsCompatibility.areHooksAllowed() || name == "com.miui.screenrecorder") return
        val loader = param.defaultClassLoader
        runCatching {
            val prefs = getRemotePreferences(REMOTE_PREFERENCE_GROUP)
            when (name) {
                "com.android.settings" -> others.installSettings(loader, prefs)
                "com.miui.misound" -> others.installLegacyVolumeEntryHook(loader, prefs)
                "com.miui.securitycenter" -> if (
                    Application.getProcessName() == "com.miui.securitycenter:ui" &&
                    RequiredVersion.SIDEBAR.matchesApk(param.applicationInfo)
                ) {
                    others.installSidebar(loader, prefs)
                }
                SYSTEM_UI, PLUGIN -> {
                    installDiscovery(prefs)
                    os4100ScreenRecorderIslandHook.installPluginHooks(loader, prefs)
                    os4100MultiAppVolumeHook.installKnown(loader, prefs)
                    if (name == SYSTEM_UI) {
                        os4100ScreenRecorderIslandHook.installSystemUiHooks(loader, prefs)
                        signals.installStackedMobileSignalHooks(loader, prefs)
                    }
                }
            }
        }.onFailure { log(Log.ERROR, TAG, "Hook initialization failed in $name", it) }
    }

    @Synchronized
    private fun installDiscovery(prefs: SharedPreferences) {
        if (discoveryInstalled) return
        // Resolve delegates before loadClass can re-enter their initialization.
        val recorder = os4100ScreenRecorderIslandHook
        val volume = os4100MultiAppVolumeHook
        discoveryInstalled = true
        ClassLoader::class.java.declaredMethods.filter {
            it.name == "loadClass" && (it.parameterTypes.contentEquals(arrayOf(String::class.java)) ||
                it.parameterTypes.contentEquals(arrayOf(String::class.java, Boolean::class.javaPrimitiveType)))
        }.forEach { method ->
            runCatching {
                method.isAccessible = true
                hook(method).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("hyperbackport:plugin-discovery-${method.parameterCount}")
                    .intercept { chain ->
                        val loaded = chain.proceed() as? Class<*> ?: return@intercept null
                        if (discovering.get() != true) {
                            discovering.set(true)
                            try {
                                recorder.onPluginClassLoaded(loaded, prefs)
                                volume.onPluginClassLoaded(loaded, prefs)
                            } finally {
                                discovering.remove()
                            }
                        }
                        loaded
                    }
            }.onFailure { log(Log.WARN, TAG, "Plugin discovery unavailable", it) }
        }
    }
}
