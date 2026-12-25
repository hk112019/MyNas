package com.hang.mynas.network

import com.hang.mynas.domain.DsmErrorKind
import com.hang.mynas.domain.DsmFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkAddressTest {
    @Test
    fun `local ip keeps explicit http scheme and custom port`() {
        val parsed = NasAddressParser.parse("http://192.168.50.29", 52307)
        assertEquals("http", parsed.scheme)
        assertEquals("192.168.50.29", parsed.host)
        assertEquals(52307, parsed.port)
        assertEquals(NasAddressKind.DIRECT, parsed.kind)
    }

    @Test
    fun `https direct address keeps https`() {
        val parsed = NasAddressParser.parse("https://192.168.50.29", 52307)
        assertEquals("https", parsed.scheme)
        assertEquals(52307, parsed.port)
    }

    @Test
    fun `public domain still rejects cleartext http`() {
        val error = runCatching { NasAddressParser.parse("http://nas.example.com", 5000) }.exceptionOrNull()
        assertTrue(error is DsmFailure)
        assertEquals(DsmErrorKind.INSECURE_ADDRESS, (error as DsmFailure).kind)
    }

    @Test
    fun `local network host detection covers private ranges`() {
        listOf("192.168.50.29", "10.0.0.5", "172.16.3.4", "127.0.0.1", "nas.local", "localhost")
            .forEach { assertTrue("$it should be local", isLocalNetworkHost(it)) }
        listOf("8.8.8.8", "nas.example.com", "172.32.1.1").forEach {
            assertTrue("$it should not be local", !isLocalNetworkHost(it))
        }
    }
}
