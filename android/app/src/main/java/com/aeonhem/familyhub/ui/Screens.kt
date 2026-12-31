package com.aeonhem.familyhub.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.aeonhem.familyhub.data.Item
import com.aeonhem.familyhub.data.Kind
import com.aeonhem.familyhub.data.Weather
import com.aeonhem.familyhub.data.WeatherSource
import com.aeonhem.familyhub.data.alertsCardHidden
import com.aeonhem.familyhub.data.choresFor
import com.aeonhem.familyhub.data.dinnerDays
import com.aeonhem.familyhub.data.memoDay
import com.aeonhem.familyhub.data.tickedThisWeek
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val timeFmt = DateTimeFormatter.ofPattern("h:mma", Locale.ENGLISH)
private fun LocalTime.pretty() = format(timeFmt).lowercase()
private fun dayShort(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH))

// ---------- Today ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(s: HubState, vm: HubViewModel) {
    val today = LocalDate.now()
    val dinner = s.items.firstOrNull { it.kind == Kind.DINNER && it.covers(today) }
    val chores = choresFor(s.items) { it.covers(today) }
    // Anything not over yet, so a Mon-Fri camp shows every day it runs.
    val now = System.currentTimeMillis()
    val comingUp = s.items.filter {
        it.kind == Kind.EVENT && it.date <= today.plusDays(7) &&
            (if (it.allDay) it.endDate >= today else it.end > now)
    }.take(5)
    val memo = s.items.filter { it.kind == Kind.MEMO && it.date >= today.minusDays(7) }.maxByOrNull { it.start ?: it.date.atStartOfDay() }
    var editing by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        WeatherCard(s.weather, s.weatherFailed)
        if (s.parent) SchoolEmailsCard()

        Column(
            Modifier
                .fillMaxWidth()
                .dinnerPanel()
                .clickable(role = Role.Button) { editing = true }
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Restaurant, null, tint = Hub.DinnerAccent, modifier = Modifier.size(16.dp))
                Text(
                    "Dinner tonight" + (dinner?.start?.let { " · ${it.toLocalTime().pretty()}" } ?: ""),
                    color = Hub.DinnerAccent, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                )
            }
            Text(dinner?.title ?: "Not planned yet", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Text(
                dinner?.cook?.let { "$it is cooking" } ?: if (dinner == null) "Tap to plan it" else "Tap to edit",
                color = Hub.DinnerAccent, fontSize = 14.sp,
            )
        }

        HubCard {
            val done = chores.count { it.done }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Chores today", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("$done of ${chores.size} done", fontSize = 13.sp, color = Hub.Muted)
            }
            ProgressBar(if (chores.isEmpty()) 0f else done.toFloat() / chores.size)
            if (chores.isEmpty()) Text("Nothing to do today.", color = Hub.Muted, fontSize = 14.sp)
            chores.forEach { ChoreRow(it, today, onToggle = { vm.toggleChore(it) }) }
        }

        MemoAlertsCard()

        if (comingUp.isNotEmpty()) {
            HubCard {
                Text("Coming up", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                comingUp.forEach { e ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        val whenText = when {
                            e.date == today && !e.allDay -> e.start!!.toLocalTime().pretty()
                            e.covers(today) -> "Today"
                            else -> dayShort(e.date)
                        }
                        Text(whenText, Modifier.widthIn(min = 60.dp), color = Hub.TealText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(e.title, fontSize = 15.sp)
                    }
                }
            }
        }

        if (memo != null) {
            Row(
                Modifier.fillMaxWidth().hubPanel(fill = Hub.MemoBg).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.Campaign, null, tint = Hub.MemoInk)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Latest memo · ${memoMeta(memo)}", color = Hub.MemoInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(memo.title, fontSize = 15.sp, color = Hub.Ink)
                }
            }
        }
    }

    if (editing) DinnerDialog(today, dinner, s, vm, onDismiss = { editing = false }) { date, time, meal, cook ->
        vm.saveDinner(dinner, date, time, meal, cook); editing = false
    }
}

