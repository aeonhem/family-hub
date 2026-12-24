package com.aeonhem.familyhub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.random.Random

/** Messy data for the screens' rules: empty, huge, multi-day, emoji and odd sizes. */
class HubRulesEdgeTest {
    private val thursday = LocalDate.of(2026, 12, 24)

    @Test fun emptyListsGiveEmptyCountsAndNoMessage() {
        assertEquals(emptyList<Item>(), choresFor(emptyList()) { true })
        assertEquals(0, tickedThisWeek(emptyList(), "Erlina", thursday))
        assertNull(doneTodayText(emptyList(), "1@0", thursday))
    }

    @Test fun dinnerDaysCrossTheYearEnd() {
        val days = dinnerDays(LocalDate.of(2026, 12, 29))
        assertEquals(
            listOf("2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04"),
            days.map { it.toString() },
        )
    }

    /** Random chores, some over several days with long emoji titles, checked against a plain loop. */
    @Test fun choreCountsMatchASimpleReference() {
        val random = Random(20261224)
        val title = "🧹 ".repeat(200)
        repeat(500) { round ->
            val today = thursday.plusDays(random.nextLong(-10, 11))
            val items = (0 until random.nextInt(0, 80)).map { i ->
                val date = thursday.plusDays(random.nextLong(-15, 16))
                val by = listOf(null, "Erlina", "ERLINA", "Sally")[random.nextInt(4)]
                Item(
                    i.toLong(), if (random.nextInt(5) == 0) Kind.EVENT else Kind.CHORE, title + i, date, null, true,
                    by != null, by?.let { mapOf("done-by" to it) } ?: emptyMap(), "",
                    endDate = date.plusDays(random.nextLong(0, 4)),
                )
            }
            var monday = today
            while (monday.dayOfWeek != DayOfWeek.MONDAY) monday = monday.minusDays(1)
            val week = (0L..6L).map { monday.plusDays(it) }
            var ticked = 0
            for (item in items) {
                val erlinas = item.meta["done-by"]?.lowercase() == "erlina"
                if (item.kind == Kind.CHORE && item.done && erlinas && week.any { item.covers(it) }) ticked++
            }
            assertEquals("round $round", ticked, tickedThisWeek(items, "Erlina", today))

            val todays = items.filter { it.kind == Kind.CHORE && it.covers(today) }
            for (item in items) {
                val expected = if (item in todays && item.done) {
                    "Nice! ${todays.count { it.done }} of ${todays.size} done today"
                } else {
                    null
                }
                assertEquals("round $round item ${item.eventId}", expected, doneTodayText(items, item.key, today))
            }
        }
    }

    /** 320dp screens up to tablets, every font scale up to the largest, both tab sets. */
    @Test fun barNeverOverlapsOrShrinksBelow48dp() {
        for (available in 316..900) {
            for (scale in listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)) {
                for ((count, longest) in listOf(7 to 8, 4 to 6)) {
                    val w = TabBar.width(available.toFloat(), count, longest, scale)
                    val at = "$available dp, $count tabs, text x$scale, width $w"
                    assertTrue(at, w >= TabBar.MIN_WIDTH && w <= available)
                    if (w * count > available + 0.1f) {
                        // Scrolling: the last tab in view is cut in half.
                        val inView = available / w
                        assertTrue(at, inView - inView.toInt() in 0.3f..0.7f)
                    }
                    assertTrue(at, longest * 0.56f * TabBar.labelSp(w, longest, scale) * scale <= w + 0.1f)
                }
            }
        }
    }

    @Test fun barCopesWithNonsenseSizes() {
        for (count in listOf(0, -1)) assertTrue(TabBar.width(316f, count, 8, 1f) >= TabBar.MIN_WIDTH)
        for (available in listOf(0f, -5f, 10f)) assertTrue(TabBar.width(available, 7, 8, 1f) >= TabBar.MIN_WIDTH)
        assertEquals(TabBar.MAX_LABEL, TabBar.labelSp(100f, 0, 1f), 0f)
    }
}
