// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.hyperbackport

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.util.WeakHashMap
import btm.m.hyperbackport.HyperLightSoftGlassClient.Scene
import btm.m.hyperbackport.HyperLightSoftGlassClient.Tint
import android.os.Handler
import android.os.Looper

/** SecurityCenter :ui surfaces. No App Vault, icon, or child-content hooks. */
internal class SidebarHooks(
    private val module: XposedModule,
    private val hookDeoptimized: (Executable) -> HookBuilder,
    private val logTag: String,
) {
    private lateinit var targets: SidebarTargets
    private var installed = false
    private var dockType: Class<*>? = null

    private class Surface(var scene: Scene) {
        var recipe: FloatArray? = null
        var radii: Pair<Int, Int>? = null
        var background: Int? = null
        val cache = SoftGlassRecipeCache()
        val output = FloatArray(42)
    }

    private val main = Handler(Looper.getMainLooper())
    private val surfaces = WeakHashMap<View, Surface>()
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    @Volatile private var settings = BackportSettings()
    private var client: HyperLightSoftGlassClient? = null
    private var started = false

    private val reload = Runnable {
        settings = readSettings(preferences)
        syncClient()
        refresh()
    }
    private lateinit var preferences: SharedPreferences

    fun install(loader: ClassLoader, preferences: SharedPreferences) {
        if (installed) return
        this.preferences = preferences
        settings = readSettings(preferences)
        if (!settings.glass.enabled) return
        installed = true
        listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(SIDEBAR_PREFIX) || key == KEY_SIDEBAR_TOOLBOX_GLASS) {
                main.removeCallbacks(reload)
                main.post(reload)
            }
        }.also(preferences::registerOnSharedPreferenceChangeListener)
        runCatching {
            // Return-type discovery follows the reference and avoids hardcoding p0.
            dockType = loader.loadClass("com.miui.gamebooster.windowmanager.newbox.TurboLayout")
                .getDeclaredMethod("getDockLayout").returnType
        }.onFailure { log("Could not resolve sidebar DockLayout", it) }
        targets = runCatching { SidebarTargets.resolve(loader) }.getOrElse {
            log("Could not identify sidebar card targets", it)
            return
        }
        // PackageLoaded precedes Application creation. Start once the main loop
        // has finished binding the app, even if no toolbox has been opened yet.
        main.post { syncClient() }
        installOpticalHooks()

        // These adapters own the exact material roots, including plain FrameLayouts.
        // Avoid hooking the shared blur helper on unrelated surfaces such as toasts.
        installToolCard(loader, targets.video, targets.videoMaterialMethod, "b") // VideoBoxViewAdapter
        installToolCard(loader, targets.conversation, targets.conversationMaterialMethod, "d") // ConversationViewAdapter
        // GameTurboMainView.o() applies the background and outline to the receiver itself.
        installToolCard(loader, targets.gameMainView, "o")
        installAllAppsMaterial(loader)
        installToolboxSidebarGlass(loader)
    }

    private fun installAllAppsMaterial(loader: ClassLoader) {
        runCatching {
            val helper = loader.loadClass(targets.allAppsMaterialHelper)
            val method = if (targets.allAppsMaterialHasDockMode) {
                helper.getDeclaredMethod("c", ViewGroup::class.java, Context::class.java, Boolean::class.javaPrimitiveType)
            } else {
                helper.getDeclaredMethod("c", ViewGroup::class.java, Context::class.java)
            }
            val glassEnabled = if (targets.allAppsMaterialHasDockMode) {
                loader.loadClass("${targets.material}.g").getDeclaredMethod(targets.materialGlassCheck, Context::class.java)
            } else null
            hookDeoptimized(method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("sidebar:all-apps-material").intercept { chain ->
                    val view = chain.getArg(0) as? View
                    if (view != null) track(view, Scene.SIDEBAR)
                    val context = chain.getArg(1) as? Context
                    val result = if (
                        targets.allAppsMaterialHasDockMode &&
                        settings.glass.enabled &&
                        chain.getArg(2) == false &&
                        context != null &&
                        glassEnabled?.invoke(null, context) == true
                    ) {
                        chain.proceed(arrayOf(chain.getArg(0), chain.getArg(1), true))
                    } else {
                        chain.proceed()
                    }
                    result
                }
        }.onFailure { log("Could not install sidebar all-apps material", it) }
    }

    private fun installToolboxSidebarGlass(loader: ClassLoader) {
        val finalBgName = targets.turboFinalBackgroundMethod ?: return
        val applyGlassName = targets.turboApplyGlassMethod ?: return
        val applyShadowName = targets.turboApplyShadowMethod ?: return
        runCatching {
            val turbo = loader.loadClass("com.miui.gamebooster.windowmanager.newbox.TurboLayout")
            val finalBg = turbo.getDeclaredMethod(finalBgName)
            val getDock = turbo.getDeclaredMethod("getDockLayout")
            val getDockWindowType = turbo.getDeclaredMethod("getDockWindowType")
            val isGeneralDock = getDockWindowType.returnType.getDeclaredMethod("f")
            val applyGlass = turbo.getDeclaredMethod(applyGlassName).apply { isAccessible = true }
            val applyShadow = turbo.getDeclaredMethod(applyShadowName).apply { isAccessible = true }
            val glassEnabled = loader.loadClass("${targets.material}.g")
                .getDeclaredMethod(targets.materialGlassCheck, Context::class.java)
            val clearBlend = View::class.java.getMethod("clearMiBackgroundBlendColor")
            hookDeoptimized(finalBg).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("sidebar:toolbox-dock-glass").intercept { chain ->
                    val result = chain.proceed()
                    if (settings.glass.enabled) {
                        runCatching {
                            val owner = chain.thisObject ?: return@runCatching
                            val dock = getDock.invoke(owner) as? View ?: return@runCatching
                            val dockWindowType = getDockWindowType.invoke(owner) ?: return@runCatching
                            if (isGeneralDock.invoke(dockWindowType) == false &&
                                glassEnabled.invoke(null, dock.context) == true
                            ) {
                                track(dock, Scene.SIDEBAR)
                                runCatching { clearBlend.invoke(dock) }
                                applyGlass.invoke(owner)
                                applyShadow.invoke(owner)
                            }
                        }.onFailure { log("Could not restore soft glass on toolbox sidebar", it) }
                    }
                    result
                }
        }.onFailure { log("Could not install toolbox sidebar glass hook", it) }
    }

    private fun syncClient(context: Context? = null) {
        val needed = settings.usesSfg
        if (needed == started) return
        if (needed && client == null) {
            val app = context?.applicationContext ?: runCatching {
                Class.forName("android.app.ActivityThread").getMethod("currentApplication")
                    .invoke(null) as? Context
            }.getOrNull() ?: return // track() retries with the real View context.
            client = sfgClient(app) { if (started) refresh() }
        }
        val api = client ?: return
        started = needed
        if (needed) api.start() else api.stop()
    }

    private fun track(view: View, scene: Scene): Surface {
        val state = surfaces.getOrPut(view) { Surface(scene) }
        state.scene = scene
        if (settings.glass.enabled) {
            if (view.getTag(HyperLightSoftGlassClient.VIEW_TAG_EXTERNAL_MANAGED) != true) {
                HyperLightSoftGlassClient.markExternalManaged(view)
            }
            if (settings.usesSfg && !started) syncClient(view.context)
        }
        return state
    }

    // Only the Dock and the adapter-owned card roots are eligible, even for plain FrameLayouts.
    private fun surface(view: View): Surface? {
        if (Looper.myLooper() != Looper.getMainLooper() || !settings.glass.enabled) return null
        val scene = surfaces[view]?.scene ?: if (dockType?.isInstance(view) == true) Scene.SIDEBAR else return null
        return track(view, scene)
    }

    private fun refresh() {
        // Replay the original inputs through the same hooks. Never use an already tuned recipe as a base.
        surfaces.entries.map { it.key to it.value }.forEach { (view, state) ->
            if (!settings.glass.enabled) view.setTag(HyperLightSoftGlassClient.VIEW_TAG_EXTERNAL_MANAGED, null)
            if (!view.isAttachedToWindow) return@forEach
            runCatching {
                state.background?.let { backgroundMethod.invoke(view, it) }
                state.radii?.let { radiusMethod.invoke(view, it.first, it.second) }
                state.recipe?.let { glassMethod.invoke(view, it) }
            }.onFailure { log("Could not refresh sidebar material", it) }
        }
    }

    private val glassMethod by lazy { View::class.java.getMethod("setMiGlass", FloatArray::class.java) }
    private val radiusMethod by lazy {
        View::class.java.getMethod("setMiGlassBlurRadius", Integer.TYPE, Integer.TYPE)
    }
    private val backgroundMethod by lazy {
        View::class.java.getMethod("setMiBackgroundBlurRadius", Integer.TYPE)
    }

    private fun installOpticalHooks() {
        runCatching {
            hookDeoptimized(glassMethod).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("sidebar:glass-parameters").intercept { chain ->
                    val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                    val target = surface(view) ?: return@intercept chain.proceed()
                    val input = chain.getArg(0) as? FloatArray
                    if (input == null || !hasSoftGlassRecipe(input)) {
                        target.recipe = null
                        return@intercept chain.proceed()
                    }
                    if (input !== target.output && target.recipe?.contentEquals(input) != true) {
                        target.recipe = input.copyOf()
                    }
                    // Keep the original recipe for a live switch back to Custom or SFG.
                    if (settings.glassSource == SidebarGlassSource.SYSTEM) return@intercept chain.proceed()
                    val base = target.recipe ?: return@intercept chain.proceed()
                    val tuned = if (settings.usesSfg) {
                        val api = client ?: return@intercept chain.proceed()
                        if (!api.snapshot.available || base.size != 42) return@intercept chain.proceed()
                        api.tuneInto(base, target.output, target.scene, Tint.NONE, 0f, false, true)
                        target.output
                    } else target.cache.tune(base, settings.glass)
                    chain.proceedWith(view, arrayOf(tuned))
                }
        }.onFailure { log("Sidebar glass unavailable", it) }
        runCatching {
            hookDeoptimized(radiusMethod).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("sidebar:glass-blur").intercept { chain ->
                    val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                    val target = surface(view) ?: return@intercept chain.proceed()
                    val small = chain.getArg(0) as Int
                    val big = chain.getArg(1) as Int
                    target.radii = small to big
                    if (settings.glassSource == SidebarGlassSource.SYSTEM) return@intercept chain.proceed()
                    if (settings.usesSfg) {
                        val r = client?.tuneGlassBlurRadius(small, big) ?: return@intercept chain.proceed()
                        chain.proceedWith(view, arrayOf(if (small == 0) 0 else r[0], if (big == 0) 0 else r[1]))
                    } else {
                        val pct = settings.glass.refractionBlur
                        chain.proceedWith(view, arrayOf(softGlassBlur(small, pct), softGlassBlur(big, pct)))
                    }
                }
        }.onFailure { log("Sidebar glass blur unavailable", it) }
        runCatching {
            hookDeoptimized(backgroundMethod).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("sidebar:background-blur").intercept { chain ->
                    val view = chain.thisObject as? View ?: return@intercept chain.proceed()
                    val target = surface(view) ?: return@intercept chain.proceed()
                    val radius = chain.getArg(0) as Int
                    target.background = radius
                    if (!settings.usesSfg) return@intercept chain.proceed()
                    chain.proceedWith(view, arrayOf(client?.tuneBackgroundBlurRadius(radius) ?: radius))
                }
        }.onFailure { log("Sidebar background blur unavailable", it) }
    }

    private fun installToolCard(loader: ClassLoader, name: String, methodName: String, fieldName: String? = null) {
        runCatching {
            val type = loader.loadClass(name)
            val field = fieldName?.let { type.getDeclaredField(it).apply { isAccessible = true } }
            val method = type.getDeclaredMethod(methodName)
            if (field == null) {
                check(ViewGroup::class.java.isAssignableFrom(type) && method.returnType == Void.TYPE)
            }
            hookDeoptimized(method).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("sidebar:tool-card:$name").intercept { chain ->
                    val scene = when (name) {
                        targets.gameMainView -> Scene.SIDEBAR_GAME
                        targets.video -> Scene.SIDEBAR_VIDEO
                        else -> Scene.SIDEBAR
                    }
                    fun trackCard() {
                        val view = (if (field == null) chain.thisObject else field.get(chain.thisObject)) as? View
                        if (view != null) track(view, scene)
                    }
                    runCatching { trackCard() }
                    val result = chain.proceed()
                    runCatching { trackCard() }.onFailure { log("Could not track sidebar card: $name", it) }
                    result
                }
        }.onFailure { log("Could not install sidebar card material: $name", it) }
    }

    private fun log(message: String, error: Throwable) =
        HookModuleLogger.log(module, android.util.Log.WARN, logTag, message, error)
}
