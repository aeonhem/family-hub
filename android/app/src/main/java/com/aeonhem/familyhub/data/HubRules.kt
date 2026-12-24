package com.aeonhem.familyhub.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

// The screens' rules with no Android in them, so unit tests can check them.
// Where the web app has the same rule (web/static/app.js), keep the two in step.

val PARENTS = listOf("Julian", "Sally")

/** The Dinner tab's days: today and the next 6, like the web app. */
fun dinnerDays(today: LocalDate): List<LocalDate> = (0L..6L).map { today.plusDays(it) }

/** Chores matching [keep], open ones first, then by day. */
fun choresFor(items: List<Item>, keep: (Item) -> Boolean): List<Item> =
    items.filter { it.kind == Kind.CHORE && keep(it) }.sortedWith(compareBy({ it.done }, { it.date }, { it.title }))

/** Chores [who] ticked in [today]'s Monday to Sunday week, whoever they were for. */
fun tickedThisWeek(items: List<Item>, who: String, today: LocalDate): Int {
    val weekStart = today.with(DayOfWeek.MONDAY)
    val weekEnd = weekStart.plusDays(6)
    return items.count {
        it.kind == Kind.CHORE && it.done && it.doneBy.equals(who, ignoreCase = true) &&
            it.date <= weekEnd && it.endDate >= weekStart
    }
}

/**
 * [item] as it will be once the calendar has saved the tick. It carries who
 * ticked it too, so every count on screen changes at the same moment.
 */
fun withChoreDone(item: Item, done: Boolean, by: String?): Item = item.copy(
    done = done,
    meta = if (done && !by.isNullOrBlank()) item.meta + ("done-by" to by) else item.meta - "done-by",
)

/**
 * The message after ticking the chore [key], or null if it isn't one of today's.
 * It counts the same chores as the "Chores today" card, so the numbers agree.
 */
fun doneTodayText(items: List<Item>, key: String, today: LocalDate): String? {
    val chores = choresFor(items) { it.covers(today) }
    if (chores.none { it.key == key && it.done }) return null
    return "Nice! ${chores.count { it.done }} of ${chores.size} done today"
}

/** A memo's day: the weekday while that is clear, the date once it's a week or more away. */
fun memoDay(date: LocalDate, today: LocalDate): String = when {
    date == today -> "Today"
    date == today.minusDays(1) -> "Yesterday"
    abs(ChronoUnit.DAYS.between(date, today)) < 7 -> date.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
    else -> date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
}

/** "Not now" on the memo alerts card hides it for 30 days, like the web app. */
const val ALERTS_HIDE_MS = 30L * 24 * 60 * 60 * 1000

fun alertsCardHidden(hiddenAt: Long, now: Long): Boolean = hiddenAt > 0 && now - hiddenAt < ALERTS_HIDE_MS

/** Changing tab reloads the calendar, unless it was loaded in the last 5 seconds. */
fun refreshDue(lastRefresh: Long, now: Long): Boolean = now - lastRefresh > 5_000L

/**
 * What the server really has for each thing while changes to it are on their
 * way. The screen shows a change early, so after two quick taps the second
 * one's "before" may never have been true; this is what a failure goes back to.
 */
class InFlight<T : Any> {
    private val real = mutableMapOf<String, T>()
    private var count = 0

    /** A change to [id] is setting off; [shown] is how it looked on screen. */
    fun start(id: String, shown: T) {
        count++
        if (id !in real) real[id] = shown
    }

    /** The change to [sent] went through or not. Returns what the server has now. */
    fun finish(id: String, sent: T, ok: Boolean): T {
        if (ok) real[id] = sent
        val now = real.getValue(id)
        if (--count == 0) real.clear()
        return now
    }
}

/**
 * Whether "Change person" asks for the parents' passcode: only on a phone that
 * already has it saved, when a child's phone would open the parents' tabs.
 */
fun personNeedsPasscode(current: String?, next: String, linked: Boolean): Boolean =
    linked && current != null && current !in PARENTS && next in PARENTS

/**
 * The bottom bar's sizes. All the tabs fit across the screen when each can be
 * at least 48dp wide and show its whole label. When they can't (large text, or
 * 7 tabs on a tiny phone) the bar scrolls, and the last tab in view is cut in
 * half to show there are more.
 */
object TabBar {
    const val MIN_WIDTH = 48f
    const val MIN_LABEL = 11f
    const val MAX_LABEL = 15f
    private const val CHAR_EM = 0.56f // average width of a bold letter

    private fun minWidth(longestLabel: Int, fontScale: Float) =
        maxOf(MIN_WIDTH, longestLabel * CHAR_EM * MIN_LABEL * fontScale)

    /** Each tab's width in dp, for [count] tabs across [available] dp. */
    fun width(available: Float, count: Int, longestLabel: Int, fontScale: Float): Float {
        val min = minWidth(longestLabel, fontScale)
        if (count <= 0) return min
        if (available / count >= min) return available / count
        val inView = (floor(available / min - 0.5f) + 0.5f).coerceAtLeast(1.5f)
        return maxOf(min, available / inView)
    }

    /** The label size in sp that fits a tab [width] dp wide. */
    fun labelSp(width: Float, longestLabel: Int, fontScale: Float): Float =
        (width / (longestLabel * CHAR_EM * fontScale)).coerceIn(MIN_LABEL, MAX_LABEL)
}
