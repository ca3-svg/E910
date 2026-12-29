package com.example.data

data class DueDiligenceQuestion(
    val number: Int,
    val category: String,
    val question: String,
    val requiredForGate: Boolean
)

data class ProtocolComparisonRow(
    val dimension: String,
    val quickManual: String,
    val veepooSdkNote: String,
    val veepooMqttNote: String,
    val riskFlag: String? = null
)

object E910ReferenceData {

    val decisionRuleSummary =
        "Keep E910 band integration unverified and OFF until unit identity, SDK checksum/version, offline/local vs. network behavior, field/timestamp specs, location behavior, and owner approval are established."

    // Grounded in e910-supplier-due-diligence_ee330cdc.md (21 draft items)
    val checklistQuestions: List<DueDiligenceQuestion> = listOf(
        DueDiligenceQuestion(1, "Identity & Hardware", "Exact model number, manufacturer name, hardware revision, and firmware version printed/exposed on the shipped unit.", true),
        DueDiligenceQuestion(2, "Identity & Hardware", "Confirm whether the unit uses a Veepoo chipset/protocol or a different OEM firmware despite 'G Band' branding.", true),
        DueDiligenceQuestion(3, "Identity & Hardware", "Confirm side/back electrode materials, optical LED wavelengths (green/red), and temperature sensor specs.", false),
        DueDiligenceQuestion(4, "Companion App", "Official package name, publisher, and APK checksum for the recommended 'G Band' Android app.", true),
        DueDiligenceQuestion(5, "Companion App", "Data retention, deletion, export, and cloud-server hosting jurisdiction for the companion app.", true),
        DueDiligenceQuestion(6, "Companion App", "Confirm whether G Band operates completely offline or requires account creation and background cloud uploads.", true),
        DueDiligenceQuestion(7, "SDK & Protocol", "Official SDK download URL, license terms, version number, and SHA-256 checksum for any Android AAR/SDK.", true),
        DueDiligenceQuestion(8, "SDK & Protocol", "Confirm whether BLE interaction requires proprietary AAR binaries (e.g., vpbluetooth/vpprotocol) or documents an open GATT spec.", true),
        DueDiligenceQuestion(9, "SDK & Protocol", "Document exact packet checksum/CRC rules, byte ordering, and firmware compatibility matrix.", false),
        DueDiligenceQuestion(10, "Network & Privacy", "Confirm whether the device contains cellular/4G hardware, SIM/ICCID, or configurable MQTT broker credentials.", true),
        DueDiligenceQuestion(11, "Network & Privacy", "Verify whether any background telemetry, crash reporting, or third-party analytics SDK runs in firmware or app.", true),
        DueDiligenceQuestion(12, "Network & Privacy", "Confirm TLS/encryption, client authentication, and password handling for any server-configured data channel.", true),
        DueDiligenceQuestion(13, "Location & Sensors", "Confirm whether GPS/GNSS, WiFiScan, or cell-tower base-station positioning exists or can be remotely triggered.", true),
        DueDiligenceQuestion(14, "Location & Sensors", "Document how raw PPG, accelerometer, and optical sensor channels are buffered, sampled, or uploaded.", false),
        DueDiligenceQuestion(15, "Data Fields & Units", "Exact field definitions, units, scale factors, and valid ranges for HR, SpO2, temperature, sleep, ECG, and body composition.", true),
        DueDiligenceQuestion(16, "Data Fields & Units", "Clarify which metrics are direct raw readings vs. proprietary estimates (and which require calibration).", true),
        DueDiligenceQuestion(17, "Data Fields & Units", "Confirm timestamp format, UTC vs. local time storage, timezone offset handling, and DST behavior.", true),
        DueDiligenceQuestion(18, "Clinical Claims", "Written confirmation that the unit is consumer wellness only and NOT a cleared medical/diagnostic device.", true),
        DueDiligenceQuestion(19, "Clinical Claims", "Independent validation summaries or stated error margins for temperature, body composition, and ECG claims.", false),
        DueDiligenceQuestion(20, "Support & Lifecycle", "Firmware update mechanism, signing verification, rollback behavior, and end-of-life security notice period.", false),
        DueDiligenceQuestion(21, "Owner Approval", "Explicit owner review and sign-off after unit photos, checksums, privacy review, and test capture are verified.", true)
    )

