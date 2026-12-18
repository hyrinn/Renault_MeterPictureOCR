package com.example.meterpicture

import android.content.SharedPreferences
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal val defaultEnergies = listOf("Elec", "LNG", "Air", "Steam", "Water", "Gaz")
internal val defaultUnits = listOf("kWh", "MWh", "kMWh", "Nm³", "m³", "ton")

internal fun canonicalMeterUnit(unit: String): String = when (val clean = unit.trim()) {
    "KWh", "kwh" -> "kWh"
    "Nm3" -> "Nm³"
    "m3" -> "m³"
    else -> clean
}

internal fun meterBaseUnit(energy: String): String = when (energy.trim().uppercase(java.util.Locale.ROOT)) {
    "LNG", "AIR", "GAZ" -> "Nm³"
    "STEAM" -> "ton"
    "WATER" -> "m³"
    else -> "kWh"
}

internal fun standardMeterFactor(energy: String, unit: String): BigDecimal? {
    val target = canonicalMeterUnit(unit)
    if (target == meterBaseUnit(energy)) return BigDecimal.ONE
    val mwhFactor = when (energy.trim().uppercase(java.util.Locale.ROOT)) {
        "", "ELEC" -> BigDecimal("0.001")
        "LNG" -> BigDecimal("0.011907792")
        "AIR" -> BigDecimal("0.0001313")
        "STEAM" -> BigDecimal("0.812")
        else -> return null
    }
    return when (target) {
        "kWh" -> mwhFactor.movePointRight(3)
        "MWh" -> mwhFactor
        "kMWh" -> mwhFactor.movePointLeft(3)
        else -> null
    }
}

internal data class MeterProfile(
    val id: String,
    val name: String,
    val location: String = "",
    val energy: String = "",
    val unit: String = "",
    val conversionFactor: String? = null
) {
    fun convertReading(value: String): String {
        val factor = standardMeterFactor(energy, unit) ?: conversionFactor?.toBigDecimalOrNull() ?: return value
        if (factor.compareTo(BigDecimal.ONE) == 0) return value
        val reading = reportDecimal(value) ?: return value
        return reading.multiply(factor).stripTrailingZeros().toPlainString()
    }

    val displayName: String get() = listOf(name, energy, unit).filter { it.isNotBlank() }.joinToString(" · ")
}

internal data class MeterProfiles(val entries: List<MeterProfile>, val selectedId: String?) {
    val selected: MeterProfile? get() = entries.firstOrNull { it.id == selectedId }

    fun add(name: String, location: String, energy: String, unit: String, conversionFactor: String?): MeterProfiles {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || entries.any { it.name.equals(cleanName, ignoreCase = true) && it.energy.equals(energy.trim(), ignoreCase = true) && it.unit == canonicalMeterUnit(unit) }) return this
        val profile = MeterProfile(UUID.randomUUID().toString(), cleanName, location.trim(), energy.trim(), canonicalMeterUnit(unit), conversionFactor)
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
                .put("energy", profile.energy).put("unit", profile.unit)
                .put("conversion_factor", profile.conversionFactor))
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
                    item.optString("energy"), canonicalMeterUnit(item.optString("unit")),
                    item.optString("conversion_factor").takeIf { it.isNotBlank() })
            }
            return MeterProfiles(profiles, preferences.getString("selected_meter_id", null))
        }
    }
}
