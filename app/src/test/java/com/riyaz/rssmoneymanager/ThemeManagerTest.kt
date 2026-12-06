package com.riyaz.rssmoneymanager

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeManagerTest {

    @Before
    fun resetThemePrefs() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_LIGHT)
        ThemeManager.setColorTheme(context, "gold")
    }

    @Test
    fun appearanceToggleSwitchesBetweenLightAndDarkAndPersists() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(ThemeManager.APPEARANCE_LIGHT, ThemeManager.getAppearanceMode(context))
        assertFalse(ThemeManager.isDarkActive(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.getDefaultNightMode())

        val afterFirstToggle = ThemeManager.toggleLightDark(context)
        assertEquals(ThemeManager.APPEARANCE_DARK, afterFirstToggle)
        assertTrue(ThemeManager.isDarkActive(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())

        val afterSecondToggle = ThemeManager.toggleLightDark(context)
        assertEquals(ThemeManager.APPEARANCE_LIGHT, afterSecondToggle)
        assertFalse(ThemeManager.isDarkActive(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.getDefaultNightMode())

        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_SYSTEM)
        assertEquals(ThemeManager.APPEARANCE_SYSTEM, ThemeManager.getAppearanceMode(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())
    }

    @Test
    fun colorThemesPersistAndUpdateMainActivitySwatches() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(6, ThemeManager.AVAILABLE_THEMES.size)
        assertEquals("gold", ThemeManager.getColorTheme(context).id)

        ThemeManager.setColorTheme(context, "emerald")
        assertEquals("emerald", ThemeManager.getColorTheme(context).id)
        assertEquals("Emerald Mint", ThemeManager.getColorTheme(context).displayName)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        // Switch to Mine tab and verify 6 color theme swatches are rendered
        activity.findViewById<View>(R.id.nav_more).performClick()
        val swatches = activity.findViewById<LinearLayout>(R.id.mine_theme_swatches)
        assertEquals(6, swatches.childCount)

        // Tap the 3rd theme (Ocean Blue) and verify label & persistence update live
        swatches.getChildAt(2).performClick()
        assertEquals("ocean", ThemeManager.getColorTheme(activity).id)
        val label = activity.findViewById<TextView>(R.id.mine_theme_label).text.toString()
        assertEquals("Ocean Blue", label)

        // Tap the quick Home Light/Dark toggle and verify Dark appearance activates
        activity.findViewById<View>(R.id.nav_home).performClick()
        activity.findViewById<View>(R.id.home_theme_toggle).performClick()
        assertEquals(ThemeManager.APPEARANCE_DARK, ThemeManager.getAppearanceMode(activity))

        controller.pause().stop().destroy()
    }

    @Test
    fun settingsSystemAppearanceSelectionPersistsWithoutLeavingSettingsFlow() {
        val context = RuntimeEnvironment.getApplication()
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_DARK)

        val controller = Robolectric.buildActivity(RssKitMenuActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<View>(R.id.theme_system).performClick()

        assertEquals(ThemeManager.APPEARANCE_SYSTEM, ThemeManager.getAppearanceMode(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())
        controller.pause().stop().destroy()
    }

    @Test
    fun transactionHistorySwitchesBetweenGridAndListAndPersistsChoice() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
            .edit().putString("transaction_history_view_mode", "grid").commit()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val history = activity.findViewById<RecyclerView>(R.id.transactions_recycler_view)
        assertTrue(history.layoutManager is GridLayoutManager)

        activity.findViewById<View>(R.id.history_view_toggle).performClick()
        assertTrue(history.layoutManager is LinearLayoutManager)
        assertEquals(
            "list",
            context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
                .getString("transaction_history_view_mode", null)
        )
        controller.pause().stop().destroy()
    }
}
