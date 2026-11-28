package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SmartMemoryTest {
    private lateinit var smartMemory: SmartMemoryManager

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        smartMemory = SmartMemoryManager(context)
        smartMemory.clear()
    }

    @Test
    fun testLearnAndSuggestCategoryExact() {
        smartMemory.learn("eggs 🥚", "House Expenses")
        val suggested = smartMemory.suggestCategory("eggs 🥚")
        assertEquals("House Expenses", suggested)
    }

    @Test
    fun testLearnAndSuggestCategoryCaseAndEmojiInsensitive() {
        smartMemory.learn("eggs 🥚", "House Expenses")
        // Normalized match: "EGGS", "Eggs", "eggs" without emoji
        val suggested1 = smartMemory.suggestCategory("EGGS")
        val suggested2 = smartMemory.suggestCategory("eggs")
        val suggested3 = smartMemory.suggestCategory("Eggs 🥚")

        assertEquals("House Expenses", suggested1)
        assertEquals("House Expenses", suggested2)
        assertEquals("House Expenses", suggested3)
    }

    @Test
    fun testLearnCorrectionOverridesPreviousCategory() {
        smartMemory.learn("milk", "Food")
        assertEquals("Food", smartMemory.suggestCategory("milk"))

        // Correct to "Groceries" multiple times
        smartMemory.learn("milk", "Groceries")
        smartMemory.learn("milk", "Groceries")
        assertEquals("Groceries", smartMemory.suggestCategory("milk"))
    }

    @Test
    fun testTokenPartialMatch() {
        smartMemory.learn("organic fresh milk", "Groceries")
        val suggested = smartMemory.suggestCategory("milk")
        assertEquals("Groceries", suggested)
    }
}
