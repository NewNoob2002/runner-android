package com.wycstudios.runner.android.services.update

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

object Sha256SumsParser {
    const val MAX_CHECKSUMS_BYTES: Int = 64 * 1024
    private const val HEX_DIGEST_LENGTH = 64
    private val CHECKSUM_LINE = Regex("^([0-9a-fA-F]{64})[ \\t]+\\*?(.+)$")

    fun findExpectedSha256(checksumsText: String, targetFileName: String): String? {
        if (targetFileName.isBlank()) return null
        if (checksumsText.toByteArray(Charsets.UTF_8).size > MAX_CHECKSUMS_BYTES) return null

        for (rawLine in checksumsText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val match = CHECKSUM_LINE.matchEntire(line) ?: continue
            val hash = match.groupValues[1]
            val parsedName = match.groupValues[2].trim().removePrefix("./")
            if (parsedName.contains('/') || parsedName.contains('\\')) continue
            if (parsedName == targetFileName) {
                return hash.lowercase(Locale.US)
            }
        }
        return null
    }

    fun constantTimeHexEquals(expectedHex: String, actualHex: String): Boolean {
        val expectedBytes = decodeHexDigest(expectedHex) ?: return false
        val actualBytes = decodeHexDigest(actualHex) ?: return false
        var diff = 0
        for (i in expectedBytes.indices) {
            diff = diff or (expectedBytes[i].toInt() xor actualBytes[i].toInt())
        }
        return diff == 0
    }

    fun computeFileSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { b ->
            String.format(Locale.US, "%02x", b.toInt() and 0xFF)
        }
    }

    private fun decodeHexDigest(raw: String): ByteArray? {
        val trimmed = raw.trim()
        if (trimmed.length != HEX_DIGEST_LENGTH) return null
        val out = ByteArray(HEX_DIGEST_LENGTH / 2)
        for (i in out.indices) {
            val hi = hexNibble(trimmed[i * 2])
            val lo = hexNibble(trimmed[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexNibble(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }
}
