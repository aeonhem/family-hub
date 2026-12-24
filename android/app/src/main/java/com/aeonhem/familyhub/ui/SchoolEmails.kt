package com.aeonhem.familyhub.ui

import android.app.Application
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aeonhem.familyhub.data.InFlight
import com.aeonhem.familyhub.data.NeedsPasscode
import com.aeonhem.familyhub.data.SchoolEmail
import com.aeonhem.familyhub.data.SchoolMailClient
import com.aeonhem.familyhub.notify.MemoPush
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Arcadia school emails on the Today screen, for Julian and Sally. The family
// server reads Julian's Gmail; a swipe marks an email seen for both phones.

data class SchoolState(
    val linked: Boolean = false,
    val loading: Boolean = false,
    val new: List<SchoolEmail> = emptyList(),
    val seen: List<SchoolEmail> = emptyList(),
    val error: String? = null,
)

class SchoolViewModel(app: Application) : AndroidViewModel(app) {
    private val client = SchoolMailClient()
    private val prefs = app.getSharedPreferences("familyhub", Context.MODE_PRIVATE)
    // Read fresh each time: the Lights tab can enter the same passcode.
    private var token: String?
        get() = prefs.getString("schoolToken", null)
        set(value) = prefs.edit().putString("schoolToken", value).apply()

    private val _state = MutableStateFlow(SchoolState(linked = token != null))
    val state: StateFlow<SchoolState> = _state

    /** [keepError] leaves a failed swipe's message up; reloading would wipe it before anyone read it. */
    fun refresh(keepError: Boolean = false) {
        val t = token ?: return
        viewModelScope.launch {
            _state.update { it.copy(linked = true, loading = true) }
            val result = withContext(Dispatchers.IO) { runCatching { client.inbox(t) } }
            result.onSuccess { inbox ->
                _state.update { it.copy(loading = false, new = inbox.new, seen = inbox.seen, error = if (keepError) it.error else null) }
            }.onFailure { failed(it, keepError) }
        }
    }

    fun link(passcode: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = withContext(Dispatchers.IO) { runCatching { client.login(passcode.trim()) } }
            result.onSuccess { t ->
                token = t
                // The same passcode turns on memo push for this phone.
                MemoPush.register(getApplication<Application>())
                _state.update { it.copy(linked = true) }
                refresh()
            }.onFailure { failed(it) }
        }
    }

    fun setSeen(email: SchoolEmail, seen: Boolean) {
        val t = token ?: return
        // Move it straight away; the server write follows.
        inFlight.start(email.id, email)
        move(email, seen)
        viewModelScope.launch {
            val result = sends.withLock { withContext(Dispatchers.IO) { runCatching { client.setSeen(t, email.id, seen) } } }
            val real = inFlight.finish(email.id, email.copy(seen = seen), result.isSuccess)
            // Move it back here too: with no internet the reload fails as well.
            result.onFailure { move(real, real.seen); failed(it); refresh(keepError = true) }
        }
    }

    private val sends = Mutex() // quick taps reach the server in the order they were made
    private val inFlight = InFlight<SchoolEmail>()

    private fun move(email: SchoolEmail, seen: Boolean) = _state.update { s ->
        val new = s.new.filter { it.id != email.id }
        val old = s.seen.filter { it.id != email.id }
        val moved = listOf(email.copy(seen = seen))
        if (seen) s.copy(new = new, seen = (moved + old).sortedByDescending { it.date.atTime(it.time) })
        else s.copy(seen = old, new = (moved + new).sortedByDescending { it.date.atTime(it.time) })
    }

    private fun failed(e: Throwable, keepError: Boolean = false) {
        if (e is NeedsPasscode) token = null
        _state.update {
            val old = if (keepError) it.error else null
            it.copy(loading = false, linked = token != null, error = old ?: e.message ?: "Couldn't load school emails")
        }
    }
}

private val shortDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val clock = DateTimeFormatter.ofPattern("h:mma", Locale.ENGLISH)

private fun whenText(e: SchoolEmail): String {
    val t = e.time.format(clock).lowercase()
    return when (e.date) {
        LocalDate.now() -> t
        LocalDate.now().minusDays(1) -> "Yesterday $t"
        else -> e.date.format(shortDay)
    }
}

