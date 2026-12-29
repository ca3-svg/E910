package com.example.core

import java.security.MessageDigest
import java.util.Locale

data class RawChunkPayload(
    val index: Int,
    val rawByteLength: Int,
    val base64Data: String,
    val sha256: String
)

object RawChunker {
    /** Strictly <= 128 KB raw bytes per Firestore chunk document (base64 expands ~33% to <= 171 KB). */
    const val MAX_CHUNK_RAW_BYTES = 128 * 1024

    private const val B64_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun toBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            val n = (b0 shl 16) or (b1 shl 8) or b2
            out.append(B64_ALPHABET[(n ushr 18) and 0x3F])
            out.append(B64_ALPHABET[(n ushr 12) and 0x3F])
            out.append(if (hasB1) B64_ALPHABET[(n ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) B64_ALPHABET[n and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    fun fromBase64(encoded: String): ByteArray {
        val clean = encoded.replace(Regex("\\s+"), "")
        if (clean.isEmpty()) return ByteArray(0)
        require(clean.length % 4 == 0) { "Invalid Base64 length: ${clean.length}" }
        val out = ArrayList<Byte>((clean.length / 4) * 3)
        var i = 0
        while (i < clean.length) {
            val ch0 = clean[i]
            val ch1 = clean[i + 1]
            val ch2 = clean[i + 2]
            val ch3 = clean[i + 3]
            val c0 = B64_ALPHABET.indexOf(ch0)
            val c1 = B64_ALPHABET.indexOf(ch1)
            require(c0 >= 0 && c1 >= 0) { "Invalid Base64 character in input" }
            val c2 = if (ch2 == '=') -1 else B64_ALPHABET.indexOf(ch2).also {
                require(it >= 0) { "Invalid Base64 character '$ch2'" }
            }
            val c3 = if (ch3 == '=') -1 else B64_ALPHABET.indexOf(ch3).also {
                require(it >= 0) { "Invalid Base64 character '$ch3'" }
            }
            require(!(c2 < 0 && c3 >= 0)) { "Invalid Base64 padding" }
            val n = (c0 shl 18) or (c1 shl 12) or (maxOf(0, c2) shl 6) or maxOf(0, c3)
            out.add(((n ushr 16) and 0xFF).toByte())
            if (c2 >= 0) out.add(((n ushr 8) and 0xFF).toByte())
            if (c3 >= 0) out.add((n and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }

    fun toHex(bytes: ByteArray, maxBytes: Int = bytes.size): String {
        if (bytes.isEmpty()) return ""
        val limit = minOf(bytes.size, maxBytes)
        val hex = bytes.take(limit).joinToString(" ") { "%02X".format(it) }
        return if (bytes.size > maxBytes) "$hex … (+${bytes.size - limit}B)" else hex
    }

    fun parseHex(input: String): ByteArray? {
        val cleaned = input.replace(Regex("[^0-9a-fA-F]"), "")
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        return ByteArray(cleaned.length / 2) { idx ->
            cleaned.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }

    /**
     * Masks raw BLE MAC addresses to keep diagnostic reports privacy-safe by default.
     * Example: "AA:BB:CC:DD:EE:FF" with label "E910" -> "E910-EEFF".
     */
    fun maskDeviceFingerprint(rawAddress: String?, aliasPrefix: String = "BLE"): String {
        val prefix = aliasPrefix.trim()
            .replace(Regex("[^A-Za-z0-9]"), "")
            .take(8)
            .ifEmpty { "BLE" }
            .uppercase(Locale.US)
        val hexOnly = rawAddress.orEmpty()
            .replace(Regex("[^0-9A-Fa-f]"), "")
            .uppercase(Locale.US)
        val suffix = if (hexOnly.length >= 4) hexOnly.takeLast(4) else "XXXX"
        return "$prefix-$suffix"
    }

    fun splitIntoChunks(
        bytes: ByteArray,
        maxChunkBytes: Int = MAX_CHUNK_RAW_BYTES
    ): List<RawChunkPayload> {
        require(maxChunkBytes in 1..MAX_CHUNK_RAW_BYTES)
        if (bytes.isEmpty()) {
            return listOf(
                RawChunkPayload(
                    index = 0,
                    rawByteLength = 0,
                    base64Data = "",
                    sha256 = sha256Hex(bytes)
                )
            )
        }
        val chunks = mutableListOf<RawChunkPayload>()
        var offset = 0
        var index = 0
        while (offset < bytes.size) {
            val end = minOf(offset + maxChunkBytes, bytes.size)
            val slice = bytes.copyOfRange(offset, end)
            chunks.add(
                RawChunkPayload(
                    index = index,
                    rawByteLength = slice.size,
                    base64Data = toBase64(slice),
                    sha256 = sha256Hex(slice)
                )
            )
            offset = end
            index++
        }
        return chunks
    }
}
