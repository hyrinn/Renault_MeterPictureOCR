package com.example.meterpicture

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class MeterReportExportTest {
    @Test
    fun dailyCsvUsesTagHeaderAndLeavesMissingHoursBlank() {
        val date = LocalDate.of(2026, 12, 8)
        val report = MeterReportExport(
            ReportPeriod.DAY, date, "NO1 Stamping", "Elec", "kWh",
            listOf(record(date, 10, "1,141.0"))
        )
        val lines = csv(report)
        assertEquals("\uFEFF\"TIME\",\"ELEC.NO1_STAMPING.KWH.VALUE\"", lines.first())
        assertEquals("\"00:00\",\"\"", lines[1])
        assertEquals("\"10:00\",\"1141\"", lines[11])
        assertEquals("\"23:00\",\"\"", lines[24])
    }

    @Test
    fun monthlyCsvAggregatesByDayWithoutReplacingMissingValuesWithZero() {
        val date = LocalDate.of(2026, 2, 8)
        val report = MeterReportExport(
            ReportPeriod.MONTH, date, "Shop", "Air", "Nm3/h",
            listOf(record(date, 9, "1.25"), record(date, 10, "2.75"))
        )
        val lines = csv(report)
        assertEquals("\uFEFF\"NO\",\"AIR.SHOP.INS.VALUE\"", lines.first())
        assertEquals("\"8\",\"4\"", lines[8])
        assertEquals("\"28\",\"\"", lines[28])
    }

    @Test
    fun fixedCsvOmitsPhotoPathAndOcrText() {
        val date = LocalDate.of(2026, 12, 8)
        val reading = record(date, 10, "42").copy(rawText = "private OCR text")
        val report = MeterReportExport(ReportPeriod.DAY, date, "Shop", "Elec", "kWh", listOf(reading))
        val lines = csv(report)
        assertEquals("\uFEFF\"TIME\",\"ELEC.SHOP.KWH.VALUE\"", lines.first())
        assertEquals("\"10:00\",\"42\"", lines[11])
        org.junit.Assert.assertFalse(lines.any { "meter.jpg" in it || "private OCR text" in it })
    }

    private fun csv(report: MeterReportExport): List<String> = ByteArrayOutputStream().let { output ->
        writeMeterCsv(output, report)
        output.toString("UTF-8").split("\r\n")
    }

    private fun record(date: LocalDate, hour: Int, value: String): MeterPhotoRecord =
        MeterPhotoRecord(
            path = "manual_images/meter.jpg", name = "Shop", location = "", type = "MANUAL",
            requestedAt = "", savedAt = date.atTime(hour, 0).atZone(ZoneId.systemDefault()).toOffsetDateTime().toString(),
            scheduledAt = null, value = value
        )
}
