package com.example

import com.example.core.DexcomCsvParser
import com.example.core.GattCatalog
import com.example.core.RawChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class DexcomCsvParserTest {

    @Test
    fun stripsUtf8BomAndParsesMgDlAndLowHighEntries() {
        val csv = "\uFEFFIndex,Timestamp (YYYY-MM-DDThh:mm:ss),Event Type,Event Subtype,Patient Info,Device Info,Source Device ID,Glucose Value (mg/dL)\n" +
            "1,2026-10-01T08:00:00,EGV,,,,,112\n" +
            "2,2026-10-01T08:05:00,EGV,,,,,Low\n" +
            "3,2026-10-01T08:10:00,EGV,,,,,High\n" +
            "4,2026-10-01T08:15:00,Insulin,,,,,\n"

        val result = DexcomCsvParser.parse("clarity.csv", csv, "UTC-08:00")
        assertNull(result.errorMessage)
        assertEquals("mg/dL", result.unit)
        assertEquals(3, result.readings.size)
        assertEquals(112.0, result.readings[0].numericValue!!, 0.001)
        assertEquals("Low", result.readings[1].textValue)
        assertEquals("High", result.readings[2].textValue)
    }

    @Test
    fun utcZTimestampIsParsedAsUtcRegardlessOfLocalTimezone() {
        val originalTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val csv = "Timestamp (YYYY-MM-DDThh:mm:ss),Event Type,Glucose Value (mmol/L)\n" +
                "2026-10-01T12:00:00Z,EGV,6.1\n"

            val result = DexcomCsvParser.parse("utc.csv", csv, "UTC-07:00")
            assertEquals(1, result.readings.size)

            val expectedUtc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse("2026-10-01T12:00:00")!!.time

            assertEquals(expectedUtc, result.readings[0].recordedAtEpochMs)
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    @Test
    fun handlesQuotedCommasAndMalformedFileGracefully() {
        val cols = DexcomCsvParser.parseCsvLine("\"hello, world\",\"a\"\"b\",123")
        assertEquals(listOf("hello, world", "a\"b", "123"), cols)

        val bad = DexcomCsvParser.parse("bad.csv", "foo,bar\n1,2\n", "UTC")
        assertNotNull(bad.errorMessage)
        assertTrue(bad.readings.isEmpty())

        val empty = DexcomCsvParser.parse("empty.csv", "   \n  ", "UTC")
        assertNotNull(empty.errorMessage)
    }

    @Test
    fun gattCatalogClassifiesStandardVsUnknownUuidsAndStatuses() {
        val hrSvc = GattCatalog.classifyService("0000180d-0000-1000-8000-00805f9b34fb")
        assertTrue(hrSvc.isStandardSig)
        assertEquals("Heart Rate", hrSvc.name)

        val vendorSvc = GattCatalog.classifyService("fee70001-1234-5678-90ab-cdef12345678")
        assertEquals(false, vendorSvc.isStandardSig)
        assertEquals("Unknown / Vendor-Specific", vendorSvc.name)

        assertEquals("0x2A19", GattCatalog.shortUuid("00002a19-0000-1000-8000-00805f9b34fb"))
        assertEquals("GATT_ERROR (133)", GattCatalog.gattStatusLabel(133))
    }

    @Test
    fun parseHexRejectsOddLengthAndNonHex() {
        assertNull(RawChunker.parseHex("ABC"))
        assertNull(RawChunker.parseHex("   "))
        val bytes = RawChunker.parseHex("A0 0F")
        assertNotNull(bytes)
        assertEquals(2, bytes!!.size)
        assertEquals(0xA0.toByte(), bytes[0])
        assertEquals(0x0F.toByte(), bytes[1])
    }
}
