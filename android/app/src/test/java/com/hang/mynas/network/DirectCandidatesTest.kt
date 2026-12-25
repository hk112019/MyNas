package com.hang.mynas.network

import com.hang.mynas.core.model.ConnectionRoute
import com.hang.mynas.domain.NasProfile
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectCandidatesTest {
    private fun profile(address: String, port: Int = 52307) = NasProfile(
        id = "local",
        name = "nas",
        address = address,
        username = "xiaoheng",
        port = port,
    )

    @Test
    fun `user address stays first then alternate scheme and DSM default ports`() {
        val parsed = NasAddressParser.parse("https://192.168.50.29", 52307)
        val candidates = directCandidates(profile("https://192.168.50.29"), parsed)
        assertEquals("https://192.168.50.29", candidates.first().address)
        assertEquals(52307, candidates.first().port)
        assertEquals("http://192.168.50.29", candidates[1].address)
        assertEquals(52307, candidates[1].port)
        assertTrue(candidates.any { it.address == "https://192.168.50.29" && it.port == 5001 })
        assertTrue(candidates.any { it.address == "http://192.168.50.29" && it.port == 5000 })
        assertEquals(candidates.size, candidates.distinctBy { it.address to it.port }.size)
    }

    @Test
    fun `public domain never falls back to cleartext`() {
        val parsed = NasAddressParser.parse("https://nas.example.com", 52307)
        val candidates = directCandidates(profile("https://nas.example.com"), parsed)
        assertEquals(1, candidates.size)
        assertEquals("https", schemeOf(candidates.single().address))
        assertEquals(52307, candidates.single().port)
    }

    @Test
    fun `local HTTPS failure automatically retries same port over HTTP`() = runBlocking {
        val seen = mutableListOf<Request>()
        val api = DsmApiClient(
            OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                seen += request
                if (request.url.scheme == "https") throw IOException("synthetic TLS failure")
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(
                        """{"success":true,"data":{"SYNO.API.Info":{"path":"entry.cgi","minVersion":1,"maxVersion":1}}}"""
                            .toResponseBody("application/json".toMediaType())
                    ).build()
            }.build()
        )
        val connected = DsmConnectionResolver(api).discover(profile("https://192.168.50.29"))
        assertEquals("http://192.168.50.29", connected.profile.address)
        assertEquals(52307, connected.profile.port)
        assertEquals(ConnectionRoute.LOCAL_DIRECT, connected.route)
        assertEquals("https", schemeOf(seen.first().url.toString()))
        assertEquals("http", schemeOf(seen.last().url.toString()))
    }

    private fun schemeOf(value: String): String = value.substringBefore("://")
}