@Composable
private fun WeatherCard(w: Weather?, failed: Boolean) {
    HubCard {
        if (w == null) {
            Text("Weather · ${WeatherSource.PLACE}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                if (failed) "Can't get the weather right now. It'll try again soon." else "Checking the weather…",
                color = Hub.Muted, fontSize = 14.sp,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(w.icon, fontSize = 34.sp)
                Column(Modifier.weight(1f)) {
                    Text("${w.temp.roundToInt()}°  ${w.label}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("${w.place} · feels like ${w.feelsLike.roundToInt()}°", color = Hub.Muted, fontSize = 13.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("${w.high.roundToInt()}° / ${w.low.roundToInt()}°", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    w.rainChance?.let { Text("Rain $it%", color = Hub.TealText, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                }
            }
            val at = Instant.ofEpochMilli(w.fetchedAt).atZone(ZoneId.systemDefault()).toLocalTime()
            Text("Updated ${at.pretty()}", color = Hub.Muted, fontSize = 11.sp)
        }
    }
}

// ---------- Dinner ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DinnerScreen(s: HubState, vm: HubViewModel) {
    val today = LocalDate.now()
    val week = dinnerDays(today)
    var editingDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (s.favourites.isNotEmpty()) {
            val tomorrow = today.plusDays(1)
            Text("Favourites · tap to set ${dayShort(tomorrow)}'s dinner", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s.favourites.forEach { meal ->
                    AssistChip(
                        onClick = { vm.setFavouriteDinner(tomorrow, meal) },
                        label = { Text(meal) },
                    )
                }
            }
        }
        week.forEach { day ->
            val dinner = s.items.firstOrNull { it.kind == Kind.DINNER && it.date == day }
            Row(
                Modifier
                    .fillMaxWidth()
                    .hubPanel(16.dp)
                    .then(if (day == today) Modifier.border(2.dp, Hub.Teal, RoundedCornerShape(if (Hub.cinema) 22.dp else 16.dp)) else Modifier)
                    .clickable(role = Role.Button) { editingDay = day }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.widthIn(min = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dayShort(day).uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Hub.Muted)
                    Text(day.dayOfMonth.toString(), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Column {
                    Text(dinner?.title ?: "Not planned yet", fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        color = if (dinner == null) Hub.Muted else Hub.Ink)
                    val detail = listOfNotNull(dinner?.cook, dinner?.start?.toLocalTime()?.pretty(), if (day == today) "tonight" else null)
                    Text(if (dinner == null) "Tap to add" else detail.joinToString(" · "), fontSize = 12.sp, color = Hub.Muted)
                }
            }
        }
    }

    editingDay?.let { day ->
        val existing = s.items.firstOrNull { it.kind == Kind.DINNER && it.date == day }
        DinnerDialog(day, existing, s, vm, onDismiss = { editingDay = null }) { date, time, meal, cook ->
            vm.saveDinner(existing, date, time, meal, cook); editingDay = null
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DinnerDialog(
    day: LocalDate, existing: Item?, s: HubState, vm: HubViewModel, onDismiss: () -> Unit,
    onSave: (LocalDate, LocalTime, String, String?) -> Unit,
) {
    var meal by rememberSaveable { mutableStateOf(existing?.title ?: "") }
    var cook by rememberSaveable { mutableStateOf(existing?.cook) }
    var time by rememberSaveable { mutableStateOf(existing?.start?.toLocalTime() ?: DEFAULT_DINNER_TIME) }
    val times = listOf(LocalTime.of(17, 30), LocalTime.of(18, 0), LocalTime.of(18, 30), LocalTime.of(19, 0))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dinner on ${day.format(DAY_MEDIUM)}") },
        text = {
            // Scrolls, or a small screen or large text would cut off the last choices.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(meal, { meal = it }, label = { Text("What's for dinner") }, singleLine = true)
                if (meal.isNotBlank()) {
                    val name = meal.trim()
                    val ingredients = s.favouriteIngredients.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Without the parents' passcode it can't be saved, and only parents can enter that.
                        if (s.parent || vm.linked) TextButton(onClick = { vm.saveFavourite(name) }) { Text("+ Save as favourite") }
                        if (ingredients.isNotEmpty()) {
                            TextButton(onClick = { vm.addIngredientsToShopping(name, ingredients) }) { Text("Add ingredients to shopping") }
                        }
                    }
                }
                // The snackbar is behind this dialog, so say it here too.
                s.message?.let { StatusText(it) }
                Text("Time", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (times + listOf(time)).distinct().sorted().forEach { t -> Pill(t.pretty(), time == t) { time = t } }
                }
                Text("Who's cooking", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (FAMILY + "Takeaway").forEach { n -> Pill(n, cook == n) { cook = if (cook == n) null else n } }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(day, time, meal.trim(), cook) }, enabled = meal.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- Chores ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoresScreen(s: HubState, vm: HubViewModel) {
    val today = LocalDate.now()
    val weekStart = today.with(DayOfWeek.MONDAY)
    val week = (0L..6L).map { weekStart.plusDays(it) }
    val weekEnd = weekStart.plusDays(6)
    // Unticked chores from earlier days are cleared at midnight, so leave them out here too.
    val erlina = s.items.filter { it.kind == Kind.CHORE && !it.missed(today) && it.forWho.equals("Erlina", ignoreCase = true) }
    // Chores Erlina ticked herself this week, whoever they were for.
    val ticked = tickedThisWeek(s.items, "Erlina", today)
    val chores = choresFor(s.items) { !it.missed(today) && it.date <= weekEnd && it.endDate >= weekStart }
    // One line per repeating chore, from its next open day.
    val repeating = s.items
        .filter { it.kind == Kind.CHORE && it.rrule != null && "UNTIL=" !in it.rrule.uppercase() && it.endDate >= today }
        .sortedBy { it.date }
        .distinctBy { it.eventId }
    var adding by rememberSaveable { mutableStateOf(false) }
    var stopping by remember { mutableStateOf<Item?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HubCard {
            // The count drops to its own line when large text leaves no room beside the title.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Erlina's week", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("$ticked ticked this week", fontSize = 13.sp, color = Hub.Muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                week.forEach { d ->
                    val dayChores = erlina.filter { it.date == d }
                    val (bg, fg, said) = when {
                        dayChores.isEmpty() || d > today -> Triple(Hub.Track, Hub.Muted, if (d > today) "still to come" else "no chores")
                        dayChores.all { it.done } -> Triple(Hub.Orange, Hub.OnAccent, "all done")
                        else -> Triple(Hub.OrangeSoft, Hub.OrangeInk, "not all done")
                    }
                    val dayName = d.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
                    Box(
                        Modifier.weight(1f).heightIn(min = 40.dp).background(bg, RoundedCornerShape(10.dp))
                            // The colour carries the meaning, so TalkBack needs it in words.
                            .clearAndSetSemantics { contentDescription = "$dayName, $said" },
                        contentAlignment = Alignment.Center,
                    ) { Text(dayShort(d).take(1), color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }

        HubCard {
            Text("All chores", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (chores.isEmpty()) Text("No chores this week yet.", color = Hub.Muted, fontSize = 14.sp)
            chores.forEach { ChoreRow(it, today, showDay = true, onToggle = { vm.toggleChore(it) }) }
        }

        if (repeating.isNotEmpty()) {
            HubCard {
                Text("Repeating chores", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                repeating.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.title, fontSize = 15.sp, color = Hub.Ink)
                            Text(
                                listOfNotNull(r.forWho ?: "Anyone", r.repeatText?.replaceFirstChar { it.uppercase() })
                                    .joinToString(" · "),
                                fontSize = 12.sp, color = Hub.Muted,
                            )
                        }
                        TextButton(onClick = { stopping = r }) { Text("Stop", color = Hub.TealText, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }

        DashedButton("Add a chore") { adding = true }
    }

    if (adding) ChoreDialog(today, onDismiss = { adding = false }) { date, title, who, every ->
        vm.addChore(date, title, who, every); adding = false
    }
    stopping?.let { r ->
        AlertDialog(
            onDismissRequest = { stopping = null },
            title = { Text("Stop \"${r.title}\"?") },
            text = { Text("It won't come back after today. Today's one stays, and ticked ones still count.") },
            confirmButton = { Button(onClick = { vm.stopRepeating(r); stopping = null }) { Text("Stop repeating") } },
            dismissButton = { TextButton(onClick = { stopping = null }) { Text("Keep") } },
        )
    }
}

/** Repeat choices for a new chore: label to every-N-days (null is just once). */
private val REPEATS = listOf("Just once" to null, "Every day" to 1, "Every 2 days" to 2, "Every 3 days" to 3, "Weekly" to 7)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoreDialog(today: LocalDate, onDismiss: () -> Unit, onSave: (LocalDate, String, String?, Int?) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var every by rememberSaveable { mutableStateOf<Int?>(null) }
    var who by rememberSaveable { mutableStateOf<String?>("Erlina") }
    var day by rememberSaveable { mutableStateOf(today) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a chore") },
        text = {
            // Scrolls, or a small screen or large text would cut off the last choices.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Chore") }, singleLine = true)
                Text("Who", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (FAMILY + "Anyone").forEach { n -> Pill(n, who == n) { who = n } }
                }
                Text("When", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0L..6L).map { today.plusDays(it) }.forEach { d ->
                        val label = when (d) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> "${dayShort(d)} ${d.dayOfMonth}" }
                        Pill(label, day == d) { day = d }
                    }
                }
                Text("Repeat", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    REPEATS.forEach { (label, n) -> Pill(label, every == n) { every = n } }
                }
                if (every != null) Text("Until you stop it under Repeating chores.", fontSize = 12.sp, color = Hub.Muted)
            }
        },
        confirmButton = {
            Button(onClick = { onSave(day, title.trim(), who?.takeIf { it != "Anyone" }, every) }, enabled = title.isNotBlank()) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- Memos ----------

internal fun needsEveryoneConfirm(to: String) = to.equals("Everyone", ignoreCase = true)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemosScreen(s: HubState, vm: HubViewModel, bodyState: MutableState<String>, toState: MutableState<String>) {
    var body by bodyState
    var to by toState
    var confirming by rememberSaveable { mutableStateOf(false) }
    fun send() {
        confirming = false
        vm.sendMemo(body.trim(), to) { body = "" }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Send to everyone?") },
            text = { Text("This will send a notification to everyone in the family.") },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
            confirmButton = { TextButton(onClick = { send() }) { Text("Send to everyone") } },
        )
    }
    val memos = s.items.filter { it.kind == Kind.MEMO }.sortedByDescending { it.start ?: it.date.atStartOfDay() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HubCard {
            OutlinedTextField(
                body, { body = it }, label = { Text("New memo") }, minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf("Everyone") + FAMILY.filter { it != s.me }).forEach { n -> Pill(n, to == n) { to = n } }
            }
            Button(
                onClick = { if (needsEveryoneConfirm(to)) confirming = true else send() },
                enabled = body.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Hub.Teal),
            ) { Text("Send to ${if (to == "Everyone") "everyone" else to}", fontWeight = FontWeight.Bold) }
        }
        MemoAlertsCard()
        if (memos.isEmpty()) Text("No memos yet.", color = Hub.Muted, fontSize = 14.sp, modifier = Modifier.padding(4.dp))
        memos.forEach { m ->
            Column(
                Modifier.fillMaxWidth().hubPanel(16.dp, if (Hub.cinema) Hub.MemoBg else Hub.Card).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(memoMeta(m, withTo = true), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (Hub.cinema) Hub.MemoInk else Hub.Muted)
                Text(m.title, fontSize = 15.sp, color = Hub.Ink)
            }
        }
    }
}

// ---------- Shared pieces ----------

/** A short status or error line that TalkBack reads out when it changes. */
@Composable
internal fun StatusText(text: String, color: Color = Hub.Muted) {
    Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = color, fontSize = 13.sp)
}

/** "Memo alerts are off", only while Android blocks them. "Not now" hides it for 30 days, like the web app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoAlertsCard() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("familyhub", Context.MODE_PRIVATE) }
    var show by remember { mutableStateOf(false) }
    // Checked every time the app comes to the front, so it goes away once they are on.
    LifecycleResumeEffect(Unit) {
        show = !NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
            !alertsCardHidden(prefs.getLong("alertsHiddenAt", 0L), System.currentTimeMillis())
        onPauseOrDispose { }
    }
    if (!show) return
    Row(
        Modifier.fillMaxWidth().hubPanel(fill = Hub.MemoBg).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.Campaign, null, tint = Hub.MemoInk)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Memo alerts are off", color = Hub.MemoInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text("Get a notification when someone sends you a memo.", fontSize = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val page = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    runCatching { ctx.startActivity(page) }
                }) { Text("Turn on alerts") }
                TextButton(onClick = {
                    prefs.edit().putLong("alertsHiddenAt", System.currentTimeMillis()).apply()
                    show = false
                }) { Text("Not now", color = Hub.TealText) }
            }
        }
    }
}

private fun memoMeta(m: Item, withTo: Boolean = false): String {
    val today = LocalDate.now()
    val whenText = if (m.date == today && m.start != null) m.start.toLocalTime().pretty() else memoDay(m.date, today)
    val who = m.from ?: "Someone"
    val toText = m.forWho?.let { if (it.equals("Everyone", true) || it.equals("all", true)) "everyone" else it } ?: "everyone"
    return if (withTo) "$who to $toText · $whenText" else "$who, $whenText"
}

@Composable
internal fun HubCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().hubPanel().padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun ProgressBar(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(8.dp).background(Hub.Track, RoundedCornerShape(4.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).background(Hub.Orange, RoundedCornerShape(4.dp)))
    }
}

@Composable
private fun ChoreRow(c: Item, today: LocalDate, showDay: Boolean = false, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            // TalkBack reads the text inside, then whether it's ticked.
            .toggleable(value = c.done, role = Role.Checkbox, onValueChange = { onToggle() }),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(30.dp)
                .background(if (c.done) Hub.Orange else Hub.Card, RoundedCornerShape(9.dp))
                .border(2.dp, if (c.done) Hub.Orange else Hub.Line, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (c.done) Icon(Icons.Outlined.Check, null, tint = Hub.OnAccent, modifier = Modifier.size(20.dp))
        }
        Column {
            Text(
                c.title, fontSize = 15.sp,
                color = if (c.done) Hub.DoneInk else Hub.Ink,
                textDecoration = if (c.done) TextDecoration.LineThrough else null,
            )
            val dayText = if (c.covers(today)) "Today" else dayShort(c.date)
            val sub = listOfNotNull(c.forWho ?: "Anyone", if (showDay) dayText else null,
                c.repeatText?.let { "repeats $it" }, c.doneBy?.let { "ticked by $it" })
            Text(sub.joinToString(" · "), fontSize = 12.sp, color = Hub.Muted)
        }
    }
}

@Composable
internal fun Pill(label: String, selected: Boolean, urgent: Boolean = false, onClick: () -> Unit) {
    val warm = urgent && Hub.cinema
    if (selected) {
        Button(
            onClick = onClick, modifier = Modifier.semantics { this.selected = true }, shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (warm) Hub.Urgent else Hub.Teal),
        ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
    } else {
        OutlinedButton(
            onClick = onClick, shape = RoundedCornerShape(18.dp),
            border = BorderStroke(2.dp, if (warm) Hub.Urgent else Hub.TealLine),
        ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (warm) Hub.Urgent else Hub.TealText) }
    }
}

@Composable
private fun DashedButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(2.dp, Hub.Line),
    ) { Text(label, color = Hub.TealText, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}
