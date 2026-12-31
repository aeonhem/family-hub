package com.aeonhem.familyhub.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationAndMemoTest {
    private val order = listOf(Tab.CHORES, Tab.TODAY, Tab.MEMOS)

    @Test fun swipesFollowVisibleOrderAndStopAtEitherEnd() {
        assertEquals(Tab.MEMOS, swipeTab(order, Tab.TODAY, -72f, 0f))
        assertEquals(Tab.CHORES, swipeTab(order, Tab.TODAY, 72f, -47.99f))
        assertEquals(Tab.CHORES, swipeTab(order, Tab.CHORES, 500f, 0f))
        assertEquals(Tab.MEMOS, swipeTab(order, Tab.MEMOS, -500f, 0f))
        assertEquals(Tab.TODAY, swipeTab(emptyList(), Tab.TODAY, -500f, 0f))
        assertEquals(Tab.DINNER, swipeTab(order, Tab.DINNER, -500f, 0f))
    }

    @Test fun shortDiagonalAndVerticalGesturesStayOnTheCurrentTab() {
        for (sign in listOf(-1f, 1f)) {
            assertEquals(Tab.TODAY, swipeTab(order, Tab.TODAY, sign * 71.99f, 0f))
            assertEquals(Tab.TODAY, swipeTab(order, Tab.TODAY, sign * 72f, -sign * 48f))
            assertEquals(Tab.TODAY, swipeTab(order, Tab.TODAY, sign * 90f, 1000f))
            assertEquals(Tab.TODAY, swipeTab(order, Tab.TODAY, 0f, 0f))
        }
    }

    @Test fun mapTabAllowsSwipingToAdjacentTabs() {
        val tabs = listOf(Tab.TODAY, Tab.MAP, Tab.DINNER)
        assertEquals(Tab.DINNER, swipeTab(tabs, Tab.MAP, -120f, 0f))
        assertEquals(Tab.TODAY, swipeTab(tabs, Tab.MAP, 120f, 0f))
    }

    @Test fun carouselDotWeightInterpolatesDuringDrag() {
        assertEquals(1f, carouselDotWeight(1, 0f, 1), 0.001f)
        assertEquals(0f, carouselDotWeight(1, 0f, 0), 0.001f)
        assertEquals(0f, carouselDotWeight(1, 0f, 2), 0.001f)
        assertEquals(0.5f, carouselDotWeight(1, 0.5f, 1), 0.001f)
        assertEquals(0.5f, carouselDotWeight(1, 0.5f, 2), 0.001f)
        assertEquals(0f, carouselDotWeight(1, 0.5f, 0), 0.001f)
        assertEquals(0.75f, carouselDotWeight(1, -0.25f, 1), 0.001f)
        assertEquals(0.25f, carouselDotWeight(1, -0.25f, 0), 0.001f)
    }

    @Test fun onlyEveryoneRequiresConfirmationRegardlessOfCase() {
        for (to in listOf("Everyone", "everyone", "EVERYONE", "EvErYoNe")) {
            assertTrue(needsEveryoneConfirm(to))
        }
        for (to in listOf("Sally", "", "Everyone else")) assertFalse(needsEveryoneConfirm(to))
    }
}
