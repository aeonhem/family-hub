package com.aeonhem.familyhub.ui

import com.aeonhem.familyhub.data.ShoppingItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the list goes back to when a change can't reach Bring!. */
class ShoppingStateTest {
    private val milk = ShoppingItem("1", "Milk")
    private val eggs = ShoppingItem("2", "Eggs")

    @Test fun aFailedAddTakesOnlyThatItemOff() {
        val pending = ShoppingItem("", "Bread")
        val s = ShoppingState(items = listOf(milk, pending, pending))
        assertEquals(listOf(milk, pending), s.withoutPending(pending).items)
        assertEquals("already reloaded", listOf(milk), ShoppingState(items = listOf(milk)).withoutPending(pending).items)
    }

    @Test fun aFailedTickPutsTheItemBack() =
        assertEquals(listOf(eggs, milk), ShoppingState(items = listOf(eggs)).restored(milk).items)

    @Test fun aFailedMoveGoesBackWithoutADuplicate() =
        assertEquals(listOf(milk, eggs), ShoppingState(items = listOf(milk.copy(urgent = true), eggs)).restored(milk).items)
}
