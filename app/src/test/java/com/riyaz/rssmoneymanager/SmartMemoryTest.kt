package com.riyaz.rssmoneymanager

import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SmartMemoryTest {
    private lateinit var smartMemory: SmartMemoryManager

    @Before
    fun setup() {
        val context = RuntimeEnvironment.getApplication()
        smartMemory = SmartMemoryManager.getInstance(context)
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

    @Test
    fun testLearnAndSuggestUnitAmountAndUpdate() {
        // 1st time: cigarette 160 (16000 minor units)
        smartMemory.learn("cigarette", "Other", 16000L)
        assertEquals(16000L, smartMemory.suggestAmountMinor("cigarette"))
        assertEquals(16000L, smartMemory.suggestAmountMinor("Cigarette 🚬"))
        // Short 2-char prefix should not misfire
        assertNull(smartMemory.suggestAmountMinor("ci"))

        // 2nd time: price updated to 175
        smartMemory.learn("cigarette", "Other", 17500L)
        assertEquals(17500L, smartMemory.suggestAmountMinor("cigarette"))
    }

    @Test
    fun testPartialDescriptionCompletesSavedSmartMemoryDescriptionAndAmount() {
        smartMemory.learn("Cigarette 🚬", "Other", 10500L)

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        val descInput = activity.findViewById<EditText>(R.id.entry_description_input)
        val amountInput = activity.findViewById<EditText>(R.id.entry_amount_input)

        descInput.setText("cig")

        assertEquals("Cigarette 🚬", descInput.text.toString())
        assertEquals("105", amountInput.text.toString())

        controller.pause().stop().destroy()
    }

    @Test
    fun testAddTransactionAutoFillsRememberedAmountAndAllowsEdit() {
        smartMemory.learn("cigarette", "Other", 16000L)

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        val descInput = activity.findViewById<EditText>(R.id.entry_description_input)
        val amountInput = activity.findViewById<EditText>(R.id.entry_amount_input)

        // Typing cigarette auto-fills 160
        descInput.setText("cigarette")
        assertEquals("160", amountInput.text.toString())

        // User can freely edit amount to 180 and it won't be overwritten
        amountInput.setText("180")
        descInput.setText("cigarette pack")
        assertEquals("180", amountInput.text.toString())

        controller.pause().stop().destroy()
    }
}
