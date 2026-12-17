// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

class ScreenRecorderModule : XposedModule() {
    override fun onPackageLoaded(param: PackageLoadedParam) {
        if (!OsCompatibility.areHooksAllowed() || !RequiredVersion.RECORDER.matchesApk(param.applicationInfo)) return
        val prefs = getRemotePreferences(REMOTE_PREFERENCE_GROUP)
        installRecorderIslandSupport(param.defaultClassLoader, prefs)
    }
    private fun installRecorderIslandSupport(loader: ClassLoader, prefs: SharedPreferences) {
        // MIUIScreenRecorder 4.16.3.9.1: IslandCompat.b combines the ROM, SystemUI and
        // notification checks. Only d(Context) reads the missing SystemUI capability.
        val installed = runCatching {
            val compat = loader.loadClass("c0.a")
            val ready = compat.getDeclaredMethod("b", Context::class.java)
            val support = compat.getDeclaredMethod("d", Context::class.java)
            if (ready.returnType != Boolean::class.javaPrimitiveType ||
                support.returnType != Boolean::class.javaPrimitiveType ||
                !java.lang.reflect.Modifier.isStatic(support.modifiers) ||
                !java.lang.reflect.Modifier.isPrivate(support.modifiers)
            ) return@runCatching false
            hook(support)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("screen-recorder:island-system-ui-support")
                .intercept { chain ->
                    val context = chain.getArg(0) as? Context
                    if (context != null && prefs.getBoolean(KEY_OS4100_SCREEN_RECORDER_ISLAND, false)) {
                        true
                    } else chain.proceed()
                }
            runCatching { deoptimize(ready) }
            true
        }.getOrDefault(false)
        if (!installed) installSystemUiIslandMetaDataHook(prefs)
    }

    private fun installSystemUiIslandMetaDataHook(prefs: SharedPreferences) {
        val pmClass = runCatching {
            Class.forName("android.app.ApplicationPackageManager")
        }.getOrNull() ?: return

        fun augmentIfSystemUi(info: Any?, packageName: Any?): Any? {
            if (info !is ApplicationInfo || packageName != SYSTEM_UI_PACKAGE) return info
            if (!prefs.getBoolean(KEY_OS4100_SCREEN_RECORDER_ISLAND, false)) return info
            val meta = Bundle(info.metaData ?: Bundle())
            meta.putInt(Os4100ScreenRecorderIslandHook.META_SUPPORT_SCREEN_RECORDER_ISLAND, 1)
            info.metaData = meta
            return info
        }

        runCatching {
            val getAppInfoInt = pmClass.getDeclaredMethod(
                "getApplicationInfo",
                String::class.java,
                Int::class.javaPrimitiveType,
            )
            hook(getAppInfoInt)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("screen-recorder:os4100-island-meta-int")
                .intercept { chain ->
                    val flags = (chain.getArg(1) as? Int) ?: 0
                    val result = chain.proceed()
                    if ((flags and PackageManager.GET_META_DATA) != 0) {
                        augmentIfSystemUi(result, chain.getArg(0))
                    } else {
                        result
                    }
                }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val getAppInfoFlags = pmClass.getDeclaredMethod(
                    "getApplicationInfo",
                    String::class.java,
                    PackageManager.ApplicationInfoFlags::class.java,
                )
                hook(getAppInfoFlags)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("screen-recorder:os4100-island-meta-flags")
                    .intercept { chain ->
                        val flags = (chain.getArg(1) as? PackageManager.ApplicationInfoFlags)?.value ?: 0L
                        val result = chain.proceed()
                        if ((flags and PackageManager.GET_META_DATA.toLong()) != 0L) {
                            augmentIfSystemUi(result, chain.getArg(0))
                        } else {
                            result
                        }
                    }
            }
            runCatching {
                val getAppInfoAsUserFlags = pmClass.getDeclaredMethod(
                    "getApplicationInfoAsUser",
                    String::class.java,
                    PackageManager.ApplicationInfoFlags::class.java,
                    Int::class.javaPrimitiveType,
                )
                hook(getAppInfoAsUserFlags)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("screen-recorder:os4100-island-meta-asuser-flags")
                    .intercept { chain ->
                        val flags = (chain.getArg(1) as? PackageManager.ApplicationInfoFlags)?.value ?: 0L
                        val result = chain.proceed()
                        if ((flags and PackageManager.GET_META_DATA.toLong()) != 0L) {
                            augmentIfSystemUi(result, chain.getArg(0))
                        } else {
                            result
                        }
                    }
            }
        }
        runCatching {
            val getAppInfoAsUserInt = pmClass.getDeclaredMethod(
                "getApplicationInfoAsUser",
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )
            hook(getAppInfoAsUserInt)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("screen-recorder:os4100-island-meta-asuser-int")
                .intercept { chain ->
                    val flags = (chain.getArg(1) as? Int) ?: 0
                    val result = chain.proceed()
                    if ((flags and PackageManager.GET_META_DATA) != 0) {
                        augmentIfSystemUi(result, chain.getArg(0))
                    } else {
                        result
                    }
                }
        }
    }

    companion object {
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    }
}
