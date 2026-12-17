// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.util.LinkedHashMap
import java.util.WeakHashMap
import kotlin.math.roundToInt

private data class StackedMobileSubscription(
    val slot: Int,
    val dataSim: Boolean?,
    val dataConnected: Boolean?,
    val isDefault: Boolean?,
    val signalLevel: Int,
)

private class StackedMobilePresentation(
    val root: ViewGroup,
    var signal: ImageView,
    var subscriptionId: Int,
) {
    var attachListenerInstalled = false
    var refreshPending = false
    var mobileSignalContainer: ViewGroup? = null
    var mobileGroup: ViewGroup? = null
    var networkTypeView: TextView? = null
    var systemMobileType: ImageView? = null
    var savedSystemMobileTypeEndToStart: Int? = null
    var savedSystemMobileTypeTopToTop: Int? = null
    var savedSystemMobileTypeEndMargin: Int? = null
    var savedSystemMobileTypeTopMargin: Int? = null
    var signalColorSource: Any? = null
    var nativeTextColor: Int? = null
    var dualContainer: FrameLayout? = null
    var dualSignal: ImageView? = null
    var savedDualTranslationY: Float? = null
    var savedDualMargins: IntArray? = null
    var savedRootVisibility: Int? = null
    var rootHiddenByStacked = false
}

