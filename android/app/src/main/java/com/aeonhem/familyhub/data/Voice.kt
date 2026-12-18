package com.aeonhem.familyhub.data

import org.json.JSONObject
import java.io.IOException

/** The server's usage limit (cooldown or daily cap). Not a passcode problem, so the saved token stays. */
class RateLimited(message: String) : IOException(message)

/** One voice request as the server reports it: status is "pending", "processing", "done" or "error". */
data class VoiceStatus(val status: String, val reply: String?, val actionSummary: String?) {
    val finished: Boolean get() = status == "done" || status == "error"

    companion object {
        fun parse(json: JSONObject) = VoiceStatus(
            status = json.getString("status"),
            reply = if (json.isNull("reply")) null else json.optString("reply"),
            actionSummary = if (json.isNull("action_summary")) null else json.optString("action_summary"),
        )
    }
}

/** Sends what a parent said to the house assistant through the family server. Call off the main thread. */
class VoiceClient(private val base: String = FAMILY_SERVER) {

    /** Returns the job id. */
    fun ask(token: String, person: String, text: String): String =
        JSONObject(call("POST", "/api/voice/ask", token, JSONObject().put("text", text).put("person", person)))
            .getString("id")

    fun status(token: String, id: String): VoiceStatus =
        VoiceStatus.parse(JSONObject(call("GET", "/api/voice/status/$id", token, null)))

    fun stop(token: String) {
        call("POST", "/api/voice/stop", token, JSONObject())
    }

    private fun call(method: String, path: String, token: String, body: JSONObject?) =
        callFamilyServer(method, path, token, body, "Voice assistant", base, rateLimited = true)
}
