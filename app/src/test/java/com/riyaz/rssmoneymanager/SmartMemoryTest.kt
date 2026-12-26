package com.riyaz.rssmoneymanager

import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        context.getSharedPreferences("money_manager_smart_memory", android.content.Context.MODE_PRIVATE)
            .edit()
            .remove("amounts_backfilled_v1")
            .remove("transaction_profiles_backfilled_v1")
            .apply()
        smartMemory.clear()
    }

    @Test
    fun completeTransactionProfileIsLearnedAndSurvivesReload() {
        val context = RuntimeEnvironment.getApplication()
        val transaction = Transaction(
            amount = 125000L,
            description = "Monthly groceries",
            category = "Groceries",
            type = "Expense",
            count = 5L,
            unitMinor = 25000L,
            wallet = "Cash + Bank",
            memo = "Family shopping",
            recurring = true,
            itemsJson = """[{"name":"Rice","quantity":2,"unitMinor":50000}]""",
            walletSplitsJson = """[{"wallet":"Cash","amountMinor":75000},{"wallet":"Bank","amountMinor":50000}]""",
            currencyCode = "LKR"
        )
        smartMemory.learnTransaction(transaction)
        val saved = smartMemory.suggest("monthly groceries")!!
        assertEquals("Expense", saved.transactionType)
        assertEquals(125000L, saved.lastTotalAmountMinor)
        assertEquals(25000L, saved.lastUnitAmountMinor)
        assertEquals(5L, saved.lastCount)
        assertEquals("Cash + Bank", saved.wallet)
        assertEquals("Family shopping", saved.memo)
        assertEquals(true, saved.recurring)
        assertEquals(transaction.itemsJson, saved.itemsJson)
        assertEquals(transaction.walletSplitsJson, saved.walletSplitsJson)
        assertEquals("LKR", saved.currencyCode)

        smartMemory.reloadFromPrefs()
        val reloaded = smartMemory.suggest("monthly groceries")!!
        assertEquals("Family shopping", reloaded.memo)
        assertEquals(transaction.walletSplitsJson, reloaded.walletSplitsJson)
        assertEquals(125000L, reloaded.lastTotalAmountMinor)
    }

    @Test
    fun oldSmartMemoryJsonWithoutProfileFieldsStillLoads() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager_smart_memory", android.content.Context.MODE_PRIVATE)
            .edit()
            .putString("learned_mappings", """[{"key":"bus fare","sample":"Bus fare","cat":"Transport","count":2,"time":10,"unitMinor":5000}]""")
            .apply()
        smartMemory.reloadFromPrefs()
        val entry = smartMemory.suggest("bus fare")!!
        assertEquals("Transport", entry.category)
        assertEquals(5000L, entry.lastUnitAmountMinor)
        assertEquals("", entry.transactionType)
        assertEquals("", entry.wallet)
        assertEquals("[]", entry.itemsJson)
    }

    @Test
    fun historicalBackfillAddsFullTransactionProfileToExistingMemory() {
        val transaction = Transaction(
            amount = 90000L,
            description = "Power bill",
            category = "Bills",
            type = "Expense",
            count = 1L,
            unitMinor = 90000L,
            wallet = "Bank",
            memo = "CEB account",
            currencyCode = "LKR"
        )
        smartMemory.backfillAmountsFromTransactionsOnce(listOf(transaction))
        val entry = smartMemory.suggest("power bill")!!
        assertEquals("Bank", entry.wallet)
        assertEquals("CEB account", entry.memo)
        assertEquals("Expense", entry.transactionType)
        assertEquals(90000L, entry.lastTotalAmountMinor)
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

    @Test
    fun testParentChildCategorySavedAndSurvivesReload() {
        smartMemory.learn("Cigarette 🚬", "Riyaz/Cigarette", 10500L)
        val saved = smartMemory.suggest("cig")!!
        assertEquals("Cigarette 🚬", saved.sampleDescription)
        assertEquals("Cigarette", saved.category)
        assertEquals("Riyaz", saved.parentCategory)
        assertEquals(10500L, saved.lastUnitAmountMinor)

        smartMemory.reloadFromPrefs()
        val reloaded = smartMemory.suggest("cig")!!
        assertEquals("Cigarette 🚬", reloaded.sampleDescription)
        assertEquals("Cigarette", reloaded.category)
        assertEquals("Riyaz", reloaded.parentCategory)
        assertEquals(10500L, reloaded.lastUnitAmountMinor)
    }

    @Test
    fun testSmartMemoryChipShowsOnPrefixAndFillsFullProfileIncludingParentChildCategory() {
        smartMemory.learn("Cigarette 🚬", "Riyaz/Cigarette", 10500L)

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        val descInput = activity.findViewById<EditText>(R.id.entry_description_input)
        val amountInput = activity.findViewById<EditText>(R.id.entry_amount_input)
        val memoryChip = activity.findViewById<TextView>(R.id.entry_smart_memory_chip)
        val categoryLabel = activity.findViewById<TextView>(R.id.entry_category_selected_text)

        descInput.setText("cig")

        assertEquals("Cigarette 🚬", descInput.text.toString())
        assertEquals("105", amountInput.text.toString())
        assertEquals(View.VISIBLE, memoryChip.visibility)
        assertTrue(memoryChip.text.toString().contains("Cigarette 🚬"))
        assertTrue(memoryChip.text.toString().contains("Riyaz/Cigarette"))

        memoryChip.performClick()

        assertEquals(View.GONE, memoryChip.visibility)
        assertEquals("Cigarette 🚬", descInput.text.toString())
        assertEquals("105", amountInput.text.toString())
        assertEquals("Riyaz", CategoryIconHelper.getParentCategory(activity, "Cigarette", "Expense"))
        assertTrue(categoryLabel.text.toString().contains("Riyaz"))
        assertTrue(categoryLabel.text.toString().contains("Cigarette"))

        controller.pause().stop().destroy()
    }

    @Test
    fun testAddTransactionHeaderHasDateAndTimeLeftAndRecurringIconRight() {
        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        val dateBtn = activity.findViewById<TextView>(R.id.entry_date_picker_button)
        val timeBtn = activity.findViewById<TextView>(R.id.entry_time_picker_button)
        val recurringBtn = activity.findViewById<TextView>(R.id.entry_recurring_chip)
        val row = dateBtn.parent as LinearLayout

        assertEquals(0, row.indexOfChild(dateBtn))
        assertEquals(1, row.indexOfChild(timeBtn))
        val spacer = row.getChildAt(2)
        val spacerParams = spacer.layoutParams as LinearLayout.LayoutParams
        assertEquals(1f, spacerParams.weight)
        assertEquals(3, row.indexOfChild(recurringBtn))
        assertEquals("🔁", recurringBtn.text.toString())

        controller.pause().stop().destroy()
    }
}
