package com.example.meterpicture

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal val defaultEnergies = listOf("Elec", "Air", "Water", "Gaz")
internal val defaultUnits = listOf("kWh", "MWh", "kMWh", "Nm³", "Nm3", "m³")

internal data class MeterProfile(
    val id: String,
    val name: String,
    val location: String = "",
    val energy: String = "",
    val unit: String = ""
) {
    val displayName: String get() = listOf(name, energy, unit).filter { it.isNotBlank() }.joinToString(" · ")
}

internal data class MeterProfiles(val entries: List<MeterProfile>, val selectedId: String?) {
    val selected: MeterProfile? get() = entries.firstOrNull { it.id == selectedId }

    fun add(name: String, location: String, energy: String, unit: String): MeterProfiles {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || entries.any { it.name.equals(cleanName, ignoreCase = true) && it.energy.equals(energy.trim(), ignoreCase = true) && it.unit == unit.trim() }) return this
        val profile = MeterProfile(UUID.randomUUID().toString(), cleanName, location.trim(), energy.trim(), unit.trim())
        return copy(entries = entries + profile, selectedId = selectedId ?: profile.id)
    }

    fun update(profile: MeterProfile): MeterProfiles =
        copy(entries = entries.map { if (it.id == profile.id) profile else it })

    fun remove(id: String): MeterProfiles {
        val remaining = entries.filterNot { it.id == id }
        return MeterProfiles(remaining, selectedId.takeUnless { it == id })
    }

    fun save(preferences: SharedPreferences) {
        val items = JSONArray()
        entries.forEach { profile ->
            items.put(JSONObject().put("id", profile.id).put("name", profile.name).put("location", profile.location)
                .put("energy", profile.energy).put("unit", profile.unit))
        }
        preferences.edit().putString(KEY, items.toString()).putString("selected_meter_id", selectedId).apply()
    }

    companion object {
        private const val KEY = "meter_profiles"

        fun load(preferences: SharedPreferences): MeterProfiles {
            val stored = preferences.getString(KEY, null)
            if (stored == null) {
                val legacyName = preferences.getString("meter_name", null)?.trim().orEmpty()
                if (legacyName.isBlank()) return MeterProfiles(emptyList(), null)
                val legacy = MeterProfile("legacy", legacyName, preferences.getString("meter_location", "").orEmpty())
                return MeterProfiles(listOf(legacy), legacy.id)
            }
            val items = JSONArray(stored)
            val profiles = List(items.length()) { index ->
                val item = items.getJSONObject(index)
                MeterProfile(item.getString("id"), item.getString("name"), item.optString("location"),
                    item.optString("energy"), item.optString("unit"))
            }
            return MeterProfiles(profiles, preferences.getString("selected_meter_id", null))
        }
    }
}
