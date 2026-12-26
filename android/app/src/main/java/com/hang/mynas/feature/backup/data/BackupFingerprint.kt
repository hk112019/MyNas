package com.hang.mynas.feature.backup.data

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.security.MessageDigest

/** 内容指纹采样长度：只读文件头部，避免对大视频做全量哈希。 */
internal const val FINGERPRINT_SAMPLE_BYTES = 128 * 1024

private const val BUFFER_BYTES = 8 * 1024

/**
 * 内容指纹 = SHA-256(文件长度 + 头部最多 128KB 内容)。
 *
 * 只认内容不认时间戳：照片被复制、修改时间变化、重装应用导致同步记录丢失时，
 * 同一份文件仍得到相同指纹，可用于判定「NAS 上已经有一份」并主动跳过。
 */
internal fun fingerprintOf(input: InputStream?, size: Long): String {
    if (input == null) return ""
    return try {
        input.use { stream ->
            if (size < 0L) return ""
            val digest = MessageDigest.getInstance("SHA-256")
            val length = ByteArray(8)
            repeat(8) { index -> length[index] = (size ushr (8 * index)).toByte() }
            digest.update(length)
            val buffer = ByteArray(BUFFER_BYTES)
            var remaining = minOf(size, FINGERPRINT_SAMPLE_BYTES.toLong())
            while (remaining > 0) {
                val count = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (count <= 0) return ""
                digest.update(buffer, 0, count)
                remaining -= count
            }
            val hex = "0123456789abcdef"
            buildString(64) {
                for (byte in digest.digest()) {
                    val value = byte.toInt() and 0xff
                    append(hex[value ushr 4])
                    append(hex[value and 15])
                }
            }
        }
    } catch (_: Exception) {
        ""
    }
}

/** 从已读取的头部字节计算指纹，size 必须是文件完整长度。 */
internal fun fingerprintOf(bytes: ByteArray, size: Long): String =
    fingerprintOf(ByteArrayInputStream(bytes), size)
