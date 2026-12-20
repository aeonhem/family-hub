package com.aeonhem.familyhub

import com.aeonhem.familyhub.data.LiveVoiceEvent
import com.aeonhem.familyhub.data.buildLiveStartPayload
import com.aeonhem.familyhub.data.parseLiveVoiceEvent
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVoiceTest {
    @Test
    fun buildStartPayloadFormatsFields() {
        val raw = buildLiveStartPayload("tok-123", "Sally", true)
        val obj = JSONObject(raw)
        assertEquals("start", obj.getString("type"))
        assertEquals("tok-123", obj.getString("token"))
        assertEquals("Sally", obj.getString("person"))
        assertTrue(obj.getBoolean("autoMute"))
    }

    @Test
    fun parseLiveVoiceEventsHandlesKnownAndUnknownTypes() {
        assertEquals(LiveVoiceEvent.Ready, parseLiveVoiceEvent("""{"type":"ready"}"""))
        assertEquals(LiveVoiceEvent.State("speaking"), parseLiveVoiceEvent("""{"type":"state","state":"speaking"}"""))
        assertEquals(LiveVoiceEvent.TranscriptDelta("Hi"), parseLiveVoiceEvent("""{"type":"transcript_delta","delta":"Hi"}"""))
        assertEquals(LiveVoiceEvent.Action("Added dinner"), parseLiveVoiceEvent("""{"type":"action","summary":"Added dinner"}"""))
        assertEquals(
            LiveVoiceEvent.Ended("silence_timeout", "Closed after 20 seconds of silence."),
            parseLiveVoiceEvent("""{"type":"ended","reason":"silence_timeout","message":"Closed after 20 seconds of silence."}"""),
        )
        assertNull(parseLiveVoiceEvent("""{"type":"unknown"}"""))
        assertNull(parseLiveVoiceEvent("not-json"))
    }
}
