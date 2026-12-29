package com.example.core

import java.util.Locale

/**
 * Evidence-based standard SIG capability evaluator and characteristic decoder.
 * Never claims E910/Veepoo capability support unless directly proven by standard SIG UUIDs.
 */
object BleCapabilityAnalyzer {

    fun decodeStandardHint(charUuid: String, bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when (GattCatalog.shortUuid(charUuid)) {
            "0x2A19" -> "Battery: ${bytes[0].toInt() and 0xFF}%"
            "0x2A00", "0x2A24", "0x2A25", "0x2A26", "0x2A27", "0x2A28", "0x2A29" ->
                printableAscii(bytes)
            "0x2A01" -> if (bytes.size >= 2) {
                val app = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
                "Appearance: 0x%04X".format(Locale.US, app)
            } else ""
            "0x2A38" -> when (bytes[0].toInt() and 0xFF) {
                0 -> "Sensor loc: Other"
                1 -> "Sensor loc: Chest"
                2 -> "Sensor loc: Wrist"
                3 -> "Sensor loc: Finger"
                4 -> "Sensor loc: Hand"
                5 -> "Sensor loc: Ear Lobe"
                6 -> "Sensor loc: Foot"
                else -> "Sensor loc: Code ${bytes[0].toInt() and 0xFF}"
            }
            "0x2A50" -> if (bytes.size >= 7) {
                val src = bytes[0].toInt() and 0xFF
                val vid = (bytes[1].toInt() and 0xFF) or ((bytes[2].toInt() and 0xFF) shl 8)
                val pid = (bytes[3].toInt() and 0xFF) or ((bytes[4].toInt() and 0xFF) shl 8)
                val ver = (bytes[5].toInt() and 0xFF) or ((bytes[6].toInt() and 0xFF) shl 8)
                "PnP src=$src VID=0x%04X PID=0x%04X VER=0x%04X".format(Locale.US, vid, pid, ver)
            } else ""
            "0x2A23" -> "SystemID: ${RawChunker.toHex(bytes, 8)}"
            "0x2A2B" -> if (bytes.size >= 7) {
                val yr = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
                val mo = bytes[2].toInt() and 0xFF
                val day = bytes[3].toInt() and 0xFF
                val hr = bytes[4].toInt() and 0xFF
                val min = bytes[5].toInt() and 0xFF
                val sec = bytes[6].toInt() and 0xFF
                "Device clock: %04d-%02d-%02d %02d:%02d:%02d".format(Locale.US, yr, mo, day, hr, min, sec)
            } else ""
            else -> {
                val ascii = printableAscii(bytes)
                if (ascii.length >= 3 && ascii.length * 2 >= bytes.size) "ASCII? \"$ascii\"" else ""
            }
        }
    }

    fun decodeDescriptorValue(uuid: String, bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when (GattCatalog.shortUuid(uuid)) {
            "0x2901" -> printableAscii(bytes)
            "0x2902" -> if (bytes.size >= 2) {
                val v = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
                when (v) {
                    0 -> "Disabled (0x0000)"
                    1 -> "Notifications ON (0x0001)"
                    2 -> "Indications ON (0x0002)"
                    else -> "CCCD=0x%04X".format(Locale.US, v)
                }
            } else ""
            else -> {
                val ascii = printableAscii(bytes)
                if (ascii.length >= 3 && ascii.length == bytes.size) ascii else ""
            }
        }
    }

    fun buildCapabilityMatrix(services: List<DiscoveredService>): List<CapabilityProbeRow> {
        val svcByShort = services.associateBy { it.shortUuid }
        val vendorServices = services.filter { !it.isStandardSig }
        val vendorNotifyChars = services.flatMap { s ->
            s.characteristics.filter { !it.isStandardSig && (it.canNotify || it.canIndicate) }
        }
        val vendorWriteChars = services.flatMap { s ->
            s.characteristics.filter { !it.isStandardSig && it.canWrite }
        }

        fun sigRow(label: String, shortUuid: String): CapabilityProbeRow {
            val svc = svcByShort[shortUuid]
            return if (svc != null) {
                CapabilityProbeRow(
                    capability = label,
                    sigUuidHint = shortUuid,
                    statusLabel = "EXPOSED (SIG)",
                    evidence = "Found ${svc.characteristics.size} char(s) under ${svc.label}."
                )
            } else {
                CapabilityProbeRow(
                    capability = label,
                    sigUuidHint = shortUuid,
                    statusLabel = "NOT IN SIG",
                    evidence = if (vendorServices.isNotEmpty()) {
                        "No standard SIG service. Check ${vendorServices.size} vendor service(s) — to be discovered."
                    } else {
                        "Not exposed via standard SIG UUID."
                    }
                )
            }
        }

        val rows = mutableListOf(
            sigRow("Device Information", "0x180A"),
            sigRow("Battery Level", "0x180F"),
            sigRow("Current Time Sync", "0x1805"),
            sigRow("Heart Rate (Standard)", "0x180D"),
            sigRow("Temperature / Thermometer", "0x1809"),
            sigRow("Pulse Oximeter (SpO2)", "0x1822"),
            sigRow("Blood Pressure", "0x1810"),
            sigRow("Body Composition", "0x181B"),
            sigRow("Weight Scale", "0x181D"),
            sigRow("Glucose", "0x1808")
        )

        rows.add(
            CapabilityProbeRow(
                capability = "ECG Waveform / Raw PPG / Vendor Sensors",
                sigUuidHint = "Vendor Custom",
                statusLabel = "TO BE DISCOVERED",
                evidence = "No standard BLE SIG ECG service exists. Found ${vendorServices.size} vendor service(s), ${vendorNotifyChars.size} vendor notify/ind char(s), ${vendorWriteChars.size} vendor write char(s)."
            )
        )
        return rows
    }

    private fun printableAscii(bytes: ByteArray): String =
        bytes.toString(Charsets.UTF_8).replace(Regex("[^\\x20-\\x7E]"), "").trim().take(64)
}
