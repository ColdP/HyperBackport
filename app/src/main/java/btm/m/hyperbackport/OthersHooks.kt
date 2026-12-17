// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.SharedPreferences
import android.util.Log
import android.widget.ImageView
import io.github.libxposed.api.XposedInterface.ExceptionMode

internal class OthersHooks(private val module: HyperSystemUiModule, private val logTag: String) {
    private val sidebar by lazy { SidebarHooks(module, module::hookDeoptimized, logTag) }
    private val signals by lazy { Os4100StackedSignalSettingsHook(module, logTag) }

    fun installSidebar(loader: ClassLoader, prefs: SharedPreferences) = sidebar.install(loader, prefs)
    fun installSettings(loader: ClassLoader, prefs: SharedPreferences) = signals.install(loader, prefs)

    fun installLegacyVolumeEntryHook(loader: ClassLoader, prefs: SharedPreferences) {
        runCatching {
            val controller = loader.loadClass("com.miui.misound.playervolume.a")
            if (controller.declaredFields.none {
                    it.type.name == "com.miui.misound.playervolume.MediaVolumePageView"
                }
            ) return
            // MiSound moved showFloatButtonView from z() to A() between these builds.
            // Match the adjacent ImageView helper too, since z() now opens the full panel.
            val (showName, callerName) = when {
                controller.declaredMethods.any { it.name == "B" && it.parameterTypes.contentEquals(arrayOf(ImageView::class.java)) } ->
                    "A" to "C" // 261013
                controller.declaredMethods.any { it.name == "A" && it.parameterTypes.contentEquals(arrayOf(ImageView::class.java)) } ->
                    "z" to "B" // 260903
                else -> return
            }
            val show = controller.getDeclaredMethod(showName)
            val caller = controller.getDeclaredMethod(callerName)
            if (show.returnType != Void.TYPE || caller.returnType != Void.TYPE) return
            module.hookDeoptimized(show)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("hyperbackport:misound-volume-entry")
                .intercept { chain ->
                    if (prefs.getBoolean(KEY_OS4100_MULTI_APP_VOLUME_OPT, false) &&
                        prefs.getBoolean(KEY_OS4100_HIDE_VOLUME_ENTRY, true)
                    ) null else chain.proceed()
                }
            module.deoptimize(caller)
        }.onFailure { error ->
            HookModuleLogger.log(module, Log.WARN, logTag, "MiSound volume entry hook unavailable", error)
        }
    }
}
