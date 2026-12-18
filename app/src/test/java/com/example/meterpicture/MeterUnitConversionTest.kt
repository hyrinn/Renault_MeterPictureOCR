package com.example.meterpicture

import org.junit.Assert.assertEquals
import org.junit.Test

class MeterUnitConversionTest {
    @Test
    fun convertsKwhToSelectedElectricUnit() {
        val profile = MeterProfile("meter", "Shop", unit = "MWh")
        assertEquals("1.2345", profile.convertReading("1,234.5"))
        assertEquals("0.0012345", profile.copy(unit = "kMWh").convertReading("1,234.5"))
        assertEquals("001234", profile.copy(unit = "kWh").convertReading("001234"))
    }

    @Test
    fun appliesBusanFactoryFactorsToNativeReadings() {
        val profile = MeterProfile("meter", "Shop", unit = "MWh")
        assertEquals("0.1", profile.copy(energy = "ELEC").convertReading("100"))
        assertEquals("1.1907792", profile.copy(energy = "LNG").convertReading("100"))
        assertEquals("0.01313", profile.copy(energy = "AIR").convertReading("100"))
        assertEquals("81.2", profile.copy(energy = "STEAM").convertReading("100"))
        assertEquals("100", profile.copy(energy = "LNG", unit = "Nm³").convertReading("100"))
        assertEquals("0.0812", profile.copy(energy = "STEAM", unit = "kMWh").convertReading("100"))
    }

    @Test
    fun volumeUsesAnExplicitFactorAndPreservesLegacyValues() {
        val profile = MeterProfile("meter", "Shop", unit = "Nm³", conversionFactor = "0.08")
        assertEquals("8", profile.convertReading("100"))
        assertEquals("100", profile.copy(conversionFactor = null).convertReading("100"))
        assertEquals("", profile.convertReading(""))
        assertEquals("Nm³", canonicalMeterUnit("Nm3"))
        assertEquals("m³", canonicalMeterUnit("m3"))
    }
}
