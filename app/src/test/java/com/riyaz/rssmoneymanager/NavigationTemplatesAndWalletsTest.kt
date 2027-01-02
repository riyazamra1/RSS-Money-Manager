package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class NavigationTemplatesAndWalletsTest {

    private lateinit var appContext: Context

    @Before
    fun setUp() {
        appContext = RuntimeEnvironment.getApplication()
        val application = appContext as? RssMoneyManagerApplication
        check(application == null || application.awaitInitialDatabaseSetup()) {
            "Application database initialization did not finish before test setup"
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE).edit().clear().apply()
    }

    @Test
    fun templateManagerSupportsAddEditDeleteAndSaveFromTransaction() {
        val added = TransactionTemplateManager.add(
            appContext,
            TransactionTemplate(
                title = "Morning Tea",
                type = "Expense",
                amountMinor = 15000L,
                count = 2L,
                category = "Beverages",
                wallet = "Cash",
                description = "Tea"
            )
        )
        assertEquals(1, TransactionTemplateManager.getAll(appContext).size)
        assertEquals("Morning Tea", TransactionTemplateManager.getAll(appContext).first().title)

        val updatedOk = TransactionTemplateManager.update(
            appContext,
            added.copy(title = "Office Tea", amountMinor = 20000L)
        )
        assertTrue(updatedOk)
        assertEquals("Office Tea", TransactionTemplateManager.getAll(appContext).first().title)
        assertEquals(20000L, TransactionTemplateManager.getAll(appContext).first().amountMinor)

        val fromTx = TransactionTemplateManager.saveFromTransaction(
            appContext,
            Transaction(
                amount = 80000L,
                description = "Cigarette",
                category = "Personal",
                date = System.currentTimeMillis(),
                type = "Expense",
                count = 5L,
                unitMinor = 16000L,
                wallet = "Cash",
                memo = "Daily pack"
            )
        )
        assertEquals("Cigarette", fromTx.title)
        assertEquals(16000L, fromTx.amountMinor)
        assertEquals(5L, fromTx.count)
        assertEquals(2, TransactionTemplateManager.getAll(appContext).size)

        assertTrue(TransactionTemplateManager.delete(appContext, added.id))
        assertEquals(1, TransactionTemplateManager.getAll(appContext).size)
    }

    @Test
    fun addTransactionCategoryDropdownIsHiddenUntilClickedAndHasTemplatesFabAndSlideMenu() {
        val controller = Robolectric.buildActivity(AddTransactionActivity::class.java).setup()
        val activity = controller.get()

        val categoryList = activity.findViewById<LinearLayout>(R.id.entry_category_grid)
        val categoryDropdown = activity.findViewById<View>(R.id.entry_category_dropdown)
        val templatesFab = activity.findViewById<View>(R.id.entry_templates_fab)
        val slideMenuBtn = activity.findViewById<View>(R.id.entry_slide_menu_button)

        // Category dropdown list must be hidden by default
        assertEquals(View.GONE, categoryList.visibility)
        assertNotNull(templatesFab)
        assertEquals(View.VISIBLE, templatesFab.visibility)
        assertNotNull(slideMenuBtn)
        assertEquals(View.VISIBLE, slideMenuBtn.visibility)

        // The current transaction form opens the shared full-screen category picker.
        categoryDropdown.performClick()
        val picker = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
            .findViewWithTag<View>("shared_category_picker")
        assertNotNull("Category selection must open the full-screen picker", picker)
        picker!!.findViewWithTag<View>("shared_category_picker_back_button")?.performClick()
        assertEquals(View.GONE, categoryList.visibility)

        controller.pause().stop().destroy()
    }

    @Test
    fun fullScreenAddWalletSavesCustomIconAndColor() {
        val controller = Robolectric.buildActivity(AddWalletActivity::class.java).setup()
        val activity = controller.get()

        val nameInput = activity.findViewById<EditText>(R.id.wallet_name_input)
        val openingInput = activity.findViewById<EditText>(R.id.wallet_opening_input)
        val colorContainer = activity.findViewById<LinearLayout>(R.id.wallet_color_palette_container)
        val iconContainer = activity.findViewById<LinearLayout>(R.id.wallet_icon_grid_container)
        val saveBtn = activity.findViewById<View>(R.id.wallet_bottom_save_button)

        assertTrue(colorContainer.childCount > 0)
        assertTrue(iconContainer.childCount > 0)

        nameInput.setText("Travel Fund")
        openingInput.setText("2500.50")

        // Pick a custom color swatch (row 0, col 2 -> Red #EF4444)
        val colorRow = colorContainer.getChildAt(0) as LinearLayout
        val colorHolder = colorRow.getChildAt(2) as LinearLayout
        colorHolder.getChildAt(0).performClick()

        // Select a non-bank wallet type so the custom wallet emoji grid is shown.
        val typeContainer = activity.findViewById<LinearLayout>(R.id.wallet_type_chips_container)
        (0 until typeContainer.childCount)
            .map { typeContainer.getChildAt(it) }
            .filterIsInstance<TextView>()
            .first { it.text.toString() == "Other" }
            .performClick()
        val iconRow = (0 until iconContainer.childCount)
            .map { iconContainer.getChildAt(it) }
            .filterIsInstance<LinearLayout>()
            .first()
        (iconRow.getChildAt(3) as ViewGroup).getChildAt(0).performClick()

        saveBtn.performClick()
        ShadowLooper.idleMainLooper()

        val rawWallets = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .getString("wallets", null)
        assertNotNull(rawWallets)
        val arr = JSONArray(rawWallets!!)
        var foundIcon = ""
        var foundColor = 0
        var foundOpening = -1L
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optString("name") == "Travel Fund") {
                foundIcon = obj.optString("icon")
                foundColor = obj.optInt("color")
                foundOpening = obj.optLong("openingMinor")
            }
        }
        assertEquals("🐷", foundIcon)
        assertEquals(Color.parseColor("#EF4444"), foundColor)
        assertEquals(250050L, foundOpening)

        controller.pause().stop().destroy()
    }

    @Test
    fun bottomNavigationOrderAndFloatingAddButtonToggleWorkProperly() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        // 1. Verify exact bottom navigation order: Transaction - Statistics - Add - Wallets - Settings
        val bottomNav = activity.findViewById<LinearLayout>(R.id.bottom_navigation)
        assertEquals(5, bottomNav.childCount)
        assertEquals(R.id.nav_home, bottomNav.getChildAt(0).id)
        assertEquals(R.id.nav_reports, bottomNav.getChildAt(1).id)
        assertEquals(R.id.nav_add_tab, bottomNav.getChildAt(2).id)
        assertEquals(R.id.nav_accounts, bottomNav.getChildAt(3).id)
        assertEquals(R.id.nav_settings, bottomNav.getChildAt(4).id)

        // Default: Floating Add is OFF -> Bottom Add tab is VISIBLE, Floating FAB is GONE
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.nav_add_tab).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.add_transaction_fab).visibility)

        // 2. Verify Home brand logo sits on the left directly BEFORE username container
        val homeLogo = activity.findViewById<View>(R.id.home_brand_logo)
        val headerRow = homeLogo.parent as LinearLayout
        val logoIdx = headerRow.indexOfChild(homeLogo)
        val userBoxIdx = headerRow.indexOfChild(activity.findViewById(R.id.home_account_header_box))
        assertTrue("Logo must appear before username", logoIdx in 1 until userBoxIdx)

        // 3. Verify slide menu buttons exist across all tabs
        assertNotNull(activity.findViewById(R.id.slide_menu_button))
        assertNotNull(activity.findViewById(R.id.reports_slide_menu_button))
        assertNotNull(activity.findViewById(R.id.accounts_slide_menu_button))
        assertNotNull(activity.findViewById(R.id.mine_slide_menu_button))

        // 4. Verify Wallets Grid (default) -> Tree -> Icon switcher
        activity.findViewById<View>(R.id.nav_accounts).performClick()
        val prefs = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
        assertEquals("grid", prefs.getString("wallet_view_mode", "grid"))

        activity.findViewById<View>(R.id.wallets_view_list_btn).performClick()
        assertEquals("tree", prefs.getString("wallet_view_mode", "grid"))

        activity.findViewById<View>(R.id.wallets_view_icon_btn).performClick()
        assertEquals("icon", prefs.getString("wallet_view_mode", "grid"))

        controller.pause().stop().destroy()

        // 5. Enable Floating Add Transaction button in Settings -> hides bottom Add tab, shows FAB!
        val settingsController = Robolectric.buildActivity(RssKitMenuActivity::class.java).setup()
        val settingsActivity = settingsController.get()
        val floatingSwitch = settingsActivity.findViewById<SwitchCompat>(R.id.cfg_floating_add_switch)
        assertFalse(floatingSwitch.isChecked)
        floatingSwitch.isChecked = true
        assertTrue(prefs.getBoolean(RssKitMenuActivity.KEY_FLOATING_ADD_BUTTON, false))
        settingsController.pause().stop().destroy()

        val main2 = Robolectric.buildActivity(MainActivity::class.java).setup()
        val mainActivity2 = main2.get()
        assertEquals(View.GONE, mainActivity2.findViewById<View>(R.id.nav_add_tab).visibility)
        assertEquals(View.VISIBLE, mainActivity2.findViewById<View>(R.id.add_transaction_fab).visibility)
        main2.pause().stop().destroy()
    }
    @Test
    fun sharedWalletPickerPreservesSavedWalletOrderInGridAndTreeModes() {
        val wallets = JSONArray().apply {
            put(org.json.JSONObject().apply { put("name", "Second Wallet"); put("type", "Bank"); put("icon", "🏦") })
            put(org.json.JSONObject().apply { put("name", "First Wallet"); put("type", "Cash"); put("icon", "💵") })
            put(org.json.JSONObject().apply { put("name", "Third Wallet"); put("type", "Savings"); put("icon", "🐷") })
        }
        appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            .edit().putString("wallets", wallets.toString()).putString("wallets_json", wallets.toString()).apply()

        val pickerController = Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val pickerActivity = pickerController.get()
        try {
            val root = pickerActivity.findViewById<android.widget.FrameLayout>(android.R.id.content)
            val overlays = mutableListOf<View>()
            CategoryWalletPickerHelper.showWalletPicker(
                context = pickerActivity,
                root = root,
                activeOverlays = overlays,
                selected = "First Wallet",
                onSelected = {}
            )

            fun optionNames(): List<String> {
                val options = mutableListOf<View>()
                fun collect(view: View) {
                    if (view.tag == "shared_wallet_option") options.add(view)
                    if (view is ViewGroup) for (index in 0 until view.childCount) collect(view.getChildAt(index))
                }
                collect(root)
                return options.map { option ->
                    fun findName(view: View): String? {
                        if (view is TextView && view.text.toString() in setOf("Second Wallet", "First Wallet", "Third Wallet")) return view.text.toString()
                        if (view is ViewGroup) for (index in 0 until view.childCount) findName(view.getChildAt(index))?.let { return it }
                        return null
                    }
                    findName(option) ?: error("Wallet option is missing its wallet name")
                }
            }

            assertEquals(listOf("Second Wallet", "First Wallet", "Third Wallet"), optionNames())
            root.findViewWithTag<View>("shared_wallet_picker_back_button")?.performClick()
            ShadowLooper.idleMainLooper()

            val treeOverlays = mutableListOf<View>()
            CategoryWalletPickerHelper.showWalletPicker(
                context = pickerActivity,
                root = root,
                activeOverlays = treeOverlays,
                selected = "First Wallet",
                onSelected = {}
            )
            val treeButton = findViewByText(root, "🌲 Tree View")
            assertNotNull(treeButton)
            treeButton!!.performClick()
            ShadowLooper.idleMainLooper()
            val treeOptions = mutableListOf<View>()
            fun collectTree(view: View) {
                if (view.tag == "shared_wallet_option") treeOptions.add(view)
                if (view is ViewGroup) for (index in 0 until view.childCount) collectTree(view.getChildAt(index))
            }
            collectTree(root)
            assertEquals(listOf("Second Wallet", "First Wallet", "Third Wallet"), treeOptions.map { option ->
                fun findName(view: View): String? {
                    if (view is TextView && view.text.toString() in setOf("Second Wallet", "First Wallet", "Third Wallet")) return view.text.toString()
                    if (view is ViewGroup) for (index in 0 until view.childCount) findName(view.getChildAt(index))?.let { return it }
                    return null
                }
                findName(option) ?: error("Tree wallet row is missing its wallet name")
            })
            root.findViewWithTag<View>("shared_wallet_picker_back_button")?.performClick()
            ShadowLooper.idleMainLooper()

            CategoryIconHelper.saveOrderedCategories(appContext, listOf("Groceries", "Dining"), "Expense")
            CategoryWalletPickerHelper.showCategoryPicker(
                context = pickerActivity,
                root = root,
                activeOverlays = mutableListOf(),
                type = "Expense",
                selected = "Dining",
                onSelected = {}
            )
            val categoryOptions = mutableListOf<View>()
            fun collectCategories(view: View) {
                if (view.tag == "shared_category_option") categoryOptions.add(view)
                if (view is ViewGroup) for (index in 0 until view.childCount) collectCategories(view.getChildAt(index))
            }
            collectCategories(root)
            assertEquals(listOf("Groceries", "Dining"), categoryOptions.map { option ->
                fun findName(view: View): String? {
                    if (view is TextView && view.text.toString() in setOf("Groceries", "Dining")) return view.text.toString()
                    if (view is ViewGroup) for (index in 0 until view.childCount) findName(view.getChildAt(index))?.let { return it }
                    return null
                }
                findName(option) ?: error("Category option is missing its category name")
            })
        } finally {
            pickerController.pause().stop().destroy()
            ShadowLooper.idleMainLooper()
        }
    }

    @Test
    fun moreBankIconsExpandsInBatchesWithoutClosingWalletScreen() {
        val controller = Robolectric.buildActivity(AddWalletActivity::class.java).setup()
        val activity = controller.get()
        val iconContainer = activity.findViewById<LinearLayout>(R.id.wallet_icon_grid_container)

        fun findMoreButton(): TextView? {
            for (index in 0 until iconContainer.childCount) {
                val child = iconContainer.getChildAt(index)
                if (child is TextView && child.text.toString().startsWith("More Bank Icons")) return child
            }
            return null
        }

        val firstMoreButton = findMoreButton()
        assertNotNull("Bank icon expansion control should be visible", firstMoreButton)
        firstMoreButton!!.performClick()
        ShadowLooper.idleMainLooper()

        assertFalse("Expanding bank logos must not finish the wallet screen", activity.isFinishing)
        val otherIconsHeaderIndex = (0 until iconContainer.childCount).firstOrNull {
            val child = iconContainer.getChildAt(it)
            child is TextView && child.text.toString() == "Other Wallet Icons"
        } ?: -1
        assertTrue("The next bank batch control should remain available", findMoreButton() != null)
        assertEquals("The first expansion should show 24 banks (8 rows of 3)", 8, otherIconsHeaderIndex - 2)

        controller.pause().stop().destroy()
    }



    private fun findViewByText(root: View, expected: String): View? {
        if (root is TextView && root.text?.toString() == expected) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findViewByText(root.getChildAt(index), expected)?.let { return it }
            }
        }
        return null
    }

}
