package com.aeonhem.familyhub.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aeonhem.familyhub.data.NeedsPasscode
import com.aeonhem.familyhub.data.VoiceClient
import com.aeonhem.familyhub.data.VoiceStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val POLL_SECONDS = 35

/** What the voice dialog is showing. */
private sealed interface VoiceUi {
    data object Closed : VoiceUi
    data object Link : VoiceUi
    data class Notice(val message: String) : VoiceUi
    data class Talk(val heard: String, val attempt: Int) : VoiceUi
}

/**
 * The Mic button for the header: a parent taps it, speaks to the phone, and the
 * house assistant (on the laptop by the TV) answers on the TV. Shown to Julian and Sally only.
 */
@Composable
fun VoiceButton(person: String) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("familyhub", Context.MODE_PRIVATE) }
    var ui by remember { mutableStateOf<VoiceUi>(VoiceUi.Closed) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
        if (heard.isNotEmpty()) ui = VoiceUi.Talk(heard, 0)
    }

    fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-AU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask the house assistant")
        }
        try {
            speech.launch(intent)
        } catch (_: ActivityNotFoundException) {
            ui = VoiceUi.Notice("This phone has no speech recognition. Install or enable the Google app, then try again.")
        }
    }

    IconButton(onClick = { if (prefs.getString("schoolToken", null) == null) ui = VoiceUi.Link else listen() }) {
        Icon(Icons.Outlined.Mic, contentDescription = "Ask the house assistant", tint = Hub.Muted)
    }

    when (val current = ui) {
        VoiceUi.Closed -> {}
        VoiceUi.Link -> LinkDialog(
            onLinked = { ui = VoiceUi.Closed; listen() },
            onDismiss = { ui = VoiceUi.Closed },
        )
        is VoiceUi.Notice -> AlertDialog(
            onDismissRequest = { ui = VoiceUi.Closed },
            confirmButton = { TextButton(onClick = { ui = VoiceUi.Closed }) { Text("OK") } },
            text = { Text(current.message) },
        )
        is VoiceUi.Talk -> TalkDialog(
            person = person,
            heard = current.heard,
            attempt = current.attempt,
            onAskAgain = { ui = VoiceUi.Closed; listen() },
            onNeedsLink = { ui = VoiceUi.Link },
            onClose = { ui = VoiceUi.Closed },
        )
    }
}

@Composable
private fun LinkDialog(onLinked: () -> Unit, onDismiss: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = {
            LinkParents("Enter the parents' passcode once to talk to the house assistant.", "Link this phone", error, loading) { code ->
                scope.launch {
                    loading = true
                    error = null
                    linkParents(app, code)
                        .onSuccess { onLinked() }
                        .onFailure { error = it.message ?: "Couldn't link this phone" }
                    loading = false
                }
            }
        },
    )
}

@Composable
private fun TalkDialog(
    person: String, heard: String, attempt: Int,
    onAskAgain: () -> Unit, onNeedsLink: () -> Unit, onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("familyhub", Context.MODE_PRIVATE) }
    val client = remember { VoiceClient() }
    val scope = rememberCoroutineScope()
    var line by remember(heard, attempt) { mutableStateOf("Sending...") }
    var result by remember(heard, attempt) { mutableStateOf<VoiceStatus?>(null) }
    var failed by remember(heard, attempt) { mutableStateOf(false) }

    LaunchedEffect(heard, attempt) {
        val token = prefs.getString("schoolToken", null) ?: return@LaunchedEffect onNeedsLink()
        try {
            val id = withContext(Dispatchers.IO) { client.ask(token, person, heard) }
            line = "Thinking..."
            repeat(POLL_SECONDS) {
                delay(1000)
                val st = withContext(Dispatchers.IO) { client.status(token, id) }
                if (st.finished) {
                    result = st
                    if (st.status == "error") failed = true
                    return@LaunchedEffect
                }
            }
            line = "No answer yet. Check that the laptop is on."
            failed = true
        } catch (e: NeedsPasscode) {
            prefs.edit().remove("schoolToken").apply()
            onNeedsLink()
        } catch (e: Exception) {
            // RateLimited and other IOExceptions: show the message, keep the saved token.
            line = e.message ?: "Couldn't reach the house assistant."
            failed = true
        }
    }

    val finished = result != null || failed
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("\"$heard\"", fontSize = 16.sp, fontWeight = FontWeight.Medium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val r = result
                Text(r?.reply ?: line, fontSize = 15.sp)
                r?.actionSummary?.takeIf { it.isNotBlank() }?.let { Text(it, color = Hub.Muted, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { scope.launch { stopTv(client, prefs) } }) { Text("Stop TV voice") }
                if (finished) TextButton(onClick = onAskAgain) { Text("Ask again") }
                TextButton(onClick = onClose) { Text("Close") }
            }
        },
    )
}

private suspend fun stopTv(client: VoiceClient, prefs: android.content.SharedPreferences) {
    val token = prefs.getString("schoolToken", null) ?: return
    withContext(Dispatchers.IO) { runCatching { client.stop(token) } }
}
