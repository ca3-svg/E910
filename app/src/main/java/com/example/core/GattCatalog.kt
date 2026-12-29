package com.example.core

import java.util.Locale

data class GattUuidInfo(
    val name: String,
    val isStandardSig: Boolean
)

/**
 * Standard Bluetooth SIG UUID lookup used strictly to classify what a device actually exposes
 * during discovery. Never assumes E910 or Veepoo support.
 */
object GattCatalog {

    private val standardServices = mapOf(
        "00001800" to "Generic Access",
        "00001801" to "Generic Attribute",
        "00001805" to "Current Time Service",
        "00001809" to "Health Thermometer",
        "0000180a" to "Device Information",
        "0000180d" to "Heart Rate",
        "0000180f" to "Battery Service",
        "00001810" to "Blood Pressure",
        "0000181b" to "Body Composition",
        "0000181d" to "Weight Scale",
        "00001822" to "Pulse Oximeter",
        "00001808" to "Glucose Service",
        "0000fe59" to "Nordic DFU Service (Reference)",
        "0000feea" to "Vendor Wearable Pattern 0xFEEA (Unverified)",
        "0000fee7" to "Vendor Wearable Pattern 0xFEE7 (Unverified)"
    )

    private val standardCharacteristics = mapOf(
        "00002a00" to "Device Name",
        "00002a01" to "Appearance",
        "00002a04" to "Peripheral Preferred Connection Params",
        "00002a05" to "Service Changed",
        "00002a19" to "Battery Level",
        "00002a1c" to "Temperature Measurement",
        "00002a18" to "Glucose Measurement",
        "00002a23" to "System ID",
        "00002a24" to "Model Number String",
        "00002a25" to "Serial Number String",
        "00002a26" to "Firmware Revision String",
        "00002a27" to "Hardware Revision String",
        "00002a28" to "Software Revision String",
        "00002a29" to "Manufacturer Name String",
        "00002a2a" to "IEEE 11073-20601 Regulatory Data",
        "00002a2b" to "Current Time",
        "00002a35" to "Blood Pressure Measurement",
        "00002a37" to "Heart Rate Measurement",
        "00002a38" to "Body Sensor Location",
        "00002a50" to "PnP ID",
        "00002a5e" to "PLX Spot-Check Measurement",
        "00002a5f" to "PLX Continuous Measurement",
        "00002a9c" to "Body Composition Measurement",
        "00002a9d" to "Weight Measurement",
        "00002aa6" to "Central Address Resolution"
    )

    private val standardDescriptors = mapOf(
        "00002900" to "Characteristic Extended Properties",
        "00002901" to "Characteristic User Description",
        "00002902" to "Client Characteristic Configuration (CCCD)",
        "00002903" to "Server Characteristic Configuration",
        "00002904" to "Characteristic Presentation Format",
        "00002905" to "Characteristic Aggregate Format"
    )

    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    fun classifyService(uuid: String): GattUuidInfo {
        val norm = uuid.lowercase(Locale.US)
        if (norm.startsWith("6e400001-b5a3-f393-e0a9-e50e24dcca9e")) {
            return GattUuidInfo("Nordic UART Service (Custom Serial — Unverified)", isStandardSig = false)
        }
        if (norm.endsWith("-0000-1000-8000-00805f9b34fb")) {
            val shortPrefix = norm.take(8)
            val label = standardServices[shortPrefix]
            if (label != null) {
                val isSig = !shortPrefix.startsWith("0000fe")
                return GattUuidInfo(label, isStandardSig = isSig)
            }
        }
        return GattUuidInfo("Unknown / Vendor-Specific", isStandardSig = false)
    }

    fun classifyCharacteristic(uuid: String): GattUuidInfo {
        val norm = uuid.lowercase(Locale.US)
        if (norm.startsWith("6e400002-b5a3-f393-e0a9-e50e24dcca9e")) {
            return GattUuidInfo("Nordic UART RX (Write — Unverified)", isStandardSig = false)
        }
        if (norm.startsWith("6e400003-b5a3-f393-e0a9-e50e24dcca9e")) {
            return GattUuidInfo("Nordic UART TX (Notify — Unverified)", isStandardSig = false)
        }
        if (norm.endsWith("-0000-1000-8000-00805f9b34fb")) {
            val shortPrefix = norm.take(8)
            val label = standardCharacteristics[shortPrefix]
            if (label != null) return GattUuidInfo(label, isStandardSig = true)
        }
        return GattUuidInfo("Unknown / Vendor-Specific", isStandardSig = false)
    }

    fun classifyDescriptor(uuid: String): String {
        val norm = uuid.lowercase(Locale.US)
        if (norm.endsWith("-0000-1000-8000-00805f9b34fb")) {
            standardDescriptors[norm.take(8)]?.let { return it }
        }
        return "Custom Descriptor"
    }

    fun shortUuid(uuid: String): String {
        val norm = uuid.lowercase(Locale.US)
        return if (norm.endsWith("-0000-1000-8000-00805f9b34fb") && norm.startsWith("0000")) {
            "0x${norm.substring(4, 8).uppercase(Locale.US)}"
        } else {
            uuid.uppercase(Locale.US)
        }
    }

    fun gattStatusLabel(status: Int): String = when (status) {
        0 -> "GATT_SUCCESS (0)"
        2 -> "GATT_READ_NOT_PERMITTED (2)"
        3 -> "GATT_WRITE_NOT_PERMITTED (3)"
        5 -> "GATT_INSUFFICIENT_AUTHENTICATION (5)"
        6 -> "GATT_REQUEST_NOT_SUPPORTED (6)"
        7 -> "GATT_INVALID_OFFSET (7)"
        8 -> "GATT_CONN_TIMEOUT (8)"
        13 -> "GATT_INVALID_ATTRIBUTE_LENGTH (13)"
        15 -> "GATT_INSUFFICIENT_ENCRYPTION (15)"
        19 -> "GATT_CONN_TERMINATE_PEER_USER (19)"
        22 -> "GATT_CONN_TERMINATE_LOCAL_HOST (22)"
        133 -> "GATT_ERROR (133)"
        257 -> "GATT_FAILURE (257)"
        else -> "GATT_STATUS_$status ($status)"
    }

    fun bondStateLabel(bondState: Int): String = when (bondState) {
        12 -> "BONDED"
        11 -> "BONDING"
        10 -> "UNPAIRED"
        else -> "UNKNOWN ($bondState)"
    }

    fun deviceTypeLabel(type: Int): String = when (type) {
        1 -> "Classic BR/EDR"
        2 -> "Low Energy (BLE)"
        3 -> "Dual (Classic + LE)"
        else -> "Unknown ($type)"
    }

    fun phyLabel(phy: Int): String = when (phy) {
        1 -> "1M PHY"
        2 -> "2M PHY"
        3 -> "Coded PHY"
        else -> "Unknown ($phy)"
    }
}
