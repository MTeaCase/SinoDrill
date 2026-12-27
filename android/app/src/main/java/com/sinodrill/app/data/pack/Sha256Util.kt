package com.sinodrill.app.data.pack

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

object Sha256Util {
    const val STREAM_BUFFER_BYTES = 8 * 1024
    const val MAX_SHARD_SIZE_BYTES = 20L * 1024L * 1024L // 20 MB hard cap per shard (P1-22)

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun readAndVerify(
        inputStream: InputStream,
        expectedSha256Hex: String?,
        maxBytes: Long = MAX_SHARD_SIZE_BYTES
    ): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var total = 0L
        DigestInputStream(inputStream, md).use { dis ->
            while (true) {
                val read = dis.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw SecurityException("文件超出安全大小上限")
                }
                out.write(buffer, 0, read)
            }
        }
        verifyDigest(md.digest(), expectedSha256Hex)
        return out.toByteArray()
    }

    /**
     * Streams bytes directly to disk using an 8 KB buffer with synchronous SHA-256 hashing and
     * a strict byte ceiling, preventing heap OOM on large pack shards (P1-22).
     */
    fun streamAndVerifyToFile(
        inputStream: InputStream,
        targetFile: File,
        expectedSha256Hex: String?,
        maxBytes: Long = MAX_SHARD_SIZE_BYTES
    ): Long {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var total = 0L
        try {
            DigestInputStream(inputStream, md).use { dis ->
                FileOutputStream(targetFile).use { fos ->
                    while (true) {
                        val read = dis.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > maxBytes) {
                            throw SecurityException("分片文件超出安全大小上限")
                        }
                        fos.write(buffer, 0, read)
                    }
                    fos.flush()
                }
            }
            verifyDigest(md.digest(), expectedSha256Hex)
            return total
        } catch (t: Throwable) {
            if (targetFile.exists()) {
                targetFile.delete()
            }
            throw t
        }
    }

    private fun verifyDigest(digestBytes: ByteArray, expectedSha256Hex: String?) {
        if (expectedSha256Hex == null) return
        if (!Regex("^[0-9a-fA-F]{64}$").matches(expectedSha256Hex.trim())) {
            throw SecurityException("文件校验签名格式无效")
        }
        val actual = digestBytes.joinToString("") { "%02x".format(it) }
        if (!actual.equals(expectedSha256Hex.trim(), ignoreCase = true)) {
            throw SecurityException("文件完整性校验未通过")
        }
    }
}
