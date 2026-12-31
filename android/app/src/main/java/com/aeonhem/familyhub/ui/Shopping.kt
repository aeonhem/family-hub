package com.aeonhem.familyhub.ui

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aeonhem.familyhub.data.InFlight
import com.aeonhem.familyhub.data.NeedsPasscode
import com.aeonhem.familyhub.data.ShoppingClient
import com.aeonhem.familyhub.data.ShoppingItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// The family's Bring! shopping list, for Julian and Sally. The family server
// signs in to Bring!; this phone only needs the parents' passcode, like the lights.

data class ShoppingState(
    val linked: Boolean = false,
    val loading: Boolean = false,
    val list: String = "",
    val items: List<ShoppingItem> = emptyList(),
    val recent: List<ShoppingItem> = emptyList(),
    val error: String? = null,
) {
    /** Puts [item] back as it was after a change to it failed, whether it was moved or taken off. */
    fun restored(item: ShoppingItem): ShoppingState =
        if (items.any { it.id == item.id }) copy(items = items.map { if (it.id == item.id) item else it })
        else copy(items = items + item)

    /** Takes off one [item] that was shown early (it has no id yet) but never reached the list. */
    fun withoutPending(item: ShoppingItem): ShoppingState = copy(items = items - item)
}

class ShoppingViewModel(app: Application) : AndroidViewModel(app) {
    private val client = ShoppingClient()
    private val prefs = app.getSharedPreferences("familyhub", Context.MODE_PRIVATE)
    private val token: String? get() = prefs.getString("schoolToken", null)

    private val _state = MutableStateFlow(ShoppingState(linked = token != null))
    val state: StateFlow<ShoppingState> = _state

    /** [keepError] leaves a failed change's message up; reloading would wipe it before anyone read it. */
    fun refresh(keepError: Boolean = false) {
        val t = token ?: return _state.update { it.copy(linked = false) }
        viewModelScope.launch {
            _state.update { it.copy(linked = true, loading = true) }
            val result = withContext(Dispatchers.IO) { runCatching { client.list(t) } }
            result.onSuccess { l ->
                _state.update {
                    // Taps still on their way to Bring! aren't in this copy; the last of them reloads.
                    if (sending > 0) it.copy(loading = false)
                    else it.copy(loading = false, list = l.name, items = l.items, recent = l.recent, error = if (keepError) it.error else null)
                }
            }.onFailure { failed(it, keepError = keepError) }
        }
    }

