package com.example.core

import java.util.Locale

enum class BleScanFilterMode(val label: String) {
    TARGET_MAC("Target MAC"),
    BAND_LIKELY("Bands / E910"),
    STRONG_SIGNAL("Strong Signal"),
    ALL("All Devices")
}

object BleFilterHelper {
    const val DEFAULT_TARGET_MAC = "21:BE:96:99:46:B4"
    const val STRONG_RSSI_THRESHOLD_DBM = -78

    private val MAC_REGEX = Regex("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$")

    private val bandNameHints = listOf(
        "e910", "gband", "g-band", "g band", "band", "watch", "smart",
        "hband", "h-band", "vp", "fit", "ring", "ecg", "ppg", "bio", "wear"
    )

    private val knownHealthServicePrefixes = setOf(
        "0000180a", "0000180d", "0000180f", "00001809",
        "00001810", "0000181b", "0000181d", "00001822",
        "0000feea", "0000fee7", "6e400001"
    )

    fun normalizeMac(input: String): String {
        val hex = input.uppercase(Locale.US).replace(Regex("[^0-9A-F]"), "")
        if (hex.length != 12) return input.trim().uppercase(Locale.US)
        return hex.chunked(2).joinToString(":")
    }

    fun isValidMac(input: String): Boolean {
        val normalized = normalizeMac(input)
        return MAC_REGEX.matches(normalized)
    }

    fun isTargetMacMatch(deviceAddress: String, targetMacInput: String): Boolean {
        val target = normalizeMac(targetMacInput)
        if (!MAC_REGEX.matches(target)) return false
        return normalizeMac(deviceAddress) == target
    }

    fun isLikelyBandOrHealthDevice(
        name: String,
        address: String,
        targetMacInput: String,
        advertisedServiceUuids: List<String> = emptyList()
    ): Boolean {
        if (isTargetMacMatch(address, targetMacInput)) return true
        val lower = name.lowercase(Locale.US).trim()
        if (lower.isNotEmpty() && lower != "unnamed ble device") {
            if (bandNameHints.any { lower.contains(it) }) return true
        }
        return advertisedServiceUuids.any { uuid ->
            val norm = uuid.lowercase(Locale.US)
            knownHealthServicePrefixes.any { norm.startsWith(it) }
        }
    }

    fun matchesFilter(
        device: ScannedBleDevice,
        mode: BleScanFilterMode,
        targetMacInput: String,
        rssiThresholdDbm: Int = STRONG_RSSI_THRESHOLD_DBM
    ): Boolean {
        // Always show exact target MAC match regardless of RSSI/name filters
        if (isTargetMacMatch(device.address, targetMacInput)) return true
        return when (mode) {
            BleScanFilterMode.TARGET_MAC -> false
            BleScanFilterMode.BAND_LIKELY -> isLikelyBandOrHealthDevice(
                name = device.name,
                address = device.address,
                targetMacInput = targetMacInput,
                advertisedServiceUuids = device.advertisedServiceUuids
            )
            BleScanFilterMode.STRONG_SIGNAL -> device.rssi >= rssiThresholdDbm
            BleScanFilterMode.ALL -> true
        }
    }

    fun sortDevices(
        devices: List<ScannedBleDevice>,
        targetMacInput: String
    ): List<ScannedBleDevice> {
        return devices.sortedWith(
            compareByDescending<ScannedBleDevice> { isTargetMacMatch(it.address, targetMacInput) }
                .thenByDescending { it.isBonded }
                .thenByDescending {
                    isLikelyBandOrHealthDevice(
                        it.name,
                        it.address,
                        targetMacInput,
                        it.advertisedServiceUuids
                    )
                }
                .thenByDescending { it.rssi }
        )
    }

    fun formatManufacturerDataHex(companyId: Int, bytes: ByteArray): String {
        val idHex = "0x%04X".format(Locale.US, companyId and 0xFFFF)
        val payload = RawChunker.toHex(bytes, maxBytes = 24)
        return "$idHex: $payload".trim()
    }
}
