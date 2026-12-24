package com.aeonhem.familyhub.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HubRulesTest {
    private val thursday = LocalDate.of(2026, 12, 24)

    private fun chore(id: Long, date: LocalDate, done: Boolean = false, by: String? = null, forWho: String? = null) =
        Item(id, Kind.CHORE, "Chore $id", date, null, true, done,
            listOfNotNull(by?.let { "done-by" to it }, forWho?.let { "for" to it }).toMap(), "")

    // ---- dinner list ----

    @Test fun dinnerListStartsTodayNotMonday() {
        val days = dinnerDays(thursday)
        assertEquals(thursday, days.first())
        assertEquals(LocalDate.of(2026, 12, 30), days.last())
        assertEquals(7, days.size)
    }

    // ---- chore counts ----

    @Test fun tickedThisWeekCountsOnlyThatPersonsTicksMondayToSunday() {
        val items = listOf(
            chore(1, LocalDate.of(2026, 12, 21), done = true, by = "Erlina"), // Monday
            chore(2, LocalDate.of(2026, 12, 27), done = true, by = "erlina", forWho = "Sally"), // Sunday, someone else's
            chore(3, LocalDate.of(2026, 12, 20), done = true, by = "Erlina"), // last week
            chore(4, LocalDate.of(2026, 12, 28), done = true, by = "Erlina"), // next week
            chore(5, thursday, done = true, by = "Sally"),
            chore(6, thursday, forWho = "Erlina"),
        )
        assertEquals(2, tickedThisWeek(items, "Erlina", thursday))
    }

    @Test fun tickingMovesTheWeekCountStraightAway() {
        val open = chore(1, thursday, forWho = "Erlina")
        val ticked = withChoreDone(open, true, "Erlina")
        assertEquals(1, tickedThisWeek(listOf(ticked), "Erlina", thursday))
        assertEquals("Erlina", ticked.forWho)
        val unticked = withChoreDone(ticked, false, "Erlina")
        assertEquals(open, unticked)
        assertEquals(0, tickedThisWeek(listOf(unticked), "Erlina", thursday))
    }

    @Test fun doneMessageMatchesTheTodayCard() {
        val items = listOf(
            chore(1, thursday, done = true, by = "Erlina", forWho = "Erlina"),
            chore(2, thursday, forWho = "Sally"),
            chore(3, thursday, done = true, by = "Sally"),
            chore(4, thursday.plusDays(1), done = true, by = "Erlina"),
        )
        val card = choresFor(items) { it.covers(thursday) }
        assertEquals("Nice! ${card.count { it.done }} of ${card.size} done today", doneTodayText(items, items[0].key, thursday))
        assertEquals("Nice! 2 of 3 done today", doneTodayText(items, items[0].key, thursday))
        assertNull("not one of today's", doneTodayText(items, items[3].key, thursday))
        assertNull("just unticked", doneTodayText(items, items[1].key, thursday))
    }

    @Test fun openChoresComeFirst() {
        val items = listOf(chore(1, thursday, done = true), chore(2, thursday.plusDays(1)), chore(3, thursday))
        assertEquals(listOf(3L, 2L, 1L), choresFor(items) { true }.map { it.eventId })
    }

    // ---- memos ----

    @Test fun oldMemosShowTheDateNotJustAWeekday() {
        assertEquals("Today", memoDay(thursday, thursday))
        assertEquals("Yesterday", memoDay(thursday.minusDays(1), thursday))
        assertEquals("Friday", memoDay(thursday.minusDays(6), thursday))
        assertEquals("Thu 17 Dec", memoDay(thursday.minusDays(7), thursday))
    }

    @Test fun notNowHidesTheAlertsCardFor30Days() {
        val now = 1_800_000_000_000L
        assertFalse(alertsCardHidden(0L, now))
        assertTrue(alertsCardHidden(now, now))
        assertTrue(alertsCardHidden(now - ALERTS_HIDE_MS + 1, now))
        assertFalse(alertsCardHidden(now - ALERTS_HIDE_MS, now))
    }

    @Test fun tabChangeReloadsAfterFiveSeconds() {
        assertTrue(refreshDue(0L, 100_000L))
        assertFalse(refreshDue(100_000L, 105_000L))
        assertTrue(refreshDue(100_000L, 105_001L))
    }

    // ---- undo after quick taps ----

    @Test fun twoFailedTapsGoBackToWhatWasReallyThere() {
        val lamp = InFlight<String>()
        lamp.start("lamp", "off")
        lamp.start("lamp", "on") // the first tap, shown early
        assertEquals("off", lamp.finish("lamp", "on", ok = false))
        assertEquals("off", lamp.finish("lamp", "off, dim", ok = false))
    }

    @Test fun aFailureAfterASuccessKeepsTheSuccess() {
        val lamp = InFlight<String>()
        lamp.start("lamp", "off")
        lamp.start("lamp", "on")
        assertEquals("on", lamp.finish("lamp", "on", ok = true))
        assertEquals("on", lamp.finish("lamp", "dim", ok = false))
        lamp.start("lamp", "red") // changed elsewhere since; the old state is forgotten
        assertEquals("red", lamp.finish("lamp", "blue", ok = false))
    }

    // ---- change person ----

    @Test fun onlyAChildsLinkedPhoneNeedsThePasscodeToBecomeAParents() {
        assertTrue(personNeedsPasscode("Erlina", "Julian", linked = true))
        assertFalse("the parents' tabs ask for it anyway", personNeedsPasscode("Erlina", "Julian", linked = false))
        assertFalse(personNeedsPasscode("Julian", "Sally", linked = true))
        assertFalse(personNeedsPasscode("Sally", "Erlina", linked = true))
        assertFalse("first set-up", personNeedsPasscode(null, "Julian", linked = true))
    }

    // ---- bottom bar ----

    @Test fun allTabsFitANormalPhone() {
        // The bar has 2dp of padding each side. Longest labels: "Shopping" (parents), "Dinner" (Erlina).
        assertEquals(356f, TabBar.width(356f, 7, 8, 1f) * 7, 0.1f)
        assertEquals(316f, TabBar.width(316f, 4, 6, 1f) * 4, 0.1f)
    }

    @Test fun tabsAreNeverSmallerThan48dpAndLabelsAlwaysFit() {
        for (screen in listOf(316f, 356f, 407f, 800f)) for (count in listOf(4, 7)) for (scale in listOf(0.85f, 1f, 1.3f, 2f)) {
            val w = TabBar.width(screen, count, 8, scale)
            val sp = TabBar.labelSp(w, 8, scale)
            val at = "$screen dp, $count tabs, text x$scale"
            assertTrue(at, w >= TabBar.MIN_WIDTH)
            assertTrue(at, sp in TabBar.MIN_LABEL..TabBar.MAX_LABEL)
            assertTrue(at, 8 * 0.56f * sp * scale <= w + 0.1f)
        }
    }

    @Test fun aBarThatScrollsShowsHalfATab() {
        val w = TabBar.width(316f, 7, 8, 1f)
        assertTrue(w * 7 > 316f)
        assertEquals(0.5f, (316f / w) % 1f, 0.01f)
    }
}
