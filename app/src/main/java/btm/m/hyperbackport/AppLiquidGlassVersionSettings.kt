// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.hyperbackport

import androidx.compose.runtime.*

internal enum class AppLiquidGlassVersion(val id: String, val labelKey: String) {
    V26("26", "app_liquid_glass_26"),
    V27("27", "app_liquid_glass_27"),
}
internal val LocalAppLiquidGlassVersion = staticCompositionLocalOf { AppLiquidGlassVersion.V26 }
