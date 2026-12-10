package com.sinodrill.app.data.pack

import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

object Sha256Util {
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun readAndVerify(inputStream: InputStream, expectedSha256Hex: String?): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = DigestInputStream(inputStream, md).use { it.readBytes() }
        if (expectedSha256Hex != null) {
            val actual = md.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expectedSha256Hex, ignoreCase = true)) {
                throw SecurityException(
                    "SHA-256 校验失败：期望 $expectedSha256Hex，实际 $actual"
                )
            }
        }
        return bytes
    }
}
