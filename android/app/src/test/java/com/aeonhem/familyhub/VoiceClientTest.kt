package com.aeonhem.familyhub

import com.aeonhem.familyhub.data.NeedsPasscode
import com.aeonhem.familyhub.data.RateLimited
import com.aeonhem.familyhub.data.VoiceStatus
import com.aeonhem.familyhub.data.familyServerError
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VoiceClientTest {
    @Test
    fun parsesADoneReplyWithAnAction() {
        val s = VoiceStatus.parse(JSONObject("""{"id":"a","status":"done","reply":"Pasta.","action_summary":"Added dinner"}"""))
        assertEquals(VoiceStatus("done", "Pasta.", "Added dinner"), s)
        assertTrue(s.finished)
    }

    @Test
    fun parsesPendingWithNullReply() {
        val s = VoiceStatus.parse(JSONObject("""{"id":"a","status":"pending","reply":null,"action_summary":null}"""))
        assertNull(s.reply)
        assertNull(s.actionSummary)
        assertFalse(s.finished)
    }

    @Test
    fun errorIsFinished() {
        val s = VoiceStatus.parse(JSONObject("""{"id":"a","status":"error","reply":"Timed out waiting for the assistant."}"""))
        assertTrue(s.finished)
        assertNull(s.actionSummary)
    }

    @Test
    fun voice429IsRateLimitedNotNeedsPasscode() {
        val e = familyServerError(429, """{"error":"Daily voice limit reached (40)."}""", "Voice", rateLimited = true)
        assertTrue(e is RateLimited)
        assertEquals("Daily voice limit reached (40).", e?.message)
    }

    @Test
    fun voice401And403NeedAPasscode() {
        assertTrue(familyServerError(401, "", "Voice", rateLimited = true) is NeedsPasscode)
        assertTrue(familyServerError(403, "", "Voice", rateLimited = true) is NeedsPasscode)
    }

    @Test
    fun otherCallersStillTreat429AsNeedsPasscode() {
        assertTrue(familyServerError(429, """{"error":"Too many tries."}""", "Lights") is NeedsPasscode)
    }

    @Test
    fun okAndServerErrors() {
        assertNull(familyServerError(200, "{}", "Voice", rateLimited = true))
        val e = familyServerError(502, "", "Voice", rateLimited = true)
        assertTrue(e is IOException && e !is NeedsPasscode && e !is RateLimited)
    }
}
