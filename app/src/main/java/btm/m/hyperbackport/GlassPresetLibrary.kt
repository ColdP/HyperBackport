// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
package btm.m.hyperbackport

import android.content.SharedPreferences

private const val LIBRARY = "soft_glass_custom_presets_v1"
private const val SELECTED = "soft_glass_applied_preset_v1"

// The sidebar only renders these 15 values. Keep the rest of the original
// preset intact so a round trip through HyperBackport retains its background.
internal fun SoftGlassSettings.withSidebarValues(current: SoftGlassSettings) = copy(
    refractionBlur = current.refractionBlur,
    adjustments = current.adjustments,
).normalized()

internal fun SoftGlassSettings.matchesSidebar(other: SoftGlassSettings) =
    refractionBlur == other.refractionBlur && adjustments == other.adjustments

internal data class GlassPresetLibrary(
    val users: List<SoftGlassPreset>,
    val appliedId: String?,
) {
    fun snapshot(current: SoftGlassSettings, source: SoftGlassPreset?): SoftGlassSettings {
        if (source != null && source.id != appliedId) return source.settings
        return (source?.settings ?: SoftGlassSettings()).withSidebarValues(current)
    }

    fun save(preset: SoftGlassPreset): GlassPresetLibrary {
        require(!preset.builtIn && preset.name.isNotBlank() && preset.name.length <= 40)
        val next = if (users.any { it.id == preset.id }) {
            users.map { if (it.id == preset.id) preset else it }
        } else users + preset
        require(next.size <= MAX_USERS)
        return copy(users = next)
    }

    fun delete(id: String) = copy(
        users = users.filterNot { it.id == id },
        appliedId = appliedId?.takeUnless { it == id },
    )

    fun write(prefs: SharedPreferences, previous: GlassPresetLibrary) {
        prefs.edit().apply {
            if (users != previous.users) putString(LIBRARY, SoftGlassPresetCodec.encodeLibrary(users))
            putString(SELECTED, appliedId)
        }.apply()
    }

    companion object {
        const val MAX_USERS = 100
        fun read(prefs: SharedPreferences) = GlassPresetLibrary(
            SoftGlassPresetCodec.decodeLibrary(prefs.getString(LIBRARY, "[]") ?: "[]"),
            prefs.getString(SELECTED, null),
        )
    }
}
