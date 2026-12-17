// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.SharedPreferences

private const val API_MODE = SIDEBAR_PREFIX + "hyperlight"
private const val SYSTEM_MODE = SIDEBAR_PREFIX + "system_default"

internal enum class SidebarGlassSource {
    CUSTOM, HYPERLIGHT, SYSTEM;

    fun writeTo(editor: SharedPreferences.Editor) {
        editor.putBoolean(API_MODE, this == HYPERLIGHT)
        editor.putBoolean(SYSTEM_MODE, this == SYSTEM)
    }

    companion object {
        fun read(local: SharedPreferences, fallback: SharedPreferences): SidebarGlassSource {
            // Read the pair from one store. A pre-update local choice takes
            // precedence over a newer remote setting, even when it was Custom.
            val prefs = if (local.contains(SYSTEM_MODE) || local.contains(API_MODE)) local else fallback
            return when {
                prefs.getBoolean(SYSTEM_MODE, false) -> SYSTEM
                prefs.getBoolean(API_MODE, false) -> HYPERLIGHT
                else -> CUSTOM
            }
        }
    }
}