@Composable
fun SchoolEmailsCard(vm: SchoolViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Fresh every time the app comes to the front.
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    Column(
        Modifier.fillMaxWidth().background(Hub.Card, RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.School, null, tint = Hub.Teal, modifier = Modifier.size(18.dp))
                Text("Arcadia emails", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
            if (s.linked) {
                Text(
                    when {
                        s.loading && s.new.isEmpty() -> "Checking…"
                        s.error != null && s.new.isEmpty() -> "Couldn't check"
                        s.new.isEmpty() -> "All seen"
                        else -> "${s.new.size} new"
                    },
                    fontSize = 13.sp, color = Hub.Muted,
                )
            }
        }

        if (!s.linked) LinkSchool(s, vm) else SchoolLists(s, vm)
    }
}

@Composable
private fun SchoolLists(s: SchoolState, vm: SchoolViewModel) {
    var showSeen by rememberSaveable { mutableStateOf(false) }
    s.error?.let {
        StatusText(it, Hub.MemoInk)
        TextButton(onClick = { vm.refresh() }, enabled = !s.loading) { Text("Try again", color = Hub.TealText) }
    }
    if (s.new.isEmpty() && !s.loading && s.error == null) {
        Text("Nothing new from school.", color = Hub.Muted, fontSize = 14.sp)
    }
    if (s.new.isNotEmpty()) Text("Swipe an email away once you've read it, or tap it for Mark as seen.", color = Hub.Muted, fontSize = 12.sp)
    s.new.forEach { e -> key(e.id) { SwipeEmail(e, onSwiped = { vm.setSeen(e, true) }) } }

    if (s.seen.isNotEmpty()) {
        Text(
            (if (showSeen) "Hide seen" else "Seen (${s.seen.size})"),
            modifier = Modifier.clickable(role = Role.Button) { showSeen = !showSeen }.heightIn(min = 48.dp).wrapContentHeight(),
            color = Hub.TealText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        )
        if (showSeen) {
            s.seen.forEach { e ->
                key(e.id) {
                    EmailBody(e, faded = true) {
                        TextButton(onClick = { vm.setSeen(e, false) }) { Text("Move back to new") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeEmail(e: SchoolEmail, onSwiped: () -> Unit) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        if (it != SwipeToDismissBoxValue.Settled) { onSwiped(); true } else false
    })
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(Hub.TealSoft, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp),
                contentAlignment = if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.Check, null, tint = Hub.Teal)
                    Text("Seen", color = Hub.Teal, fontWeight = FontWeight.Bold)
                }
            }
        },
    ) {
        // A button too, for TalkBack and for anyone who finds swiping hard.
        EmailBody(e, faded = false) { TextButton(onClick = onSwiped) { Text("Mark as seen") } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmailBody(e: SchoolEmail, faded: Boolean, actions: @Composable () -> Unit = {}) {
    var open by rememberSaveable(e.id) { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (faded) Hub.Ground else Hub.MemoBg, RoundedCornerShape(14.dp))
            .clickable { open = !open }
            .padding(14.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("${e.from} · ${whenText(e)}", color = if (faded) Hub.Muted else Hub.MemoInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(e.subject, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Hub.Ink)
        Text(if (open) e.body else e.summary, fontSize = 14.sp, color = if (faded) Hub.Muted else Hub.Ink)
        if (open) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (e.link.isNotBlank()) TextButton(onClick = { uri.openUri(e.link) }) { Text("Open in Gmail") }
                actions()
            }
        } else if (faded) {
            actions()
        }
    }
}

@Composable
private fun LinkSchool(s: SchoolState, vm: SchoolViewModel) {
    var code by remember { mutableStateOf("") }
    Text("Enter the parents' passcode once to see today's school emails here.", color = Hub.Muted, fontSize = 14.sp)
    OutlinedTextField(
        value = code,
        onValueChange = { code = it },
        label = { Text("Parents' passcode") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    s.error?.let { StatusText(it, Hub.MemoInk) }
    Button(onClick = { vm.link(code) }, enabled = code.isNotBlank() && !s.loading) { Text("Show school emails") }
}
