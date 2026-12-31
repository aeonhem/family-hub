package com.aeonhem.familyhub.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import com.aeonhem.familyhub.data.RecentTabs
import com.aeonhem.familyhub.data.TabBar
import com.aeonhem.familyhub.data.personNeedsPasscode
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class Tab(val label: String, val heading: String, val icon: ImageVector, val parentsOnly: Boolean = false) {
    TODAY("Today", "Today", Icons.Outlined.Today),
    DINNER("Dinner", "Dinner, next 7 days", Icons.Outlined.Restaurant),
    CHORES("Chores", "Chores", Icons.Outlined.TaskAlt),
    MEMOS("Memos", "Memos", Icons.Outlined.Campaign),
    SHOPPING("Shopping", "Shopping", Icons.Outlined.ShoppingCart, parentsOnly = true),
    LIGHTS("Lights", "Lights", Icons.Outlined.Lightbulb, parentsOnly = true),
    MAP("Map", "Where everyone is", Icons.Outlined.Place, parentsOnly = true),
}

internal fun swipeTab(ordered: List<Tab>, current: Tab, dxDp: Float, dyDp: Float): Tab {
    if (abs(dxDp) < 72f || abs(dxDp) <= abs(dyDp) * 1.5f) return current
    val index = ordered.indexOf(current)
    if (index < 0) return current
    return ordered.getOrNull(index + (if (dxDp < 0) 1 else -1)) ?: current
}

/**
 * 0f..1f selection weight for dot [index] in the tab carousel indicator.
 * Tracks live finger drag across [currentPage] + [pageOffsetFraction].
 */
internal fun carouselDotWeight(currentPage: Int, pageOffsetFraction: Float, index: Int): Float {
    val distance = abs((currentPage + pageOffsetFraction) - index)
    return (1f - distance).coerceIn(0f, 1f)
}

@Composable
fun FamilyHubApp(vm: HubViewModel, onRequestPermission: () -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle()
    val saved = rememberSaveableStateHolder()
    when {
        !s.hasPermission -> SetupScreen(
            "Family Hub needs your calendar",
            "Dinner, chores and memos live on the Family Google Calendar, so the app needs permission to read and add events.",
        ) { Button(onClick = onRequestPermission) { Text("Allow calendar access") } }

        s.me == null || s.pickingPerson -> PersonScreen(vm, s)

        s.calendar == null || s.pickingCalendar -> SetupScreen(
            "Pick the Family calendar",
            when {
                s.calendars.isEmpty() -> "No calendars found. Check Google Calendar is syncing on this phone."
                s.calendars.any { it.isGoogleFamily } -> "Choose the calendar the whole family shares. Google's Family calendar is at the top."
                else -> "No Google Family calendar on this phone yet. Check this Google account is in the Google family " +
                    "(Google app > Manage your Google Account > People & sharing > Family group), then reopen the app."
            },
        ) {
            BackHandler(enabled = s.calendar != null) { vm.keepCalendar() }
            s.calendars.filter { it.canWrite || it.isGoogleFamily }.sortedByDescending { it.familyRank }.forEach { cal ->
                PickRow("${cal.name}\n${cal.accountName.ifBlank { cal.ownerAccount }}") { vm.chooseCalendar(cal) }
            }
            val current = s.calendar
            if (current != null) TextButton(onClick = { vm.keepCalendar() }) { Text("Keep using ${current.name}", color = Hub.TealText) }
            else Button(onClick = { vm.onPermission(true) }) { Text("Check again") }
        }

        // Keeps the open tab and a half-written memo, per person, while a picker above is showing.
        else -> saved.SaveableStateProvider("main ${s.me}") { MainScaffold(vm, s) }
    }
}

/** "Who's using this phone?", the first time and from Change person in Settings. */
@Composable
private fun PersonScreen(vm: HubViewModel, s: HubState) {
    var asking by rememberSaveable { mutableStateOf<String?>(null) } // the parent waiting on the passcode
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = s.me != null) { if (asking != null) asking = null else vm.keepPerson() }
    SetupScreen("Who's using this phone?", "Memos and ticked chores will be signed with your name.") {
        FAMILY.forEach { name ->
            PickRow(name) {
                error = null
                if (personNeedsPasscode(s.me, name, vm.linked)) asking = name else vm.setMe(name)
            }
        }
        asking?.let { name ->
            LinkParents("Enter the parents' passcode to use this phone as $name.", "Continue", error, checking) { code ->
                scope.launch {
                    checking = true
                    error = null
                    vm.checkPasscode(code).onSuccess { vm.setMe(name) }
                        .onFailure { error = it.message ?: "Couldn't check the passcode" }
                    checking = false
                }
            }
        }
        s.me?.let { me -> TextButton(onClick = { vm.keepPerson() }) { Text("Stay as $me", color = Hub.TealText) } }
    }
}

