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
}
