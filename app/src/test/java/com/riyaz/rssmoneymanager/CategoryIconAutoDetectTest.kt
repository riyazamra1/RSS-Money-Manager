package com.riyaz.rssmoneymanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoryIconAutoDetectTest {

    @Test
    fun everydayItemKeywordsResolveToColorfulIcons() {
        assertEquals("✏️", CategoryIconHelper.suggestBadgeForName("Stationery").emoji)
        assertEquals("✏️", CategoryIconHelper.suggestBadgeForName("Stationary Items").emoji)
        assertEquals("🥦", CategoryIconHelper.suggestBadgeForName("Vegetables").emoji)
        assertEquals("🧹", CategoryIconHelper.suggestBadgeForName("Home Needs").emoji)
        assertEquals("🍗", CategoryIconHelper.suggestBadgeForName("Non Veg").emoji)
        assertEquals("🍗", CategoryIconHelper.suggestBadgeForName("Chicken Curry").emoji)
        assertEquals("🥤", CategoryIconHelper.suggestBadgeForName("Drink").emoji)
        assertEquals("🧼", CategoryIconHelper.suggestBadgeForName("Soap").emoji)
        assertEquals("🚬", CategoryIconHelper.suggestBadgeForName("Cigarette").emoji)
        assertEquals("👟", CategoryIconHelper.suggestBadgeForName("Shoe").emoji)
        assertEquals("👜", CategoryIconHelper.suggestBadgeForName("Bag").emoji)
        assertEquals("🎒", CategoryIconHelper.suggestBadgeForName("School Backpack").emoji)

        // Non-veg must never be shadowed by veg
        assertFalse(CategoryIconHelper.suggestBadgeForName("Non-Veg Items").emoji == "🥦")
        assertTrue(CategoryIconHelper.ICON_SECTIONS.size >= 11)
    }

    @Test
    fun onlineIconSearchJsonParsersExtractCleanUniqueIcons() {
        val emojisWorldPayload = """
            {
              "results": [
                {"emoji": "🧼", "name": "soap"},
                {"emoji": "🫧", "name": "bubbles"},
                {"emoji": "🧼", "name": "soap duplicate"}
              ]
            }
        """.trimIndent()
        val parsedWorld = OnlineIconSearchHelper.parseEmojisWorldJson(emojisWorldPayload).map { it.emoji }
        assertEquals(listOf("🧼", "🫧"), parsedWorld)

        val emojiFamilyPayload = """
            [
              {"emoji": "🎒", "annotation": "backpack"},
              {"emoji": "👜", "annotation": "handbag"}
            ]
        """.trimIndent()
        val parsedFamily = OnlineIconSearchHelper.parseEmojiFamilyJson(emojiFamilyPayload).map { it.emoji }
        assertEquals(listOf("🎒", "👜"), parsedFamily)
    }

    @Test
    fun categoryEditorIncomeTabSavesIntoIncomeCategoriesOnly() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE).edit()
            .clear().putBoolean("category_auto_detect_online_icons", false).commit()

        val intent = android.content.Intent(context, CategoryManagerActivity::class.java)
            .putExtra(CategoryManagerActivity.EXTRA_OPEN_CREATE, true)
        val controller = org.robolectric.Robolectric.buildActivity(CategoryManagerActivity::class.java, intent).setup()
        val activity = controller.get()

        activity.findViewById<android.view.View>(R.id.editor_type_income_tab).performClick()
        activity.findViewById<android.widget.EditText>(R.id.editor_name_input).setText("Consulting Income")
        activity.findViewById<android.view.View>(R.id.editor_save_button).performClick()

        assertTrue(CategoryIconHelper.loadOrderedCategories(context, "Income").contains("Consulting Income"))
        assertFalse(CategoryIconHelper.loadOrderedCategories(context, "Expense").contains("Consulting Income"))
        controller.pause().stop().destroy()
    }
}
