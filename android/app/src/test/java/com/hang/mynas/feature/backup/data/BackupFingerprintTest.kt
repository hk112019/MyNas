package com.hang.mynas.feature.backup.data

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFingerprintTest {
    @Test fun matchesExistingIndexAndLimitsReads() {
        for (size in listOf(0, 1, 8193, FINGERPRINT_SAMPLE_BYTES, FINGERPRINT_SAMPLE_BYTES + 50)) {
            val data = ByteArray(size) { it.toByte() }
            val sample = minOf(size, FINGERPRINT_SAMPLE_BYTES)
            val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(size.toLong()).array()
            val expected = MessageDigest.getInstance("SHA-256")
                .digest(header + data.copyOf(sample)).joinToString("") { "%02x".format(it) }
            val stream = object : ByteArrayInputStream(data) {
                override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(len, 37))
            }
            assertEquals(expected, fingerprintOf(stream, size.toLong()))
            assertEquals(size - sample, stream.available())
        }
    }

    @Test fun rejectsIncompleteSamplesAndClosesInput() {
        assertEquals("", fingerprintOf(byteArrayOf(1), 2L))
        for (size in listOf(-1L, 2L)) {
            var closed = false
            val stream = object : ByteArrayInputStream(byteArrayOf(1)) {
                override fun read(b: ByteArray, off: Int, len: Int) = 0
                override fun close() { closed = true }
            }
            assertEquals("", fingerprintOf(stream, size))
            assertTrue(closed)
        }
    }
}