    // Side-by-side comparison grounded in attached manual, README_EN, Veepoo SDK API, and MQTT V1.16 PDF
    val comparisonRows: List<ProtocolComparisonRow> = listOf(
        ProtocolComparisonRow(
            dimension = "Identity / Manufacturer",
            quickManual = "Generic 'Smartband Quick Instruction Manual'; names 'G Band' app only. No E910 model, OEM, HW rev, or firmware.",
            veepooSdkNote = "HBandSDK / Android_Ble_SDK (cooperative customers). Not proven compatible with E910.",
            veepooMqttNote = "Shenzhen Weiyipo Tech MQTT V1.16 (machine-translated). Different named manufacturer — reference only."
        ),
        ProtocolComparisonRow(
            dimension = "Connectivity & Auth",
            quickManual = "BLE 5.3+, Android 8.0+.",
            veepooSdkNote = "Sequential BLE via VPOperateManager; requires proprietary AARs (vpbluetooth, vpprotocol, JieLi/Bluetrum, Nordic mcumgr).",
            veepooMqttNote = "MQTT 3.1.1 over server host/port/user/pass configured via BLE (0xCA) + clientId = MAC_DeviceNumber. Default QoS0 hex.",
            riskFlag = "0xCA exposes configurable 4G server IP, port, username & upload interval."
        ),
        ProtocolComparisonRow(
            dimension = "Location Reporting",
            quickManual = "Not mentioned in quick manual.",
            veepooSdkNote = "Sport/motion reference structures; unit support depends on EFunctionStatus flags.",
            veepooMqttNote = "Documents 0xC3 real-time GPS lat/lon/alt and 0xC9 WiFiScan AP MAC/RSSI + LTE cell-tower base-station data.",
            riskFlag = "High privacy risk if enabled: 0xC3 GPS & 0xC9 WiFi/cell positioning."
        ),
        ProtocolComparisonRow(
            dimension = "Raw Sensor Streaming",
            quickManual = "Lists side/back electrodes, green/red LEDs, temp sensor.",
            veepooSdkNote = "Documents OriginData/OriginData3, ECG waveform, GSR, MiniCheckup, etc. (unverified for E910).",
            veepooMqttNote = "0xCE control / 0xE8 upload of TLV 0xB0/0xB1 raw 50 Hz accel & 4-ch green PPG every 5 min over 4G MQTT.",
            riskFlag = "0xCE/0xE8 can remotely toggle raw 50 Hz sensor capture."
        ),
        ProtocolComparisonRow(
            dimension = "Health Metrics & Claims",
            quickManual = "Steps, distance, kcal, HR, sleep, ECG, body comp, temp, SpO2. Explicitly states NOT a medical device.",
            veepooSdkNote = "Includes blood component/glucose/BP/ECG diagnosis structs in reference API — treat strictly as unvalidated estimates.",
            veepooMqttNote = "5-min daily summary blocks (0xB1–0xC5), ECG B8 '32 disease risks', body composition BMI/fat/muscle/BMR.",
            riskFlag = "Never treat device-estimated risks or blood fields as clinical facts."
        ),
        ProtocolComparisonRow(
            dimension = "Timestamps & Timezone",
            quickManual = "Not specified.",
            veepooSdkNote = "Date/day offsets and local device clock assumptions vary by protocol version.",
            veepooMqttNote = "Device info includes UTC offset in minutes; daily blocks use day offset 0/1/2 + 5-min index.",
            riskFlag = "Risk of timezone drift across travel or DST changes."
        )
    )

    val referenceSources = listOf(
        "E910 Quick Manual Transcription (G Band)",
        "E910 Supplier Due-Diligence Draft (Besteye HK / Shenzhen Besteye)",
        "Personal AI Health Coach Charter",
        "Veepoo Android BLE SDK README & API Ref (Unverified for E910)",
        "Veepoo MQTT Protocol V1.16 PDF (81 pp., Reference Only)"
    )
}
