package com.aeonhem.familyhub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class FamilyServerTest {

    /** Runs one call against a tiny server on this computer that sends [reply], and returns the failure. */
    private fun failureFor(reply: String): IOException {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    server.accept().use { s ->
                        val lines = s.getInputStream().bufferedReader()
                        while (!lines.readLine().isNullOrEmpty()) { /* the request's headers */ }
                        s.getOutputStream().write(reply.toByteArray())
                    }
                }
            }
            return failure("http://127.0.0.1:${server.localPort}")
        }
    }

    private fun failure(base: String): IOException {
        try {
            callFamilyServer("GET", "/api/shopping", null, null, "Shopping list", base)
        } catch (e: IOException) {
            return e
        }
        fail("expected the call to fail")
        throw AssertionError()
    }

    @Test
    fun noConnectionGivesAPlainMessageWithoutTheAddress() {
        // A port that was just closed, so nothing answers.
        val port = ServerSocket(0).use { it.localPort }
        val e = failure("http://127.0.0.1:$port")
        assertEquals(CANT_REACH_SERVER, e.message)
        assertFalse(e.message!!.contains("127.0.0.1"))
        assertFalse("must not clear the saved passcode", e is NeedsPasscode)
    }

    @Test
    fun theServersOwnMessageStillComesThrough() {
        val body = """{"error":"Bring! is down"}"""
        val e = failureFor("HTTP/1.1 502 Bad Gateway\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body")
        assertEquals("Bring! is down", e.message)
    }
}