/** One bottom-bar button, [width] wide. [TabBar] works out the sizes. */
@Composable
private fun TabButton(t: Tab, selected: Boolean, width: Dp, labelSize: TextUnit, onClick: () -> Unit) {
    Column(
        Modifier.width(width).clip(RoundedCornerShape(16.dp))
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.widthIn(max = 72.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp))
                .background(if (!selected) Color.Transparent else if (Hub.cinema) Hub.Teal else Hub.TealSoft),
            contentAlignment = Alignment.Center,
        ) { Icon(t.icon, contentDescription = null, tint = if (!selected) Hub.Muted else if (Hub.cinema) Hub.OnAccent else Hub.Teal, modifier = Modifier.size(30.dp)) }
        Text(
            t.label, fontWeight = FontWeight.Bold, fontSize = labelSize, maxLines = 1, softWrap = false,
            color = if (selected) Hub.TealText else Hub.Muted, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun CarouselDots(pagerState: PagerState, count: Int) {
    val teal = Hub.Teal
    val muted = Hub.Muted.copy(alpha = 0.35f)
    Canvas(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp).height(5.dp)) {
        val page = pagerState.currentPage
        val offset = pagerState.currentPageOffsetFraction
        val gap = 6.dp.toPx()
        val stretch = 15.dp.toPx()
        val dot = 5.dp.toPx()
        // The two neighbouring weights sum to one, so the strip stays centred.
        var x = (size.width - count * dot - (count - 1) * gap - stretch) / 2f
        repeat(count) { index ->
            val weight = carouselDotWeight(page, offset, index)
            val width = dot + stretch * weight
            val left = if (layoutDirection == LayoutDirection.Rtl) size.width - x - width else x
            drawRoundRect(
                color = if (weight > 0.05f) teal.copy(alpha = 0.35f + 0.65f * weight) else muted,
                topLeft = Offset(left, 0f),
                size = Size(width, size.height),
                cornerRadius = CornerRadius(size.height / 2f),
            )
            x += width + gap
        }
    }
}