    fun link(passcode: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            linkParents(getApplication(), passcode).onSuccess { refresh() }.onFailure { failed(it) }
        }
    }

    /** Shows the new item straight away (with no id until the list is read back from Bring!). */
    fun add(name: String, note: String = "", urgent: Boolean = false) {
        if (name.isBlank()) return
        val item = ShoppingItem("", name.trim(), note.trim(), urgent)
        _state.update { it.copy(items = it.items + item) }
        send("add ${item.name}", onResult = { ok -> if (!ok) _state.update { it.withoutPending(item) } }) { client.add(it, item.name, item.note, urgent) }
    }

    /** Moves an item between the Urgent and Everyday sections. */
    fun toggleUrgent(item: ShoppingItem) {
        if (item.id.isEmpty()) return
        val moved = item.copy(urgent = !item.urgent)
        _state.update { s -> s.copy(items = s.items.map { if (it.id == item.id) moved else it }) }
        change("move ${item.name}", item, moved) { client.setUrgent(it, item.id, moved.urgent) }
    }

    fun done(item: ShoppingItem) {
        if (item.id.isEmpty()) return
        takeOff(item)
        change("tick off ${item.name}", item, item, gone = true) { client.done(it, item.id) }
    }

    private fun takeOff(item: ShoppingItem) = _state.update { s -> s.copy(items = s.items.filter { it.id != item.id }) }

    private val inFlight = InFlight<ShoppingItem>()

    /** Sends a change to an item already on the list; a failure puts back what Bring! really has. */
    private fun change(what: String, before: ShoppingItem, after: ShoppingItem, gone: Boolean = false, call: (String) -> Unit) {
        if (token == null) return
        inFlight.start(before.id, before)
        send(what, onResult = { ok ->
            val real = inFlight.finish(before.id, after, ok)
            if (!ok) _state.update { it.restored(real) }
            else if (gone) takeOff(before) // again, in case an earlier failed move put it back
        }, call)
    }

    private val sends = Mutex() // quick taps reach Bring! in the order they were made
    private var sending = 0

    /** [what] finishes "Couldn't …" if it fails; [onResult] then puts the screen right, even with no internet. */
    private fun send(what: String, onResult: (Boolean) -> Unit, call: (String) -> Unit) {
        val t = token ?: return
        if (sending++ == 0) _state.update { it.copy(error = null) }
        viewModelScope.launch {
            val result = sends.withLock { withContext(Dispatchers.IO) { runCatching { call(t) } } }
            onResult(result.isSuccess)
            result.onFailure { failed(it, "Couldn't $what. ") }
            // One reload after the last tap, so items don't jump back while several are ticked off.
            if (--sending == 0) refresh(keepError = true)
        }
    }

    private fun failed(e: Throwable, what: String = "", keepError: Boolean = false) {
        if (e is NeedsPasscode) prefs.edit().remove("schoolToken").apply()
        _state.update {
            val old = if (keepError) it.error else null
            it.copy(loading = false, linked = token != null, error = old ?: (what + (e.message ?: "Couldn't reach Bring!")))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShoppingScreen(vm: ShoppingViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Fresh every time the app comes to the front, since the list also changes in the Bring! app.
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!s.linked) {
            LinkParents("Enter the parents' passcode once to see the shopping list here.", "Show the list",
                s.error, s.loading, vm::link)
            return@Column
        }
        s.error?.let { StatusText(it, Hub.MemoInk) }

        var name by rememberSaveable { mutableStateOf("") }
        var note by rememberSaveable { mutableStateOf("") }
        var urgent by rememberSaveable { mutableStateOf(false) }
        val add = { vm.add(name, note, urgent); name = ""; note = ""; urgent = false }
        HubCard {
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(60) },
                label = { Text("Add an item") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) add() }),
            )
            OutlinedTextField(
                value = note, onValueChange = { note = it.take(80) },
                label = { Text("Note, e.g. 2 litres (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) add() }),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Everyday", selected = !urgent) { urgent = false }
                Pill("Urgent", selected = urgent, urgent = true) { urgent = true }
            }
            Button(
                onClick = add, enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Hub.Teal),
            ) { Text(if (urgent) "Add to Urgent" else "Add to Everyday", fontWeight = FontWeight.Bold) }
        }

        // With no internet an empty list isn't "nothing to buy".
        val waiting = when {
            s.loading -> "Opening the shopping list…"
            s.error != null && s.items.isEmpty() -> "Couldn't load the list."
            else -> null
        }
        ShoppingSection("Urgent", Hub.Urgent, s.items.filter { it.urgent }, waiting ?: "Nothing urgent.", vm)
        ShoppingSection("Everyday", Hub.Ink, s.items.filter { !it.urgent }, waiting ?: "Nothing to buy. Nice.", vm)

        val onList = s.items.map { it.name.lowercase() }.toSet()
        val recent = s.recent.filter { it.name.lowercase() !in onList }
        if (recent.isNotEmpty()) {
            HubCard {
                Text("Bought recently", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Hub.Ink)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    recent.forEach { r -> Pill(r.name, selected = false) { vm.add(r.name, r.note) } }
                }
            }
        }
        TextButton(onClick = { vm.refresh() }, enabled = !s.loading) { Text(if (s.loading) "Checking…" else "Refresh") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShoppingSection(title: String, color: Color, items: List<ShoppingItem>, empty: String, vm: ShoppingViewModel) {
    // With large text the button would squeeze the item's name to nothing, so it goes underneath.
    val stacked = LocalDensity.current.fontScale > 1.1f
    HubCard {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = color)
            Text("${items.size} to buy", fontSize = 13.sp, color = Hub.Muted)
        }
        if (items.isEmpty()) Text(empty, color = Hub.Muted, fontSize = 14.sp)
        items.forEach { item ->
            key(item.id.ifEmpty { item.name }) {
                if (stacked) Column {
                    ShoppingRow(item) { vm.done(item) }
                    MoveButton(item, Modifier.padding(start = 30.dp), vm)
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    ShoppingRow(item, Modifier.weight(1f)) { vm.done(item) }
                    MoveButton(item, Modifier, vm)
                }
            }
        }
    }
}

@Composable
private fun MoveButton(item: ShoppingItem, modifier: Modifier, vm: ShoppingViewModel) {
    TextButton(
        onClick = { vm.toggleUrgent(item) }, enabled = item.id.isNotEmpty(),
        modifier = modifier.semantics { contentDescription = "Move ${item.name} to ${if (item.urgent) "Everyday" else "Urgent"}" },
    ) { Text(if (item.urgent) "Make everyday" else "Make urgent", fontSize = 13.sp) }
}

@Composable
private fun ShoppingRow(item: ShoppingItem, modifier: Modifier = Modifier, onDone: () -> Unit) {
    val warm = item.urgent && Hub.cinema
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // TalkBack reads the name and note inside, then what a tap does.
            .clickable(role = Role.Button, onClickLabel = "mark as bought", onClick = onDone),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(30.dp).background(Hub.Card, RoundedCornerShape(9.dp))
            .border(2.dp, if (warm) Hub.Urgent else Hub.Line, RoundedCornerShape(9.dp)))
        Column {
            Text(item.name, fontSize = 15.sp, color = if (warm) Hub.MemoInk else Hub.Ink)
            if (item.note.isNotBlank()) Text(item.note, fontSize = 12.sp, color = Hub.Muted)
        }
    }
}
