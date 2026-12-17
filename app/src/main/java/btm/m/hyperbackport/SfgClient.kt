// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.Context

internal fun sfgClient(
    context: Context,
    listener: HyperLightSoftGlassClient.OnSnapshotChangedListener? = null,
) = HyperLightSoftGlassClient(
    context, BuildConfig.APPLICATION_ID, "HyperBackport", BuildConfig.VERSION_NAME, listener,
)

internal val BackportSettings.usesSfg: Boolean get() = glass.enabled && glassSource == SidebarGlassSource.HYPERLIGHT