@Composable
private fun MainScaffold(vm: HubViewModel, s: HubState) {
    val parent = s.parent
    val tabs = Tab.entries.filter { parent || !it.parentsOnly }
    // Each person's 3 most recent tabs go first. The order is worked out once
    // when the app opens, so the buttons do not jump while someone taps them.
    val prefs = LocalContext.current.getSharedPreferences("familyhub", Context.MODE_PRIVATE)
    val recentKey = RecentTabs.key(s.me ?: "")
    val ordered = remember(s.me, parent) {
        val recent = prefs.getString(recentKey, null)?.split(',').orEmpty()
            .mapNotNull { n -> Tab.entries.firstOrNull { it.name == n } }
        RecentTabs.order(tabs, recent)
    }
    var tab by rememberSaveable(s.me) { mutableStateOf(RecentTabs.start(ordered, Tab.TODAY)) }
    if (tab !in tabs) tab = RecentTabs.start(ordered, Tab.TODAY)
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    if (settingsOpen) SettingsDialog(vm, s.me ?: "", onDismiss = { settingsOpen = false })
    // Kept here, not on the Memos tab, so a half-written memo survives a look at another tab.
    val memoBody = rememberSaveable(s.me) { mutableStateOf("") }
    val memoTo = rememberSaveable(s.me) { mutableStateOf("Everyone") }
    val listStates = remember { Tab.entries.associateWith { LazyListState() } }
    val launchVoice = if (parent) rememberVoiceLauncher(s.me ?: "") else null
    val pagerState = rememberPagerState(
        initialPage = ordered.indexOf(tab).coerceAtLeast(0),
        pageCount = { ordered.size },
    )
    val barScroll = rememberScrollState()
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun recordTab(next: Tab) {
        tab = next
        val recent = prefs.getString(recentKey, null)?.split(',').orEmpty()
        prefs.edit().putString(recentKey, RecentTabs.used(recent, next.name).joinToString(",")).apply()
        vm.refreshIfStale()
    }
    fun selectTab(next: Tab) {
        val target = ordered.indexOf(next)
        if (target < 0) return
        val sameTab = next == tab && pagerState.currentPage == target
        recordTab(next)
        scope.launch {
            if (sameTab) {
                listStates[next]?.animateScrollToItem(0)
            } else {
                pagerState.animateScrollToPage(target)
            }
        }
    }
    // Keep pager aligned if the visible tab list changes (e.g. switching person or parent mode).
    LaunchedEffect(ordered) {
        val target = ordered.indexOf(tab).coerceAtLeast(0)
        if (pagerState.currentPage != target && target < ordered.size) {
            pagerState.scrollToPage(target)
        }
    }
    // Sync settled carousel page back to active tab, recents, and refresh.
    LaunchedEffect(pagerState, ordered) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val next = ordered.getOrNull(page) ?: return@collect
                if (next != tab) recordTab(next)
            }
    }
    // Tactile tick when crossing into a neighbouring tab during a swipe.
    var lastHapticPage by remember(ordered) { mutableStateOf(pagerState.currentPage) }
    LaunchedEffect(pagerState, ordered) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                if (page != lastHapticPage) {
                    lastHapticPage = page
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
    }
    LaunchedEffect(s.error) {
        // Longer than a "saved" message, and it can be closed: a missed one looks like a save that worked.
        s.error?.let {
            snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long)
            vm.clearError()
        }
    }
    LaunchedEffect(s.message) {
        s.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }
    Scaffold(
        modifier = Modifier.hubBackdrop(),
        containerColor = Color.Transparent,
        contentColor = Hub.Ink,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Surface(
                color = Hub.Card, shadowElevation = if (Hub.cinema) 0.dp else 3.dp,
                modifier = if (Hub.cinema) Modifier.border(1.dp, glassEdge) else Modifier,
            ) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    if (ordered.size > 1) CarouselDots(pagerState, ordered.size)
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 8.dp)) {
                        val density = LocalDensity.current
                        val fontScale = density.fontScale
                        val longest = ordered.maxOf { it.label.length }
                        val width = TabBar.width(maxWidth.value, ordered.size, longest, fontScale)
                        val labelSize = TabBar.labelSp(width, longest, fontScale).sp
                        val activeTab = tab
                        val activeIndex = ordered.indexOf(activeTab)
                        LaunchedEffect(activeIndex, width, maxWidth, density) {
                            val itemPx = with(density) { width.dp.toPx() }
                            val viewportPx = with(density) { maxWidth.toPx() }
                            val targetPx = ((activeIndex + 0.5f) * itemPx - viewportPx / 2f)
                                .roundToInt()
                                .coerceIn(0, barScroll.maxValue)
                            barScroll.animateScrollTo(targetPx)
                        }
                        Row(Modifier.horizontalScroll(barScroll)) {
                            ordered.forEach { t ->
                                TabButton(t, selected = activeTab == t, width.dp, labelSize) { selectTab(t) }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        // Material dialogs and modal sheets have their own window.
        val canSwipe = !settingsOpen && LocalWindowInfo.current.isWindowFocused
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = canSwipe,
            modifier = Modifier.fillMaxSize().padding(padding),
            key = { ordered[it].name },
        ) { page ->
            val pageTab = ordered[page]
            val pageListState = listStates.getValue(pageTab)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = pageListState,
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Row(Modifier.padding(start = 4.dp, top = 24.dp, bottom = 2.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)),
                                color = Hub.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            )
                            Text(
                                pageTab.heading, Modifier.semantics { heading() },
                                fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Hub.Ink,
                            )
                            s.calendar?.let { cal ->
                                // Shows which calendar this phone reads, and is the way to change it.
                                Row(
                                    Modifier.heightIn(min = 48.dp)
                                        .clickable(role = Role.Button, onClickLabel = "change the calendar") { vm.changeCalendar() },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        "${cal.name} · ${cal.accountName}", Modifier.weight(1f, fill = false),
                                        color = Hub.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "Change", color = Hub.TealText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                        textDecoration = TextDecoration.Underline,
                                    )
                                }
                            }
                        }
                        if (launchVoice != null) VoiceButton(launchVoice)
                        IconButton(onClick = { settingsOpen = true }) {
                            Icon(Icons.Outlined.Settings, contentDescription = "Settings", tint = Hub.Muted)
                        }
                    }
                }
                when (pageTab) {
                    Tab.TODAY -> item { TodayScreen(s, vm) }
                    Tab.DINNER -> item { DinnerScreen(s, vm) }
                    Tab.CHORES -> item { ChoresScreen(s, vm) }
                    Tab.MEMOS -> item { MemosScreen(s, vm, memoBody, memoTo) }
                    Tab.SHOPPING -> item { ShoppingScreen() }
                    Tab.LIGHTS -> item { LightsScreen() }
                    Tab.MAP -> item {
                        // Keep an existing map intact through a cancelled swipe.
                        MapScreen(s.me, active = pagerState.settledPage == page)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(vm: HubViewModel, me: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Person", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
                Text("Using Family Hub as $me", fontSize = 16.sp)
                TextButton(onClick = { onDismiss(); vm.changePerson() }) {
                    Text("Change person", color = Hub.TealText, fontWeight = FontWeight.Bold)
                }
                Text("Theme", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Hub.Muted)
                Palette.entries.forEach { p ->
                    val picked = Hub.palette == p
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.RadioButton) { vm.setTheme(p) }
                            .semantics { selected = picked },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // A little preview: the theme's background with its main and tick colours.
                        Box(
                            Modifier.size(36.dp).background(p.ground, CircleShape).border(1.dp, p.line, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(Modifier.size(11.dp).background(p.teal, CircleShape))
                                Box(Modifier.size(11.dp).background(p.orange, CircleShape))
                            }
                        }
                        Text(p.label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        if (picked) Icon(Icons.Outlined.Check, contentDescription = null, tint = Hub.TealText)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = Hub.TealText, fontWeight = FontWeight.Bold) } },
    )
}

@Composable
private fun SetupScreen(title: String, body: String, content: @Composable () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().hubBackdrop(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Spacer(Modifier.height(48.dp)) }
        item { Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Hub.Ink) }
        item { Text(body, fontSize = 15.sp, color = Hub.Muted) }
        item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
    }
}

@Composable
private fun PickRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        modifier = Modifier
            .fillMaxWidth()
            .hubPanel(16.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(18.dp),
        fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Hub.Ink,
    )
}
