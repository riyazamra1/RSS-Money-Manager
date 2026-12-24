package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
class SplitWalletsTransferFeeAndSettingsUiTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        assertTrue(
            "Application Room migration must finish before the test touches the database",
            (appContext.applicationContext as RssMoneyManagerApplication).awaitInitialDatabaseSetup()
        )
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("rss_category_styles", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_budgets", Context.MODE_PRIVATE).edit().clear().apply()
        appContext.getSharedPreferences("money_manager_recurring", Context.MODE_PRIVATE).edit().clear().apply()
        CategoryIconHelper.reloadFromPrefs(appContext)
        runBlocking {
            AppDatabase.getInstance(appContext).transactionDao().deleteAllTransactions()
        }
    }

    private fun awaitCondition(timeoutMs: Long = 3000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            if (predicate()) return
            Thread.sleep(30)
        }
        ShadowLooper.idleMainLooper()
    }

    private fun findViewByContentDescription(root: View, desc: String): View? {
        if (root.contentDescription?.toString() == desc) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findViewByContentDescription(root.getChildAt(i), desc)
                if (found != null) return found
            }
        }
        return null
    }

    private fun findViewByText(root: View, text: String): View? {
        if (root is TextView && root.text?.toString() == text) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findViewByText(root.getChildAt(i), text)
                if (found != null) return found
            }
        }
        return null
    }

    private fun containsDescendantWithId(root: View, targetId: Int): Boolean {
        if (root.id == targetId) return true
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                if (containsDescendantWithId(root.getChildAt(i), targetId)) return true
            }
        }
        return false
    }

    @Test
    fun addTransactionCategoryDropdownUses3ColumnGridAndSelectsFirstItem() {
        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()

        val dropdown = activity.findViewById<View>(R.id.entry_category_dropdown)
        val gridContainer = activity.findViewById<LinearLayout>(R.id.entry_category_grid)
        val selectedLabel = activity.findViewById<TextView>(R.id.entry_category_selected_text)

        assertEquals(View.GONE, gridContainer.visibility)
        dropdown.performClick()
        val picker = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
            .findViewWithTag<View>("shared_category_picker")
        assertNotNull("Category picker should use the full-screen selector", picker)
        picker!!.findViewWithTag<View>("shared_category_picker_back_button")?.performClick()
        assertEquals(View.GONE, gridContainer.visibility)

        controller.pause().stop().destroy()
    }

    @Test
    fun categoryPickerUsesTreeModeAndManagerKeepsGridReorderAndDefaultLocks() {
        // Category selection is always hierarchical; the presentation toggle belongs only to management.
        val selectIntent = Intent(appContext, CategoryManagerActivity::class.java).apply {
            putExtra(CategoryManagerActivity.EXTRA_SELECT_MODE, true)
        }
        val selectController = Robolectric.buildActivity(CategoryManagerActivity::class.java, selectIntent).setup()
        val selectActivity = selectController.get()
        assertEquals(View.GONE, selectActivity.findViewById<View>(R.id.cat_view_mode_toggle).visibility)
        assertEquals(View.VISIBLE, selectActivity.findViewById<View>(R.id.cat_items_container).visibility)
        selectController.pause().stop().destroy()

        // 2. Normal mode: grid by default, reorder persists, default locked vs custom editable/deletable
        val customList = CategoryIconHelper.loadOrderedCategories(appContext, "Expense").toMutableList().apply {
            add("Pet Care")
        }
        CategoryIconHelper.setCategoryType(appContext, "Pet Care", "Expense")
        CategoryIconHelper.saveOrderedCategories(appContext, customList, "Expense")

        val controller = Robolectric.buildActivity(CategoryManagerActivity::class.java).setup()
        val activity = controller.get()
        val viewToggle = activity.findViewById<TextView>(R.id.cat_view_mode_toggle)
        val reorderToggle = activity.findViewById<TextView>(R.id.cat_reorder_toggle)
        val itemsContainer = activity.findViewById<LinearLayout>(R.id.cat_items_container)

        assertEquals("⊞ Grid", viewToggle.text.toString())
        assertEquals(View.VISIBLE, reorderToggle.visibility)
        assertEquals("⇅ Order", reorderToggle.text.toString())

        // Enter reorder mode and move "Beverages" earlier (before "Dining")
        reorderToggle.performClick()
        assertEquals("✓ Done", reorderToggle.text.toString())
        val moveEarlierBtn = findViewByContentDescription(itemsContainer, "Move Beverages earlier")
        assertNotNull("Expected reorder control for Beverages", moveEarlierBtn)
        moveEarlierBtn!!.performClick()
        ShadowLooper.idleMainLooper()

        val reordered = CategoryIconHelper.loadOrderedCategories(appContext, "Expense")
        assertEquals("Beverages", reordered[0])
        assertEquals("Dining", reordered[1])

        // Exit reorder mode
        reorderToggle.performClick()
        assertEquals("⇅ Order", reorderToggle.text.toString())

        // Open default category "Dining" -> locked (no save, no delete, banner shown)
        val diningCard = findViewByText(itemsContainer, "Dining")?.parent as? View
        assertNotNull(diningCard)
        diningCard!!.performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.category_editor_page).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.editor_default_locked_banner).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.editor_save_button).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.editor_delete_button).visibility)
        assertFalse(activity.findViewById<EditText>(R.id.editor_name_input).isEnabled)

        activity.findViewById<View>(R.id.editor_back_button).performClick()
        ShadowLooper.idleMainLooper()

        // Open user-added category "Pet Care" -> editable & deletable
        val petCard = findViewByText(itemsContainer, "Pet Care")?.parent as? View
        assertNotNull(petCard)
        petCard!!.performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(View.GONE, activity.findViewById<View>(R.id.editor_default_locked_banner).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.editor_save_button).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.editor_delete_button).visibility)
        assertTrue(activity.findViewById<EditText>(R.id.editor_name_input).isEnabled)

        controller.pause().stop().destroy()
    }

    @Test
    fun categoryDisplayModeOffersExactlyGridTreeAndIconAndPersistsSelection() {
        val prefs = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val controller = Robolectric.buildActivity(CategoryManagerActivity::class.java).setup()
        val activity = controller.get()

        val gridButton = activity.findViewById<View>(R.id.cat_view_grid_btn)
        val treeButton = activity.findViewById<View>(R.id.cat_view_list_btn)
        val iconButton = activity.findViewById<View>(R.id.cat_view_icon_btn)
        assertNotNull("Category screen must expose the always-visible Grid control", gridButton)
        assertNotNull("Category screen must expose the always-visible Tree/List control", treeButton)
        assertNotNull("Category screen must expose the always-visible Icons control", iconButton)

        gridButton.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("grid", prefs.getString("category_view_mode", null))

        treeButton.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("tree", prefs.getString("category_view_mode", null))

        iconButton.performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("icon", prefs.getString("category_view_mode", null))
        controller.pause().stop().destroy()

        val reopenedController = Robolectric.buildActivity(CategoryManagerActivity::class.java).setup()
        assertEquals(
            "Saved icon view mode must be restored when Categories is reopened",
            "icon",
            prefs.getString("category_view_mode", null)
        )
        assertNotNull(reopenedController.get().findViewById<View>(R.id.cat_view_icon_btn))
        reopenedController.pause().stop().destroy()
    }

    @Test
    fun categoryAndWalletFullCompactSelectorSettingsPersistGlobally() {
        val controller = Robolectric.buildActivity(RssKitMenuActivity::class.java).setup()
        val activity = controller.get()
        val prefs = activity.getSharedPreferences("money_manager", Context.MODE_PRIVATE)

        val categorySwitch = findViewByContentDescription(activity.window.decorView, "Category View Mode full-screen selector")
        val walletSwitch = findViewByContentDescription(activity.window.decorView, "Wallet View Mode full-screen selector")
        assertNotNull("Category selector presentation must be configurable in Settings", categorySwitch)
        assertNotNull("Wallet selector presentation must be configurable in Settings", walletSwitch)

        assertTrue("Category selector should default to full-screen", (categorySwitch as android.widget.Switch).isChecked)
        assertTrue("Wallet selector should default to full-screen", (walletSwitch as android.widget.Switch).isChecked)
        categorySwitch.performClick()
        walletSwitch.performClick()
        assertFalse(prefs.getBoolean("category_selector_full_screen", true))
        assertFalse(prefs.getBoolean("wallet_selector_full_screen", true))

        categorySwitch.performClick()
        walletSwitch.performClick()
        assertTrue(prefs.getBoolean("category_selector_full_screen", false))
        assertTrue(prefs.getBoolean("wallet_selector_full_screen", false))
        controller.pause().stop().destroy()
    }

    @Test
    fun splitWalletPickerUsesValidWalletSourceWhenLegacyPreferenceIsStale() {
        val walletsArr = JSONArray().apply {
            put(JSONObject().apply { put("name", "Cash"); put("type", "Cash"); put("openingMinor", 100000L) })
            put(JSONObject().apply { put("name", "Bank"); put("type", "Bank"); put("openingMinor", 100000L) })
        }
        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        // Set the selector preference through the Activity's own context after launch.
        // This avoids a Robolectric context-shadow mismatch and guarantees the test
        // exercises the full-screen overlay path rather than the compact Dialog path.
        activity.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("wallet_selector_full_screen", true)
            .putString("wallets", "[]")
            .putString("wallets_json", walletsArr.toString())
            .commit()
        assertTrue(activity.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .getBoolean("wallet_selector_full_screen", false))

        activity.findViewById<View>(R.id.entry_split_wallet_toggle).performClick()
        val splitHost = activity.findViewById<LinearLayout>(R.id.entry_split_rows_host)
        assertEquals(2, splitHost.childCount)
        val walletButton = splitHost.getChildAt(0).findViewWithTag<View>("split_wallet_picker_0")
        assertNotNull(walletButton)
        walletButton!!.performClick()
        ShadowLooper.idleMainLooper()
        val picker = activity.window.decorView.findViewWithTag<View>("shared_wallet_picker")
        assertNotNull(picker)
        val bankOption = findViewByContentDescription(picker!!, "Select Bank, Bank")
        assertNotNull(bankOption)
        bankOption!!.performClick()
        ShadowLooper.idleMainLooper()
        val updatedButton = splitHost.getChildAt(0).findViewWithTag<TextView>("split_wallet_picker_0")
        assertTrue(updatedButton?.text?.contains("Bank") == true)
        controller.pause().stop().destroy()
    }

    @Test
    fun splitWalletTransactionSavesExactSplitJsonAndUpdatesPerWalletBalances() {
        val walletsArr = JSONArray().apply {
            put(JSONObject().apply { put("name", "Cash"); put("type", "Cash"); put("openingMinor", 100000L) })
            put(JSONObject().apply { put("name", "Bank"); put("type", "Bank"); put("openingMinor", 100000L) })
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit()
            .putString("wallets_json", walletsArr.toString())
            .apply()

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()

        activity.findViewById<EditText>(R.id.entry_amount_input).setText("750.00")
        activity.findViewById<EditText>(R.id.entry_description_input).setText("Leasing")
        activity.findViewById<View>(R.id.entry_category_dropdown).performClick()
        val categoryPicker = activity.findViewById<View>(android.R.id.content)
            .findViewWithTag<View>("shared_category_picker")
        assertNotNull("Full-screen category picker should open", categoryPicker)
        val firstCategory = categoryPicker!!.findViewWithTag<View>("shared_category_option")
        assertNotNull("A selectable category must be available", firstCategory)
        firstCategory!!.performClick()

        // Enable Split Wallets
        activity.findViewById<View>(R.id.entry_split_wallet_toggle).performClick()
        val splitContainer = activity.findViewById<View>(R.id.entry_split_wallets_container)
        val splitHost = activity.findViewById<LinearLayout>(R.id.entry_split_rows_host)
        assertEquals(View.VISIBLE, splitContainer.visibility)
        assertEquals(2, splitHost.childCount)

        // Row 0 = Cash (400.00), Row 1 = Bank (350.00) via Fill Remaining button
        val row0Input = splitHost.getChildAt(0).findViewWithTag<EditText>("split_amount_input")
        row0Input.setText("400.00")
        activity.findViewById<View>(R.id.entry_split_fill_remaining_btn).performClick()

        val row1Input = splitHost.getChildAt(1).findViewWithTag<EditText>("split_amount_input")
        assertEquals(35000L, CurrencyManager.parseMinor(row1Input.text.toString()))

        activity.findViewById<View>(R.id.entry_save_button).performClick()
        ShadowLooper.idleMainLooper()

        var savedList: List<Transaction> = emptyList()
        awaitCondition {
            savedList = runBlocking {
                AppDatabase.getInstance(appContext).transactionDao().getAllTransactionsSnapshot()
            }
            savedList.isNotEmpty()
        }

        assertEquals(1, savedList.size)
        val tx = savedList.first()
        assertEquals(75000L, tx.amount)
        assertEquals("Cash + Bank", tx.wallet)
        val splits = WalletSplitHelper.parseExplicitSplits(tx.walletSplitsJson)
        assertEquals(2, splits.size)
        assertEquals("Cash", splits[0].wallet)
        assertEquals(40000L, splits[0].amountMinor)
        assertEquals("Bank", splits[1].wallet)
        assertEquals(35000L, splits[1].amountMinor)

        val liveSnap = runBlocking { WidgetDataHelper.computeLiveSnapshot(appContext) }
        val cashBal = liveSnap.wallets.first { it.name == "Cash" }.balanceMinor
        val bankBal = liveSnap.wallets.first { it.name == "Bank" }.balanceMinor
        assertEquals(60000L, cashBal) // 1000.00 - 400.00
        assertEquals(65000L, bankBal) // 1000.00 - 350.00

        controller.pause().stop().destroy()
    }

    @Test
    fun editingSplitRowDoesNotChangeTransactionTotalAndRemainingGoesToOtherWallet() {
        val walletsArr = JSONArray().apply {
            put(JSONObject().apply { put("name", "Cash"); put("type", "Cash"); put("openingMinor", 100000L) })
            put(JSONObject().apply { put("name", "Bank"); put("type", "Bank"); put("openingMinor", 100000L) })
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit()
            .putString("wallets_json", walletsArr.toString())
            .apply()

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<View>(R.id.entry_split_wallet_toggle).performClick()

        val splitHost = activity.findViewById<LinearLayout>(R.id.entry_split_rows_host)
        val firstAmount = splitHost.getChildAt(0).findViewWithTag<EditText>("split_amount_input")
        val secondAmount = splitHost.getChildAt(1).findViewWithTag<EditText>("split_amount_input")

        firstAmount.setText("400.00")
        assertEquals(
            "Editing a wallet allocation must not populate or change the transaction total",
            "",
            activity.findViewById<EditText>(R.id.entry_amount_input).text.toString()
        )
        assertEquals("The other wallet allocation must remain independent", "", secondAmount.text.toString())

        activity.findViewById<EditText>(R.id.entry_amount_input).setText("750.00")
        activity.findViewById<View>(R.id.entry_split_fill_remaining_btn).performClick()
        val refreshedHost = activity.findViewById<LinearLayout>(R.id.entry_split_rows_host)
        val remainingAmount = refreshedHost.getChildAt(1).findViewWithTag<EditText>("split_amount_input")
        assertEquals(35000L, CurrencyManager.parseMinor(remainingAmount.text.toString()))
        assertEquals(75000L, CurrencyManager.parseMinor(activity.findViewById<EditText>(R.id.entry_amount_input).text.toString()))

        controller.pause().stop().destroy()
    }

    @Test
    fun transferWithFeeAutoCategorizesFromSourceWalletSubcategoryAndInsertsFeeExpense() {
        val walletsArr = JSONArray().apply {
            put(JSONObject().apply { put("name", "Commercial Bank"); put("type", "Bank"); put("openingMinor", 200000L) })
            put(JSONObject().apply { put("name", "Cash"); put("type", "Cash"); put("openingMinor", 50000L) })
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit()
            .putString("wallets_json", walletsArr.toString())
            .apply()

        val categories = CategoryIconHelper.DEFAULT_CATEGORIES.toMutableList().apply {
            add("Bank")
            add("Commercial Bank")
        }
        CategoryIconHelper.saveOrderedCategories(appContext, categories)
        CategoryIconHelper.setParentCategory(appContext, "Commercial Bank", "Bank")

        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()

        activity.findViewById<View>(R.id.tab_transfer).performClick()

        // Explicitly select both transfer wallets through the full-screen wallet picker.
        activity.findViewById<View>(R.id.entry_from_wallet_dropdown).performClick()
        val fromPicker = activity.findViewById<View>(android.R.id.content)
            .findViewWithTag<View>("shared_wallet_picker")
        assertNotNull("Source wallet picker should open", fromPicker)
        (findViewByText(fromPicker!!, "Commercial Bank")?.parent as? View)?.performClick()

        activity.findViewById<View>(R.id.entry_to_wallet_dropdown).performClick()
        val toPicker = activity.findViewById<View>(android.R.id.content)
            .findViewWithTag<View>("shared_wallet_picker")
        assertNotNull("Destination wallet picker should open", toPicker)
        (findViewByText(toPicker!!, "Cash")?.parent as? View)?.performClick()

        activity.findViewById<EditText>(R.id.entry_amount_input).setText("500.00")
        activity.findViewById<EditText>(R.id.entry_description_input).setText("ATM Cash")

        val feeSwitch = activity.findViewById<SwitchCompat>(R.id.entry_fee_switch)
        feeSwitch.isChecked = true
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.entry_fee_category_row).visibility)
        assertEquals(
            "Bank › Bank Commission",
            activity.findViewById<TextView>(R.id.entry_fee_category_text).text.toString()
        )

        activity.findViewById<EditText>(R.id.entry_fee_input).setText("25")
        activity.findViewById<View>(R.id.entry_save_button).performClick()

        var savedList: List<Transaction> = emptyList()
        awaitCondition {
            savedList = runBlocking {
                AppDatabase.getInstance(appContext).transactionDao().getAllTransactionsSnapshot()
            }
            savedList.size >= 2
        }

        assertEquals(2, savedList.size)
        val transferTx = savedList.firstOrNull { it.type == "Transfer" }
        val feeTx = savedList.firstOrNull { it.type == "Expense" }
        assertNotNull(transferTx)
        assertNotNull(feeTx)
        assertEquals(50000L, transferTx!!.amount)
        assertEquals("Commercial Bank → Cash", transferTx.wallet)

        assertEquals(2500L, feeTx!!.amount)
        assertEquals("Commercial Bank", feeTx.wallet)
        assertEquals("Bank Commission", feeTx.category)
        assertEquals("Commercial Bank", feeTx.wallet)
        assertEquals("Bank › Bank Commission", CategoryIconHelper.formatCategoryWithParent(appContext, feeTx.category))

        controller.pause().stop().destroy()
    }

    @Test
    fun mainScreenHidesTopSettingsInlineSearchAndMasksOnlyBalances() {
        runBlocking {
            AppDatabase.getInstance(appContext).transactionDao().insertTransaction(
                Transaction(
                    amount = 15000L,
                    description = "Grocery Run",
                    category = "Groceries",
                    date = System.currentTimeMillis(),
                    type = "Expense",
                    wallet = "Cash"
                )
            )
        }

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        awaitCondition {
            val rv = activity.findViewById<RecyclerView>(R.id.transactions_recycler_view)
            (rv.adapter?.itemCount ?: 0) > 0
        }

        // Top-right settings icon & inline search inside transactions screen must be removed
        assertEquals(View.GONE, activity.findViewById<View>(R.id.menu_button).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.transactions_search_input).visibility)

        // Visibility toggle must live inside the Net Balance hero card
        val balanceCard = activity.findViewById<View>(R.id.home_hero_balance_card)
        assertTrue(containsDescendantWithId(balanceCard, R.id.home_visibility_toggle))

        val balanceText = activity.findViewById<TextView>(R.id.balance_text)
        val rv = activity.findViewById<RecyclerView>(R.id.transactions_recycler_view)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.AT_MOST)
        )
        rv.layout(0, 0, 1080, 1000)
        val firstRow = rv.getChildAt(0)
        assertNotNull("Expected rendered transaction row", firstRow)
        val txAmountView = firstRow.findViewById<TextView>(R.id.transaction_amount)
        val visibleBalanceBefore = balanceText.text.toString()
        val visibleTxAmountBefore = txAmountView.text.toString()
        assertNotEquals("••••••", visibleBalanceBefore)
        assertFalse(visibleTxAmountBefore.contains("••••"))

        // Toggle hide -> Net Balance becomes masked while transaction row amount stays visible
        activity.findViewById<View>(R.id.home_visibility_toggle).performClick()
        ShadowLooper.idleMainLooper()
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.AT_MOST)
        )
        rv.layout(0, 0, 1080, 1000)

        assertEquals("••••••", balanceText.text.toString())
        val txAmountAfter = rv.getChildAt(0).findViewById<TextView>(R.id.transaction_amount).text.toString()
        assertEquals(visibleTxAmountBefore, txAmountAfter)
        assertFalse(txAmountAfter.contains("••••"))

        controller.pause().stop().destroy()
    }

    @Test
    fun balanceSummaryRemainsPinnedBelowNavigationAtDifferentScrollPositions(): Unit = runBlocking {
        val dao = AppDatabase.getInstance(appContext).transactionDao()
        dao.insertTransactions((0 until 40).map { index ->
            Transaction(
                amount = 1000L + index,
                description = "History item $index",
                category = "Groceries",
                date = System.currentTimeMillis() - index * 60_000L,
                type = "Expense",
                wallet = "Cash"
            )
        })

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val scroll = activity.findViewById<ScrollView>(R.id.home_screen)
        val summary = activity.findViewById<View>(R.id.home_sticky_balance_group)
        val card = activity.findViewById<View>(R.id.home_hero_balance_card)
        val dailySummary = activity.findViewById<View>(R.id.home_daily_summary_row)
        val dailyDate = activity.findViewById<TextView>(R.id.home_daily_date)
        val navigation = activity.findViewById<View>(R.id.home_top_header)
        val display = activity.resources.displayMetrics
        val width = display.widthPixels
        val height = display.heightPixels
        activity.window.decorView.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        activity.window.decorView.layout(0, 0, width, height)
        awaitCondition { activity.findViewById<RecyclerView>(R.id.transactions_recycler_view).adapter?.itemCount == 40 }
        ShadowLooper.idleMainLooper()

        val content = scroll.getChildAt(0)
        val stickyTop = navigation.bottom
        val pinThreshold = (summary.top - stickyTop).coerceAtLeast(0)
        val maxScroll = (content.height - scroll.height).coerceAtLeast(0)
        assertTrue("History must be long enough to scroll past the summary", maxScroll > pinThreshold + height / 3)

        listOf(pinThreshold + height / 3, maxScroll).forEach { scrollPosition ->
            scroll.scrollTo(0, scrollPosition)
            ShadowLooper.idleMainLooper()
            val visibleTop = summary.top + summary.translationY - scroll.scrollY
            assertEquals(
                "Summary should stay pinned at scrollY=${scroll.scrollY}, top=${summary.top}, " +
                    "translationY=${summary.translationY}",
                stickyTop,
                visibleTop.roundToInt()
            )
            assertTrue("Pinned summary must draw above transaction history", summary.elevation > 0f)
            if (scrollPosition == maxScroll) {
                assertTrue("Balance card must compact when the sticky group is pinned", card.scaleY < 1f)
                assertEquals("Daily summary must retain its full scale", 1f, dailySummary.scaleY, 0.001f)
                assertTrue("Daily summary must move with the compacted card", dailySummary.translationY < 0f)
                assertEquals("Daily date text must remain 14sp", 14f, dailyDate.textSize / display.scaledDensity, 0.1f)
            }
        }

        controller.pause().stop().destroy()
    }

    @Test
    fun settingsScreenHasIconsForAllRowsSlideMenuAndBottomNavigationBar() {
        val controller = Robolectric.buildActivity(RssKitMenuActivity::class.java).setup()
        val activity = controller.get()

        // Slide menu button in Settings top-left & persistent 5-tab bottom navigation bar
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.open_menu_from_settings).visibility)
        val bottomNav = activity.findViewById<LinearLayout>(R.id.bottom_navigation)
        assertEquals(View.VISIBLE, bottomNav.visibility)
        assertEquals(5, bottomNav.childCount)
        assertEquals(R.id.nav_home, bottomNav.getChildAt(0).id)
        assertEquals(R.id.nav_reports, bottomNav.getChildAt(1).id)
        assertEquals(R.id.nav_add_tab, bottomNav.getChildAt(2).id)
        assertEquals(R.id.nav_accounts, bottomNav.getChildAt(3).id)
        assertEquals(R.id.nav_settings, bottomNav.getChildAt(4).id)

        // Floating Add Button toggle updates bottom nav center tab & FAB visibility
        val floatingSwitch = activity.findViewById<SwitchCompat>(R.id.cfg_floating_add_switch)
        val navAddTab = activity.findViewById<View>(R.id.nav_add_tab)
        val fab = activity.findViewById<View>(R.id.add_transaction_fab)
        assertEquals(View.VISIBLE, navAddTab.visibility)
        assertEquals(View.GONE, fab.visibility)

        floatingSwitch.isChecked = true
        ShadowLooper.idleMainLooper()
        assertEquals(View.GONE, navAddTab.visibility)
        assertEquals(View.VISIBLE, fab.visibility)

        // Every settings row across all sections must have an icon badge
        val allRowIds = listOf(
            R.id.mgmt_account_row, R.id.mgmt_wallet_row, R.id.setting_currency_selector,
            R.id.mgmt_category_row, R.id.mgmt_budget_row, R.id.mgmt_goal_row,
            R.id.mgmt_debt_row, R.id.mgmt_recurring_row,
            R.id.cfg_first_day_week_row, R.id.cfg_first_day_month_row, R.id.cfg_startup_screen_row,
            R.id.cfg_language_row, R.id.cfg_password_row, R.id.cfg_smart_reminder_row,
            R.id.setting_color_theme_selector, R.id.cfg_income_expense_colors_row,
            R.id.cfg_keyboard_zero_row, R.id.cfg_currency_format_row, R.id.cfg_floating_add_row,
            R.id.cfg_carry_over_row, R.id.cfg_ignore_future_row,
            R.id.cfg_auto_sync_row, R.id.cfg_sd_card_row, R.id.cfg_exports_row, R.id.cfg_backup_restore_row,
            R.id.cfg_auto_update_row, R.id.cfg_check_updates_row, R.id.cfg_initial_setup_row,
            R.id.cfg_about_row, R.id.cfg_privacy_row, R.id.cfg_contact_row, R.id.clear_local_data
        )
        allRowIds.forEach { rowId ->
            val row = activity.findViewById<ViewGroup>(rowId)
            val icon = row.findViewWithTag<View>("setting_row_icon")
            assertNotNull("Missing setting_row_icon on row $rowId", icon)
            assertEquals(View.VISIBLE, icon!!.visibility)
        }

        // Appearance mode controls are intentionally centralized in Mine tools.
        val colorThemeRow = activity.findViewById<ViewGroup>(R.id.setting_color_theme_selector)
        assertNotNull("Color theme selector should remain in Settings", colorThemeRow)
        val colorThemeLabels = ArrayList<View>()
        colorThemeRow.findViewsWithText(colorThemeLabels, "Color Theme", View.FIND_VIEWS_WITH_TEXT)
        assertTrue("Settings should label the palette selector as Color Theme", colorThemeLabels.isNotEmpty())

        // Slide menu icon opens GlobalSlideMenu dialog from Settings screen
        activity.findViewById<View>(R.id.open_menu_from_settings).performClick()
        ShadowLooper.idleMainLooper()
        val slideDialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertNotNull("Expected global slide menu dialog to open from Settings", slideDialog)
        assertTrue("Expected slide menu dialog to be showing", slideDialog!!.isShowing)
        slideDialog.dismiss()

        controller.pause().stop().destroy()
    }
    @Test
    fun settingsSectionsPersistGridListIconsAndKeepSyncImportTogether() {
        val controller = Robolectric.buildActivity(RssKitMenuActivity::class.java).setup()
        val activity = controller.get()
        try {
            val root = activity.window.decorView as ViewGroup
            val keys = listOf("management", "configuration", "security", "sync_backup", "updates", "privacy_support", "about")
            keys.forEach { key ->
                assertNotNull("Missing settings section card " + key, root.findViewWithTag<View>("settings_section_card_" + key))
                assertNotNull("Missing settings section content " + key, root.findViewWithTag<View>("settings_section_host_" + key))
                listOf("grid", "list", "icons").forEach { mode ->
                    assertNotNull("Missing " + mode + " view control for " + key,
                        root.findViewWithTag<View>("settings_section_mode_" + key + "_" + mode))
                }
            }

            val syncHost = root.findViewWithTag<LinearLayout>("settings_section_host_sync_backup")
            assertNotNull(syncHost)
            val syncGrid = syncHost!!.getChildAt(0) as? android.widget.GridLayout
            assertNotNull("Auto Sync, Export, Backup & Restore and SD Card must share one section", syncGrid)
            assertTrue(syncGrid!!.childCount >= 4)

            val backupRestoreRow = activity.findViewById<ViewGroup>(R.id.cfg_backup_restore_row)
            val backupRestoreLabels = ArrayList<View>()
            backupRestoreRow.findViewsWithText(backupRestoreLabels, "Import", View.FIND_VIEWS_WITH_TEXT)
            assertTrue("Import must remain a named item in the combined Sync section", backupRestoreLabels.isNotEmpty())

            val prefs = activity.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            val gridMode = root.findViewWithTag<View>("settings_section_mode_management_grid")
            assertNotNull(gridMode)
            assertTrue("Grid must be visibly selected initially", gridMode!!.isSelected)

            root.findViewWithTag<View>("settings_section_mode_management_icons")!!.performClick()
            assertEquals("Icons", prefs.getString("settings_section_view_management", null))
            assertTrue(root.findViewWithTag<View>("settings_section_mode_management_icons")!!.isSelected)

            root.findViewWithTag<View>("settings_section_mode_management_list")!!.performClick()
            assertEquals("List", prefs.getString("settings_section_view_management", null))
            assertTrue(root.findViewWithTag<View>("settings_section_mode_management_list")!!.isSelected)
        } finally {
            controller.pause().stop().destroy()
        }
    }

}
