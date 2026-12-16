package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LineItemOrderTest {
    @Test
    fun movesAnItemToItsNewPositionWithoutChangingTheOtherItems() {
        val items = mutableListOf("eggs", "milk", "bread")

        assertTrue(LineItemOrder.move(items, 0, 2))

        assertEquals(listOf("milk", "bread", "eggs"), items)
    }

    @Test
    fun rejectsInvalidOrUnchangedPositionsWithoutMutatingItems() {
        val items = mutableListOf("eggs", "milk")

        assertFalse(LineItemOrder.move(items, -1, 1))
        assertFalse(LineItemOrder.move(items, 0, 2))
        assertFalse(LineItemOrder.move(items, 1, 1))

        assertEquals(listOf("eggs", "milk"), items)
    }
}