internal class StatusBarHooks(
    private val module: XposedModule,
    private val hookDeoptimized: (Executable) -> HookBuilder,
    private val logTag: String,
) {
    // Main-thread only. Restore the last visibility requested by SystemUI, even if
    // connectivity changed while the arrows were hidden.
    private val mobileArrows = WeakHashMap<ImageView, Int>()
    private var arrowId = View.NO_ID
    private var hideArrows = false
    private var applyingArrow: ImageView? = null

    private fun registerMobileArrow(root: ViewGroup) {
        val arrow = findViewByEntryName(root, "mobile_left_mobile_inout") as? ImageView ?: return
        arrowId = arrow.id
        if (mobileArrows.putIfAbsent(arrow, arrow.visibility) == null && hideArrows) {
            applyArrowVisibility(arrow, View.GONE)
        }
    }

    private fun applyArrowVisibility(arrow: ImageView, visibility: Int) {
        if (arrow.visibility == visibility) return
        applyingArrow = arrow
        try {
            arrow.visibility = visibility
        } finally {
            applyingArrow = null
        }
    }

    fun installStackedMobileSignalHooks(classLoader: ClassLoader, preferences: SharedPreferences) {
        if (!stackedMobileSignalHookInstalled) {
            module.hook(View::class.java.getMethod("setVisibility", Int::class.javaPrimitiveType))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("hyperbackport:secondary-mobile-visibility")
                .intercept { chain ->
                    val view = chain.thisObject
                    if (view is ImageView && view.id == arrowId && arrowId != View.NO_ID &&
                        Looper.myLooper() == Looper.getMainLooper() && view !== applyingArrow &&
                        mobileArrows.containsKey(view)
                    ) {
                        mobileArrows[view] = chain.getArg(0) as Int
                        if (hideArrows) chain.proceedWith(view, arrayOf(View.GONE)) else chain.proceed()
                    } else if (view is ViewGroup && chain.getArg(0) != View.GONE && isStackedSecondaryMobileRoot(view)) {
                        chain.proceedWith(view, arrayOf(View.GONE))
                    } else chain.proceed()
                }
            installStackedMobileSignalHook(classLoader, preferences)
            stackedMobileSignalHookInstalled = true
        }
    }

    private fun readInstanceField(instance: Any, name: String): Any? {
        var type: Class<*>? = instance.javaClass
        while (type != null) {
            val field = runCatching { type.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.get(instance)
                }.getOrNull()
            }
            type = type.superclass
        }
        return null
    }
    private fun readInheritedField(target: Any?, name: String): Any? {
        var type = target?.javaClass
        while (type != null) {
            val value = runCatching {
                type.getDeclaredField(name).apply { isAccessible = true }.get(target)
            }.getOrNull()
            if (value != null) return value
            type = type.superclass
        }
        return null
    }
    private fun installStackedMobileSignalHook(
        classLoader: ClassLoader,
        preferences: SharedPreferences,
    ) {
        stackedMobilePreferences = preferences
        hideArrows = preferences.hideMobileActivity()
        val enabled = { preferences.getBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, false) }
        if (!stackedMobilePreferenceListenerRegistered) {
            val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || key == KEY_HIDE_MOBILE_ACTIVITY) {
                    Handler(Looper.getMainLooper()).post {
                        hideArrows = preferences.hideMobileActivity()
                        mobileArrows.toMap().forEach { (arrow, requested) ->
                            applyArrowVisibility(arrow, if (hideArrows) View.GONE else requested)
                        }
                    }
                }
                if (key == null || key == KEY_STACKED_MOBILE_SIGNAL_ENABLED) refreshStackedMobilePresentations(enabled)
            }
            preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
            stackedMobilePreferenceChangeListener = preferenceListener
            stackedMobilePreferenceListenerRegistered = true
        }
        val presentationRequired = enabled
        var hookCount = 0

        runCatching {
            val controllerClass = classLoader.loadClass(
                "com.android.systemui.statusbar.connectivity.MobileSignalController",
            )
            val notifyListeners = controllerClass.methods.firstOrNull { method ->
                method.name == "notifyListeners" && method.parameterCount == 1
            } ?: error("MobileSignalController.notifyListeners was not found")
            module.hook(notifyListeners)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-controller")
                .intercept { chain ->
                    val result = chain.proceed()
                    val controller = chain.thisObject ?: return@intercept result
                    updateStackedMobileSubscription(controller)
                    refreshStackedMobilePresentations(enabled)
                    result
                }
            hookCount++

            val updateConnectivity = controllerClass.methods.firstOrNull { method ->
                method.name == "updateConnectivity" && method.parameterCount == 2
            } ?: error("MobileSignalController.updateConnectivity was not found")
            module.hook(updateConnectivity)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-connectivity")
                .intercept { chain ->
                    val result = chain.proceed()
                    val controller = chain.thisObject ?: return@intercept result
                    updateStackedMobileSubscription(controller)
                    refreshStackedMobilePresentations(enabled)
                    result
                }
            hookCount++
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.WARN, logTag, "Stacked mobile controller hook unavailable", error)
        }

        runCatching {
            val networkControllerClass = classLoader.loadClass(
                "com.android.systemui.statusbar.connectivity.NetworkControllerImpl",
            )
            val subscriptionsChanged = networkControllerClass.methods.firstOrNull { method ->
                method.name == "setCurrentSubscriptionsLocked" && method.parameterCount == 1
            } ?: error("NetworkControllerImpl.setCurrentSubscriptionsLocked was not found")
            module.hook(subscriptionsChanged)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-subscriptions")
                .intercept { chain ->
                    val result = chain.proceed()
                    synchronized(stackedMobileSignalLock) {
                        stackedMobileNetworkController = chain.thisObject
                    }
                    updateStackedMobileSubscriptions(chain.getArg(0) as? List<*>)
                    refreshStackedMobilePresentations(enabled)
                    result
                }
            hookCount++
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.WARN, logTag, "Stacked mobile subscription hook unavailable", error)
        }

        runCatching {
            val binderClass = loadFirstClass(classLoader, MOBILE_ICON_BINDER_CLASSES)
            val bindMethod = binderClass.methods.firstOrNull { method ->
                method.name == "bind" && method.parameterCount > 0 &&
                    ViewGroup::class.java.isAssignableFrom(method.parameterTypes[0])
            } ?: error("MiuiMobileIconBinder.bind was not found")
            module.hook(bindMethod)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-bind")
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.getArg(0) as? ViewGroup)?.let { root ->
                        registerMobileArrow(root)
                        if (presentationRequired()) {
                            registerStackedMobilePresentation(root, enabled)
                            synchronized(stackedMobileSignalLock) {
                                stackedMobilePresentations[root]?.signalColorSource =
                                    readInheritedField(result, "\$tintLightColorFlow")
                            }
                            refreshStackedMobilePresentations(enabled)
                        }
                    }
                    result
                }
            hookCount++
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.WARN, logTag, "Stacked mobile binder hook unavailable", error)
        }

        runCatching {
            val mobileViewClass = loadFirstClass(classLoader, MODERN_MOBILE_VIEW_CLASSES)
            val constructMethod = mobileViewClass.methods.firstOrNull { method ->
                method.name == "constructAndBind"
            } ?: error("ModernStatusBarMobileView.constructAndBind was not found")
            module.hook(constructMethod)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-construct")
                .intercept { chain ->
                    val result = chain.proceed()
                    (result as? ViewGroup)?.let { root ->
                        registerMobileArrow(root)
                        if (presentationRequired()) {
                            registerStackedMobilePresentation(root, enabled)
                            refreshStackedMobilePresentations(enabled)
                        }
                    }
                    result
                }
            hookCount++

            // StatusIconContainer lays out StatusIconDisplayable children from
            // isIconVisible(), not from View.visibility.  Hiding the secondary root alone
            // therefore leaves its measured width in the status-bar spacing calculation.
            val isIconVisibleMethod = mobileViewClass.methods.firstOrNull { method ->
                method.name == "isIconVisible" && method.parameterCount == 0 &&
                    method.returnType == Boolean::class.javaPrimitiveType
            } ?: error("ModernStatusBarMobileView.isIconVisible was not found")
            module.hook(isIconVisibleMethod)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-icon-visible")
                .intercept { chain ->
                    val view = chain.thisObject as? ViewGroup
                    if (view != null && shouldSuppressStackedMobileIcon(view)) {
                        false
                    } else {
                        chain.proceed()
                    }
                }
            hookCount++
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.DEBUG, logTag, "Stacked mobile construction hook unavailable", error)
        }

        runCatching {
            module.hook(ImageView::class.java.getMethod("setImageDrawable", Drawable::class.java))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-drawable")
                .intercept { chain ->
                    val result = chain.proceed()
                    val view = chain.thisObject as? ImageView
                    if (view != null && isStackedMobilePresentationSignal(view)) {
                        refreshStackedMobilePresentations(enabled)
                    }
                    result
                }
            module.hook(ImageView::class.java.getMethod("setImageResource", Int::class.javaPrimitiveType))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-resource")
                .intercept { chain ->
                    val result = chain.proceed()
                    val view = chain.thisObject as? ImageView
                    if (view != null && isStackedMobilePresentationSignal(view)) {
                        refreshStackedMobilePresentations(enabled)
                    }
                    result
                }
            module.hook(ImageView::class.java.getMethod("setImageTintList", ColorStateList::class.java))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-tint")
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? ImageView)?.let { view ->
                        refreshStackedMobilePresentationForView(view, enabled)
                    }
                    result
                }

            // Some HyperOS status-bar builds use a PorterDuff color filter for dark-icon
            // transitions instead of updating ImageView.imageTintList.  The replacement glyph
            // and the independent label must follow that path too. Hook every public overload so
            // vendor changes in the filter API do not leave either presentation stale.
            ImageView::class.java.methods
                .filter { it.name == "setColorFilter" }
                .distinctBy { method -> method.parameterTypes.toList() }
                .forEachIndexed { index, method ->
                    hookDeoptimized(method)
                        .setExceptionMode(ExceptionMode.PROTECTIVE)
                        .setId("status-bar:stacked-mobile-color-filter-$index")
                        .intercept { chain ->
                            val result = chain.proceed()
                            (chain.thisObject as? ImageView)?.let { view ->
                                refreshStackedMobilePresentationForView(view, enabled)
                            }
                            result
                        }
                }
            ImageView::class.java.methods
                .firstOrNull { it.name == "clearColorFilter" && it.parameterCount == 0 }
                ?.let { method ->
                    hookDeoptimized(method)
                        .setExceptionMode(ExceptionMode.PROTECTIVE)
                        .setId("status-bar:stacked-mobile-clear-color-filter")
                        .intercept { chain ->
                            val result = chain.proceed()
                            (chain.thisObject as? ImageView)?.let { view ->
                                refreshStackedMobilePresentationForView(view, enabled)
                            }
                            result
                        }
                }

            // A stateful tint can change when SystemUI refreshes the ImageView drawable state,
            // without calling setImageTintList again. Coalescing in the presentation scheduler
            // keeps this broad hook cheap while covering those transitions.
            module.hook(View::class.java.getMethod("refreshDrawableState"))
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-drawable-state")
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? ImageView)?.let { view ->
                        refreshStackedMobilePresentationForView(view, enabled)
                    }
                    result
                }
            hookCount += 4
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.WARN, logTag, "Stacked mobile drawable hooks unavailable", error)
        }
        // In resource-variant mode SystemUI clears the signal's tint, but still supplies the
        // resolved color to mobile_type_single. Accept that update instead of overwriting it
        // with a white fallback. Keep it for builds without the native binding color flow.
        runCatching {
            TextView::class.java.methods
                .filter { it.name == "setTextColor" }
                .distinctBy { method -> method.parameterTypes.toList() }
                .forEachIndexed { index, method ->
                    hookDeoptimized(method)
                        .setExceptionMode(ExceptionMode.PROTECTIVE)
                        .setId("status-bar:independent-mobile-type-color-$index")
                        .intercept { chain ->
                            val result = chain.proceed()
                            val sourceView = chain.thisObject as? TextView
                            if (sourceView != null && stackedMobileApplying.get() != true) {
                                val presentation = synchronized(stackedMobileSignalLock) {
                                    stackedMobilePresentations.values.firstOrNull {
                                        it.networkTypeView === sourceView
                                    }?.also {
                                        it.nativeTextColor = sourceView.currentTextColor
                                    }
                                }
                                if (presentation != null) {
                                    scheduleStackedMobilePresentationRefresh(presentation, enabled)
                                }
                            }
                            result
                        }
                }
            hookCount++
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.DEBUG, logTag, "Independent mobile network type color hook unavailable", error)
        }

        // These callbacks update the binding flow even when image tint stays null or its
        // collectors are stopped. Read the current flow on the queued render/next attach;
        // never share a resolved color between status-bar and lockscreen roots.
        runCatching {
            val modernClass = loadFirstClass(classLoader, MODERN_MOBILE_VIEW_CLASSES)
            val colorCallbacks = modernClass.methods.filter { method ->
                when (method.name) {
                    "onDarkChangedWithContrast", "onLightDarkTintChanged" -> method.parameterCount == 3
                    "setStaticDrawableColor" -> method.parameterTypes.contentEquals(
                        arrayOf(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
                    )
                    else -> false
                }
            }
            if (colorCallbacks.isEmpty()) error("Modern mobile color callbacks were not found")
            colorCallbacks.forEachIndexed { index, method ->
                hookDeoptimized(method)
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .setId("status-bar:stacked-mobile-dark-color-$index")
                    .intercept { chain ->
                        val result = chain.proceed()
                        val presentation = synchronized(stackedMobileSignalLock) {
                            stackedMobilePresentations[chain.thisObject]
                        }
                        if (presentation != null) {
                            scheduleStackedMobilePresentationRefresh(presentation, enabled)
                        }
                        result
                    }
            }
            hookCount += colorCallbacks.size
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.DEBUG, logTag, "Mobile dark color callbacks unavailable", error)
        }

        // The modern view assigns its subscription id after inflation. This also covers builds
        // where the binder call is hidden behind a generated lambda.
        runCatching {
            val modernClass = loadFirstClass(classLoader, MODERN_MOBILE_VIEW_CLASSES)
            val setSubId = modernClass.methods.firstOrNull { method ->
                method.name == "setSubId" && method.parameterTypes.contentEquals(
                    arrayOf(Int::class.javaPrimitiveType),
                )
            } ?: error("ModernStatusBarMobileView.setSubId was not found")
            module.hook(setSubId)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("status-bar:stacked-mobile-sub-id")
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? ViewGroup)?.let { root ->
                        registerMobileArrow(root)
                        if (presentationRequired()) {
                            registerStackedMobilePresentation(root, enabled)
                            refreshStackedMobilePresentations(enabled)
                        }
                    }
                    result
                }
            hookCount++
        }.onFailure { error ->
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.DEBUG, logTag, "Stacked mobile subId hook unavailable", error)
        }

        if (hookCount > 0) {
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.INFO, logTag, "Installed stacked mobile signal hooks ($hookCount)")
        } else {
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.WARN, logTag, "No stacked mobile signal hooks could be installed")
        }
    }

    private fun updateStackedMobileSubscription(controller: Any) {
        readInstanceField(controller, "mNetworkController")?.let { networkController ->
            synchronized(stackedMobileSignalLock) { stackedMobileNetworkController = networkController }
        }
        val subscriptionInfo = readInstanceField(controller, "mSubscriptionInfo") ?: return
        val subscriptionId = invokeInt(subscriptionInfo, "getSubscriptionId") ?: return
        val slotIndex = invokeInt(subscriptionInfo, "getSimSlotIndex")
            ?: SubscriptionManager.getSlotIndex(subscriptionId)
        if (slotIndex < 0) return
        val currentState = readInheritedField(controller, "mCurrentState")
        val reportedDataSim = currentState?.let { readInheritedField(it, "dataSim") as? Boolean }
        val dataSim = resolveDataSim(subscriptionId, reportedDataSim)
        val dataConnected = currentState?.let { readInheritedField(it, "dataConnected") as? Boolean }
        val isDefault = currentState?.let { readInheritedField(it, "isDefault") as? Boolean }
        val signalLevel = (readInheritedField(currentState, "level") as? Number)
            ?.toInt()
            ?.coerceIn(0, 4)
            ?: 0
        synchronized(stackedMobileSignalLock) {
            stackedMobileSubscriptions[subscriptionId] = StackedMobileSubscription(
                slot = slotIndex,
                dataSim = dataSim,
                dataConnected = dataConnected,
                isDefault = isDefault,
                signalLevel = signalLevel,
            )
            stackedMobileActiveSubscriptionIds += subscriptionId
        }
    }

    private fun updateStackedMobileSubscriptions(subscriptions: List<*>?) {
        if (subscriptions == null) return
        val updated = LinkedHashMap<Int, StackedMobileSubscription>()
        subscriptions.forEach { subscriptionInfo ->
            if (subscriptionInfo == null) return@forEach
            val subscriptionId = invokeInt(subscriptionInfo, "getSubscriptionId") ?: return@forEach
            val slotIndex = invokeInt(subscriptionInfo, "getSimSlotIndex")
                ?: SubscriptionManager.getSlotIndex(subscriptionId)
            if (slotIndex < 0) return@forEach
            val previous = synchronized(stackedMobileSignalLock) {
                stackedMobileSubscriptions[subscriptionId]
            }
            updated[subscriptionId] = StackedMobileSubscription(
                slot = slotIndex,
                dataSim = resolveDataSim(subscriptionId, previous?.dataSim),
                dataConnected = previous?.dataConnected,
                isDefault = previous?.isDefault,
                signalLevel = previous?.signalLevel ?: 0,
            )
        }
        synchronized(stackedMobileSignalLock) {
            stackedMobileSubscriptions.clear()
            stackedMobileSubscriptions.putAll(updated)
            stackedMobileActiveSubscriptionIds.clear()
            stackedMobileActiveSubscriptionIds.addAll(updated.keys)
        }
    }

    private fun captureMobileSignalLayout(presentation: StackedMobilePresentation) {
        presentation.mobileGroup =
            findViewByEntryName(presentation.root, "mobile_group") as? ViewGroup
        presentation.mobileSignalContainer =
            findViewByEntryName(presentation.root, "mobile_signal_container") as? ViewGroup
        presentation.systemMobileType =
            findViewByEntryName(presentation.root, "mobile_type") as? ImageView
        presentation.networkTypeView =
            findViewByEntryName(presentation.root, "mobile_type_single") as? TextView
    }

    private fun resolveDataSim(subscriptionId: Int, fallback: Boolean?): Boolean? {
        // MobileSignalController updates mCurrentState.dataSim from MobileStatus and from
        // ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED. Keep that state authoritative when it is
        // available, then fall back to the live active-data subscription for early callbacks.
        if (fallback != null) return fallback

        val activeDataSubscriptionId = runCatching {
            SubscriptionManager.getActiveDataSubscriptionId()
        }.getOrNull()
        if (activeDataSubscriptionId != null &&
            SubscriptionManager.isValidSubscriptionId(activeDataSubscriptionId)
        ) {
            return subscriptionId == activeDataSubscriptionId
        }

        val defaultDataSubscriptionId = runCatching {
            SubscriptionManager.getDefaultDataSubscriptionId()
        }.getOrNull()
        if (defaultDataSubscriptionId != null &&
            SubscriptionManager.isValidSubscriptionId(defaultDataSubscriptionId)
        ) {
            return subscriptionId == defaultDataSubscriptionId
        }
        return null
    }

    private fun captureHorizontalMargins(view: View): IntArray? =
        (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            intArrayOf(it.leftMargin, it.topMargin, it.rightMargin, it.bottomMargin)
        }

    private fun applyHorizontalMargins(
        view: View,
        original: IntArray?,
        leftOffsetPx: Int,
        rightOffsetPx: Int,
    ) {
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val baseline = original ?: return
        params.leftMargin = baseline[0] + leftOffsetPx
        params.topMargin = baseline[1]
        params.rightMargin = baseline[2] + rightOffsetPx
        params.bottomMargin = baseline[3]
        view.layoutParams = params
    }

    private fun anchorSystemMobileTypeToDualSignal(presentation: StackedMobilePresentation) {
        val mobileType = presentation.systemMobileType ?: return
        val dualContainer = presentation.dualContainer ?: return
        val params = mobileType.layoutParams ?: return
        val marginParams = params as? ViewGroup.MarginLayoutParams
        if (presentation.savedSystemMobileTypeEndToStart == null) {
            presentation.savedSystemMobileTypeEndToStart = getLayoutParamInt(params, "endToStart")
            presentation.savedSystemMobileTypeTopToTop = getLayoutParamInt(params, "topToTop")
            presentation.savedSystemMobileTypeEndMargin = marginParams?.marginEnd
            presentation.savedSystemMobileTypeTopMargin = marginParams?.topMargin
        }
        setLayoutParamInt(params, "endToStart", dualContainer.id)
        setLayoutParamInt(params, "topToTop", dualContainer.id)
        val gapPx = (mobileType.resources.displayMetrics.density * 0.5f).roundToInt()
        val dualWidth = dualContainer.width.takeIf { it > 0 }
            ?: resolveDualMobileSignalWidth(presentation.signal)
        val rightShiftPx = (dualWidth * 0.4f).roundToInt()
        marginParams?.let { margins ->
            presentation.savedSystemMobileTypeEndMargin?.let {
                // Reducing the end margin moves the type toward the signal by 40% of its width.
                margins.setMarginEnd(it + gapPx - rightShiftPx)
            }
            presentation.savedSystemMobileTypeTopMargin?.let {
                margins.topMargin = it - gapPx
            }
        }
        mobileType.layoutParams = params
    }

    private fun restoreSystemMobileType(presentation: StackedMobilePresentation) {
        val mobileType = presentation.systemMobileType
        val params = mobileType?.layoutParams
        if (mobileType != null && params != null) {
            presentation.savedSystemMobileTypeEndToStart?.let {
                setLayoutParamInt(params, "endToStart", it)
            }
            presentation.savedSystemMobileTypeTopToTop?.let {
                setLayoutParamInt(params, "topToTop", it)
            }
            val marginParams = params as? ViewGroup.MarginLayoutParams
            presentation.savedSystemMobileTypeEndMargin?.let {
                marginParams?.setMarginEnd(it)
            }
            presentation.savedSystemMobileTypeTopMargin?.let {
                marginParams?.topMargin = it
            }
            mobileType.layoutParams = params
        }
        presentation.savedSystemMobileTypeEndToStart = null
        presentation.savedSystemMobileTypeTopToTop = null
        presentation.savedSystemMobileTypeEndMargin = null
        presentation.savedSystemMobileTypeTopMargin = null
    }

    private fun readCurrentFlowValue(flow: Any?): Any? = flow?.let {
        runCatching {
            it.javaClass.methods.firstOrNull { method ->
                method.name == "getValue" && method.parameterCount == 0
            }?.invoke(it)
        }.getOrNull() ?: readInheritedField(it, "value")
    }

    private fun registerStackedMobilePresentation(root: ViewGroup, enabled: () -> Boolean) {
        val signal = findViewByEntryName(root, "mobile_signal") as? ImageView ?: return
        val subscriptionId = invokeInt(root, "getSubId")
            ?: (readInstanceField(root, "subId") as? Number)?.toInt()
            ?: return
        if (subscriptionId < 0) return
        val presentation = synchronized(stackedMobileSignalLock) {
            stackedMobilePresentations[root]?.also {
                it.signal = signal
                it.subscriptionId = subscriptionId
            } ?: StackedMobilePresentation(root, signal, subscriptionId).also {
                stackedMobilePresentations[root] = it
            }
        }
        registerMobileNetworkStateCallback(root.context, enabled)
        captureMobileSignalLayout(presentation)
        if (!presentation.attachListenerInstalled) {
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(view: View) {
                    scheduleStackedMobilePresentationRefresh(presentation, enabled)
                }

                override fun onViewDetachedFromWindow(view: View) = Unit
            })
            presentation.attachListenerInstalled = true
        }
        requestStackedMobileParentLayout(root)
    }

    private fun registerMobileNetworkStateCallback(
        context: Context,
        enabled: () -> Boolean,
    ) {
        synchronized(stackedMobileSignalLock) {
            if (stackedMobileNetworkCallbackRegistered) return
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE)
                as? ConnectivityManager ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    refreshStackedMobilePresentations(enabled)
                }

                override fun onLost(network: Network) {
                    refreshStackedMobilePresentations(enabled)
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    refreshStackedMobilePresentations(enabled)
                }
            }
            runCatching {
                connectivity.registerDefaultNetworkCallback(callback)
                stackedMobileNetworkCallbackRegistered = true
            }.onFailure { error ->
                btm.m.hyperbackport.HookModuleLogger.log(module, Log.DEBUG, logTag, "Mobile network state callback unavailable", error)
            }
        }
    }

    private fun isStackedMobilePresentationSignal(view: ImageView): Boolean {
        if (stackedMobileApplying.get() == true) return false
        return synchronized(stackedMobileSignalLock) {
            stackedMobilePresentations.values.any { it.signal === view }
        }
    }

    fun isStackedSecondaryMobileRoot(view: View?): Boolean {
        if (view == null) return false
        return synchronized(stackedMobileSignalLock) {
            stackedMobilePresentations.values.any {
                it.root === view && it.rootHiddenByStacked
            }
        }
    }

    private fun shouldSuppressStackedMobileIcon(view: ViewGroup): Boolean {
        if (stackedMobilePreferences?.getBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, false) != true) {
            return false
        }
        if (stackedMobilePreferences?.let(::isSystemStackedSignalSelected) == true &&
            !isSystemStackedStyleActive(view.context)
        ) {
            return false
        }
        val presentation = synchronized(stackedMobileSignalLock) {
            stackedMobilePresentations[view]
        } ?: return false
        if (!isStackedMobileDualSim()) return false

        // The merged glyph is mounted in the physical slot-0 view.  The order of the rows may
        // put the data SIM first, but it must not decide which StatusIconContainer child remains
        // measurable: on devices with the data SIM in slot 1 that hid slot 0 while the renderer
        // simultaneously hid slot 1, leaving no mobile glyph at all.
        val slotIndex = synchronized(stackedMobileSignalLock) {
            stackedMobileSubscriptions[presentation.subscriptionId]?.slot
        } ?: SubscriptionManager.getSlotIndex(presentation.subscriptionId)
        return slotIndex > 0
    }

    private fun refreshStackedMobilePresentations(enabled: () -> Boolean) {
        val presentations = synchronized(stackedMobileSignalLock) {
            stackedMobilePresentations.values.toList()
        }
        presentations.forEach { scheduleStackedMobilePresentationRefresh(it, enabled) }
    }

    private fun refreshStackedMobilePresentationForView(view: ImageView, enabled: () -> Boolean) {
        val presentation = synchronized(stackedMobileSignalLock) {
            stackedMobilePresentations.values.firstOrNull { it.signal === view }
        } ?: return
        scheduleStackedMobilePresentationRefresh(presentation, enabled)
    }

    /**
     * Binder callbacks run before their status-bar root joins the window.  Posting from that
     * phase is not reliable: a View can discard the callback before it is attached.  The attach
     * listener registered above performs the first render; this helper only schedules work for
     * roots that can receive it and coalesces later signal updates to one callback per root.
     */
    private fun scheduleStackedMobilePresentationRefresh(
        presentation: StackedMobilePresentation,
        enabled: () -> Boolean,
    ) {
        if (!presentation.root.isAttachedToWindow) return
        val shouldPost = synchronized(stackedMobileSignalLock) {
            if (presentation.refreshPending) false else {
                presentation.refreshPending = true
                true
            }
        }
        if (!shouldPost) return
        presentation.root.post {
            try {
                applyStackedMobilePresentation(presentation, enabled())
            } finally {
                synchronized(stackedMobileSignalLock) { presentation.refreshPending = false }
            }
        }
    }

    private fun applyStackedMobilePresentation(presentation: StackedMobilePresentation, enabled: Boolean) {
        if (!presentation.root.isAttachedToWindow) return
        if (enabled) {
            ensureSystemStackedStyleObserver(presentation.root.context.applicationContext) {
                stackedMobilePreferences?.getBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, false) == true
            }
        }
        val useStacked = enabled && isStackedMobileDualSim() && isSystemStackedStyleActive(presentation.root.context)
        if (!useStacked) restoreSystemMobileType(presentation)
        if (!useStacked) {
            restoreSecondaryMobileRoot(presentation)
            if (presentation.dualContainer != null) restoreDualMobileSignal(presentation)
            return
        }

        val slotIndex = synchronized(stackedMobileSignalLock) {
            stackedMobileSubscriptions[presentation.subscriptionId]?.slot
        } ?: SubscriptionManager.getSlotIndex(presentation.subscriptionId)
        if (slotIndex > 0) {
            hideSecondaryMobileRoot(presentation)
            return
        }
        if (slotIndex < 0) {
            restoreSecondaryMobileRoot(presentation)
            restoreDualMobileSignal(presentation)
            return
        }
        restoreSecondaryMobileRoot(presentation)

        val orderedSubscriptions = stackedMobileRenderOrder().mapNotNull { subscriptionId ->
            synchronized(stackedMobileSignalLock) { stackedMobileSubscriptions[subscriptionId] }
        }
        val upperSubscription = orderedSubscriptions.getOrNull(0)
        val lowerSubscription = orderedSubscriptions.getOrNull(1)
        if (upperSubscription == null || lowerSubscription == null) {
            restoreDualMobileSignal(presentation)
            return
        }
        // Binder timing differs between HyperOS builds.  Re-check the hierarchy here because
        // this render can happen after a previously incomplete inflation pass.
        ensureDualMobileSignal(presentation)
        val dualContainer = presentation.dualContainer ?: run {
            restoreDualMobileSignal(presentation)
            return
        }
        val dualSignal = presentation.dualSignal ?: run {
            restoreDualMobileSignal(presentation)
            return
        }
        if (presentation.savedDualMargins == null) {
            presentation.savedDualTranslationY = dualContainer.translationY
            presentation.savedDualMargins = captureHorizontalMargins(dualContainer)
        }
        updateDualMobileSignalLayout(presentation)
        dualContainer.scaleX = 1f
        dualContainer.scaleY = 1f
        dualContainer.translationY = presentation.savedDualTranslationY ?: 0f
        applyHorizontalMargins(dualContainer, presentation.savedDualMargins, 0, 0)
        val nativeColor = resolveNativeMobileSignalColor(presentation)
        val sourceTint = nativeColor?.let { ColorStateList.valueOf(it) }
            ?: presentation.signal.imageTintList
            ?: resolveDrawableTintList(presentation.signal.drawable)
            ?: ColorStateList.valueOf(resolveMobileSignalColor(presentation))
        val sourceColorFilter = if (nativeColor == null) {
            resolveMobileSignalColorFilter(presentation.signal)
        } else null
        val drawable = SystemOs4100StackedSignalDrawable(
            primaryLevel = upperSubscription.signalLevel,
            secondaryLevel = lowerSubscription.signalLevel,
            primaryInService = upperSubscription.signalLevel >= 0,
        )
        dualSignal.setImageDrawable(
            drawable.apply {
                alpha = presentation.signal.imageAlpha
                setTintList(sourceTint)
                state = presentation.signal.drawableState
                sourceColorFilter?.let(::setColorFilter)
            },
        )
        anchorSystemMobileTypeToDualSignal(presentation)
        setDualMobileSignalVisibility(presentation, true)
    }

    private fun isStackedMobileDualSim(): Boolean = synchronized(stackedMobileSignalLock) {
        val controllerCount = stackedMobileNetworkController?.let { networkController ->
            val controllers = readInstanceField(networkController, "mMobileSignalControllers")
            (controllers as? android.util.SparseArray<*>)?.size() ?: 0
        } ?: 0
        stackedMobileActiveSubscriptionIds.size >= 2 || controllerCount >= 2
    }

    private fun stackedMobileRenderOrder(): List<Int> = synchronized(stackedMobileSignalLock) {
        val active = LinkedHashSet(stackedMobileActiveSubscriptionIds).apply {
            stackedMobilePresentations.values
                .filter { it.root.isAttachedToWindow }
                .forEach { add(it.subscriptionId) }
        }.toList()
        active.sortedWith(compareBy<Int>(
            { if (stackedMobileSubscriptions[it]?.dataSim == true) 0 else 1 },
            { stackedMobileSubscriptions[it]?.slot ?: SubscriptionManager.getSlotIndex(it) },
            { it },
        ))
    }

    private fun ensureDualMobileSignal(presentation: StackedMobilePresentation) {
        captureMobileSignalLayout(presentation)
        val signalContainer = presentation.mobileSignalContainer ?: run {
            btm.m.hyperbackport.HookModuleLogger.log(module, Log.DEBUG, logTag, "Dual mobile signal container unavailable for subId=${presentation.subscriptionId}")
            return
        }
        val existing = signalContainer.findViewById<FrameLayout>(stackedMobileDualContainerId)
        val wasCreated = existing == null
        val dualContainer = existing ?: FrameLayout(signalContainer.context).apply {
            id = stackedMobileDualContainerId
            // The ROM's ConstraintLayout.LayoutParams copy constructor aliases mWidget.
            // Give addView plain margins so it creates a separate widget for the overlay.
            val source = presentation.signal.layoutParams
            layoutParams = when (source) {
                is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(source)
                null -> ViewGroup.LayoutParams(
                    resolveDualMobileSignalWidth(presentation.signal),
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                else -> ViewGroup.LayoutParams(source)
            }
            addView(
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    adjustViewBounds = false
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                },
            )
        }.also { signalContainer.addView(it) }

        presentation.dualContainer = dualContainer
        presentation.dualSignal = dualContainer.getChildAt(0) as? ImageView ?: return
        configureDualMobileSignalConstraints(dualContainer)
        updateDualMobileSignalLayout(presentation)
        if (wasCreated) {
            // A posted task can run before the first measure when switching styles in place.
            dualContainer.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    view: View, left: Int, top: Int, right: Int, bottom: Int,
                    oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
                ) {
                    if (right <= left || bottom <= top) return
                    view.removeOnLayoutChangeListener(this)
                    scheduleStackedMobilePresentationRefresh(presentation) {
                        stackedMobilePreferences?.getBoolean(KEY_STACKED_MOBILE_SIGNAL_ENABLED, false) == true
                    }
                }
            })
            btm.m.hyperbackport.HookModuleLogger.log(module,
                Log.DEBUG,
                logTag,
                "Added dual mobile signal container for subId=${presentation.subscriptionId}, " +
                    "parent=${signalContainer.javaClass.name}",
            )
        }
    }

    private fun resolveDualMobileSignalWidth(signal: ImageView): Int {
        val density = signal.resources.displayMetrics.density
        val measured = signal.width
        if (measured > 0) return measured
        val layoutWidth = signal.layoutParams?.width ?: 0
        if (layoutWidth > 0) return layoutWidth
        if (signal.minimumWidth > 0) return signal.minimumWidth
        return (18f * density).roundToInt()
    }

    private fun updateDualMobileSignalLayout(presentation: StackedMobilePresentation) {
        val dualContainer = presentation.dualContainer ?: return
        val dualSignal = presentation.dualSignal ?: return
        val width = resolveDualMobileSignalWidth(presentation.signal)
        dualContainer.layoutParams?.let { params ->
            if (params.width != width) {
                params.width = width
                dualContainer.layoutParams = params
            }
        }
        dualSignal.layoutParams?.let { params ->
            if (params.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                params.height != ViewGroup.LayoutParams.MATCH_PARENT
            ) {
                params.width = ViewGroup.LayoutParams.MATCH_PARENT
                params.height = ViewGroup.LayoutParams.MATCH_PARENT
                dualSignal.layoutParams = params
            }
        }
    }

    private fun configureDualMobileSignalConstraints(dualContainer: FrameLayout) {
        val params = dualContainer.layoutParams ?: return
        setLayoutParamInt(params, "endToEnd", 0)
        setLayoutParamInt(params, "startToStart", -1)
        setLayoutParamInt(params, "topToTop", 0)
        setLayoutParamInt(params, "bottomToBottom", 0)
        dualContainer.layoutParams = params
    }

    private fun getLayoutParamInt(params: ViewGroup.LayoutParams, name: String): Int? {
        var type: Class<*>? = params.javaClass
        while (type != null) {
            val field = runCatching { type.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching {
                    field.isAccessible = true
                    field.getInt(params)
                }.getOrNull()
            }
            type = type.superclass
        }
        return null
    }

    private fun setLayoutParamInt(params: ViewGroup.LayoutParams, name: String, value: Int) {
        var type: Class<*>? = params.javaClass
        while (type != null) {
            val field = runCatching { type.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                runCatching {
                    field.isAccessible = true
                    field.setInt(params, value)
                }
                return
            }
            type = type.superclass
        }
    }

    private fun setDualMobileSignalVisibility(presentation: StackedMobilePresentation, visible: Boolean) {
        val dualContainer = presentation.dualContainer
        val replacementReady = dualContainer != null &&
            presentation.dualSignal?.drawable != null &&
            dualContainer.parent === presentation.mobileSignalContainer &&
            dualContainer.isAttachedToWindow &&
            dualContainer.width > 0 && dualContainer.height > 0
        dualContainer?.visibility = if (visible) View.VISIBLE else View.GONE
        // Do not trade a known-good system glyph for an unmeasured replacement.  This is also
        // important while SystemUI is rebuilding its status-bar hierarchy after configuration
        // changes.
        // mobile_left_mobile_inout anchors its end, top and bottom to the original
        // signal. GONE collapses that anchor and drops the arrows into the dual glyph.
        presentation.signal.visibility = if (visible && replacementReady) View.INVISIBLE else View.VISIBLE
        requestStackedMobileParentLayout(presentation.root)
    }

    private fun restoreDualMobileSignal(presentation: StackedMobilePresentation) {
        restoreSystemMobileType(presentation)
        presentation.dualContainer?.let { container ->
            (container.parent as? ViewGroup)?.removeView(container)
        }
        presentation.dualContainer = null
        presentation.dualSignal = null
        presentation.signal.visibility = View.VISIBLE
        presentation.mobileSignalContainer?.visibility = View.VISIBLE
        presentation.savedDualTranslationY = null
        presentation.savedDualMargins = null
        presentation.signal.requestLayout()
        presentation.signal.invalidate()
        presentation.mobileSignalContainer?.requestLayout()
        presentation.root.requestLayout()
        requestStackedMobileParentLayout(presentation.root)
    }

    private fun hideSecondaryMobileRoot(presentation: StackedMobilePresentation) {
        if (!presentation.rootHiddenByStacked) {
            presentation.savedRootVisibility = presentation.root.visibility
            presentation.rootHiddenByStacked = true
        }
        presentation.root.visibility = View.GONE
        presentation.root.requestLayout()
        (presentation.root.parent as? View)?.requestLayout()
    }

    private fun restoreSecondaryMobileRoot(presentation: StackedMobilePresentation) {
        if (!presentation.rootHiddenByStacked) return
        val restoredVisibility = presentation.savedRootVisibility ?: View.VISIBLE
        // Clear rootHiddenByStacked BEFORE calling setVisibility so View.setVisibility hook
        // in HyperSystemUiModule does not re-convert VISIBLE back into GONE.
        presentation.savedRootVisibility = null
        presentation.rootHiddenByStacked = false
        // The binder can change its mind while setVisibility is being suppressed.
        val iconVisible = runCatching {
            presentation.root.javaClass.getMethod("isIconVisible").invoke(presentation.root) as Boolean
        }.getOrNull()
        presentation.root.visibility = when (iconVisible) {
            true -> View.VISIBLE
            false -> View.GONE
            null -> restoredVisibility
        }
        presentation.signal.visibility = View.VISIBLE
        presentation.mobileSignalContainer?.visibility = View.VISIBLE
        if (presentation.root.visibility == View.VISIBLE) restoreModernMobileVisibleState(presentation.root)
        presentation.signal.requestLayout()
        presentation.mobileSignalContainer?.requestLayout()
        presentation.root.requestLayout()
        (presentation.root.parent as? View)?.requestLayout()
    }

    private fun restoreModernMobileVisibleState(root: ViewGroup) {
        runCatching {
            val method = root.javaClass.methods.firstOrNull {
                it.name == "setVisibleState" &&
                    it.parameterCount == 2 &&
                    it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            method?.invoke(root, 0 /* STATE_ICON */, false)
        }
    }

    private fun requestStackedMobileParentLayout(root: View) {
        (root.parent as? View)?.requestLayout()
    }

    private fun loadFirstClass(classLoader: ClassLoader, classNames: Array<String>): Class<*> {
        var lastError: Throwable? = null
        classNames.forEach { className ->
            try {
                return classLoader.loadClass(className)
            } catch (error: Throwable) {
                lastError = error
            }
        }
        throw ClassNotFoundException(classNames.joinToString(), lastError)
    }

    private fun setStackedMobileViewVisibility(view: View, visibility: Int) {
        view.visibility = visibility
    }

    private fun invokeInt(target: Any, methodName: String): Int? = runCatching {
        (target.javaClass.methods.firstOrNull { it.name == methodName && it.parameterCount == 0 }
            ?.invoke(target) as? Number)?.toInt()
    }.getOrNull()

    private fun findViewByEntryName(root: ViewGroup, entryName: String): View? {
        val id = runCatching { root.resources.getIdentifier(entryName, "id", "com.android.systemui") }.getOrDefault(0)
        return if (id != 0) root.findViewById(id) else null
    }

    /**
     * Read the binding's current region-resolved color, including resource-variant mode
     * where the stock signal intentionally has no tint/filter. Read fields through the
     * existing helper because SystemUI's Kotlin classes have a different ClassLoader.
     */
    private fun resolveNativeMobileSignalColor(presentation: StackedMobilePresentation): Int? {
        val value = readCurrentFlowValue(presentation.signalColorSource) ?: return null
        return (readInheritedField(value, "third") as? Number)?.toInt()
    }

    private fun resolveMobileSignalColor(presentation: StackedMobilePresentation): Int {
        resolveNativeMobileSignalColor(presentation)?.let { return it }
        val signal = presentation.signal
        val state = signal.drawableState
        val tint = signal.imageTintList ?: resolveDrawableTintList(signal.drawable)
        val tintedColor = tint?.getColorForState(state, tint.defaultColor)
        val filter = signal.colorFilter ?: signal.drawable?.colorFilter
        val filteredColor = resolveColorFilterColor(filter)
        return filteredColor ?: tintedColor ?: presentation.nativeTextColor
            ?: presentation.networkTypeView?.currentTextColor ?: Color.WHITE
    }

    private fun resolveMobileSignalColorFilter(signal: ImageView): ColorFilter? =
        signal.colorFilter ?: signal.drawable?.colorFilter

    private fun resolveDrawableTintList(drawable: Drawable?): ColorStateList? = drawable?.let {
        runCatching {
            it.javaClass.getMethod("getTintList").invoke(it) as? ColorStateList
        }.getOrNull()
    }

    private fun resolveColorFilterColor(filter: ColorFilter?): Int? {
        if (filter == null) return null
        return runCatching {
            filter.javaClass.getMethod("getColor").invoke(filter) as? Int
        }.getOrNull()
    }

    companion object {
        private val stackedMobileDualContainerId = View.generateViewId()
        private const val MODERN_STATUS_BAR_VIEW_CLASS =
            "com.android.systemui.statusbar.pipeline.shared.ui.view.ModernStatusBarView"
        private const val MOBILE_ICON_BINDER_CLASS =
            "com.android.systemui.statusbar.pipeline.mobile.ui.binder.MiuiMobileIconBinder"
        private val MOBILE_ICON_BINDER_CLASSES = arrayOf(
            MOBILE_ICON_BINDER_CLASS,
            "com.android.systemui.statusbar.pipeline.mobile.p130ui.binder.MiuiMobileIconBinder",
        )
        private val MODERN_MOBILE_VIEW_CLASSES = arrayOf(
            "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView",
            "com.android.systemui.statusbar.pipeline.mobile.p130ui.view.ModernStatusBarMobileView",
        )
        private var stackedMobileSignalHookInstalled = false
        private val stackedMobileSignalLock = Any()
        private var stackedMobilePreferences: SharedPreferences? = null
        private var stackedMobilePreferenceChangeListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
        private var stackedMobilePreferenceListenerRegistered = false
        private var stackedMobileNetworkCallbackRegistered = false
        private var stackedMobileNetworkController: Any? = null
        private val stackedMobileSubscriptions = LinkedHashMap<Int, StackedMobileSubscription>()
        private val stackedMobileActiveSubscriptionIds = LinkedHashSet<Int>()
        private val stackedMobilePresentations = WeakHashMap<ViewGroup, StackedMobilePresentation>()
        private val stackedMobileApplying = ThreadLocal<Boolean>()
        private var systemStackedStyleObserverRegistered = false
    }

    private fun ensureSystemStackedStyleObserver(context: Context, enabled: () -> Boolean) {
        synchronized(stackedMobileSignalLock) {
            if (systemStackedStyleObserverRegistered) return
            systemStackedStyleObserverRegistered = true
        }
        runCatching {
            val cr = context.contentResolver
            val observer = object : android.database.ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    refreshStackedMobilePresentations(enabled)
                }
            }
            cr.registerContentObserver(
                android.provider.Settings.System.getUriFor(Os4100StackedSignalSettingsHook.SYSTEM_STACKED_STYLE_KEY),
                false,
                observer,
            )
            cr.registerContentObserver(
                android.provider.Settings.System.getUriFor("beidou_satellite_state"),
                false,
                observer,
            )
            cr.registerContentObserver(
                android.provider.Settings.System.getUriFor("satellite_state"),
                false,
                observer,
            )
        }
    }

    private fun isSystemStackedStyleActive(context: Context): Boolean {
        val cr = context.contentResolver
        val style = runCatching {
            android.provider.Settings.System.getInt(
                cr,
                Os4100StackedSignalSettingsHook.SYSTEM_STACKED_STYLE_KEY,
                1,
            )
        }.getOrDefault(1)
        if (style != 1) return false
        val beidou = runCatching {
            android.provider.Settings.System.getInt(cr, "beidou_satellite_state", 0) == 1
        }.getOrDefault(false)
        val tiantong = runCatching {
            android.provider.Settings.System.getInt(cr, "satellite_state", 0) == 1
        }.getOrDefault(false)
        return !beidou && !tiantong
    }

    /**
     * Exact OS 4.100 system stacked mobile signal glyph (20x20 viewport from
     * stacked_signal_primary_level_0..4.xml, stacked_signal_secondary_level_0..4.xml,
     * and stacked_signal_primary_null.xml).
     */
    private class SystemOs4100StackedSignalDrawable(
        private val primaryLevel: Int,
        private val secondaryLevel: Int,
        private val primaryInService: Boolean,
    ) : Drawable() {
        private val activePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            color = android.graphics.Color.WHITE
        }
        private val inactivePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            color = android.graphics.Color.WHITE
        }
        private val rect = android.graphics.RectF()
        private var tintList: ColorStateList? = null
        private var drawableAlpha: Int = 255

        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val baseColor = tintList?.getColorForState(state, android.graphics.Color.WHITE)
                ?: android.graphics.Color.WHITE
            val baseAlpha = (android.graphics.Color.alpha(baseColor) * drawableAlpha) / 255
            activePaint.color = (baseColor and 0x00FFFFFF) or (baseAlpha shl 24)
            inactivePaint.color = (baseColor and 0x00FFFFFF) or (((baseAlpha * 97) / 255) shl 24)

            val side = minOf(b.width(), b.height()).toFloat()
            val scale = side / 20f
            val tx = b.left + (b.width() - side) * 0.5f
            val ty = b.top + (b.height() - side) * 0.5f

            canvas.save()
            canvas.translate(tx, ty)
            canvas.scale(scale, scale)

            // Primary row: 4 ascending rounded bars (OS 4.100 stacked_signal_primary_level_*)
            val pXs = floatArrayOf(2.164f, 6.398f, 10.67f, 14.927f)
            val pTops = floatArrayOf(9.916f, 8.475f, 6.176f, 3.876f)
            val pW = 2.48f
            val pBottom = 12.319f
            val r = 0.75f
            val pLevel = if (primaryInService) primaryLevel.coerceIn(0, 4) else 0
            for (i in 0..3) {
                rect.set(pXs[i], pTops[i], pXs[i] + pW, pBottom)
                canvas.drawRoundRect(rect, r, r, if (i < pLevel) activePaint else inactivePaint)
            }

            if (!primaryInService) {
                // No-service 'X' mark from stacked_signal_primary_null.xml (centered around 4.5, 4.5)
                val xPaint = android.graphics.Paint(activePaint).apply {
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 1.35f
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                canvas.drawLine(2.6f, 2.6f, 6.4f, 6.4f, xPaint)
                canvas.drawLine(6.4f, 2.6f, 2.6f, 6.4f, xPaint)
            }

            // Secondary row: 4 rounded dots (OS 4.100 stacked_signal_secondary_level_*)
            val sXs = floatArrayOf(2.161f, 6.361f, 10.561f, 14.919f)
            val sW = 2.48f
            val sTop = 13.723f
            val sBottom = 16.119f
            val sLevel = secondaryLevel.coerceIn(0, 4)
            for (i in 0..3) {
                rect.set(sXs[i], sTop, sXs[i] + sW, sBottom)
                canvas.drawRoundRect(rect, r, r, if (i < sLevel) activePaint else inactivePaint)
            }

            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            drawableAlpha = alpha.coerceIn(0, 255)
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            activePaint.colorFilter = colorFilter
            inactivePaint.colorFilter = colorFilter
            invalidateSelf()
        }

        override fun setTintList(tint: ColorStateList?) {
            tintList = tint
            invalidateSelf()
        }

        override fun isStateful(): Boolean = tintList?.isStateful == true

        override fun onStateChange(state: IntArray): Boolean {
            invalidateSelf()
            return true
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }
}
