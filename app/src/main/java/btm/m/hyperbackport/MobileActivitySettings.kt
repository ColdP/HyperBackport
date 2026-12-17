// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.SharedPreferences

internal const val KEY_HIDE_MOBILE_ACTIVITY = "hide_mobile_activity"

internal fun SharedPreferences.hideMobileActivity(fallback: SharedPreferences = this): Boolean =
    (if (contains(KEY_HIDE_MOBILE_ACTIVITY)) this else fallback).getBoolean(KEY_HIDE_MOBILE_ACTIVITY, false)

internal fun SharedPreferences.Editor.writeMobileActivity(hidden: Boolean) {
    putBoolean(KEY_HIDE_MOBILE_ACTIVITY, hidden)
}
