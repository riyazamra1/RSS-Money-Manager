package com.riyaz.rssmoneymanager

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.LEGACY)
class ThemeManagerTest {

    @Before
    fun resetThemePrefs() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        ThemeManager.setAppearanceEnabled(context, true)
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_LIGHT)
        ThemeManager.setColorTheme(context, "gold")
    }

    @After
    fun resetGlobalThemeAfterTest() {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
    }

    @Test
    fun appearanceToggleSwitchesBetweenLightAndDarkAndPersists() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(ThemeManager.APPEARANCE_LIGHT, ThemeManager.getAppearanceMode(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.getDefaultNightMode())

        val afterFirstToggle = ThemeManager.toggleLightDark(context)
        assertEquals(ThemeManager.APPEARANCE_DARK, afterFirstToggle)
        // Application context resources are not recreated by AppCompatDelegate.
        // Verify the requested global mode here; Activity resource behavior is covered below.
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
    fun appearanceOffUsesSystemAndPreservesPreferredMode() {
        val context = RuntimeEnvironment.getApplication()
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_DARK)
        ThemeManager.setAppearanceEnabled(context, false)

        assertFalse(ThemeManager.isAppearanceEnabled(context))
        assertEquals(ThemeManager.APPEARANCE_DARK, ThemeManager.getAppearanceMode(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())

        ThemeManager.setAppearanceEnabled(context, true)
        assertTrue(ThemeManager.isAppearanceEnabled(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())
    }

    @Test
    fun quickAppearanceToggleIsHiddenWhenAppearanceIsOff() {
        val context = RuntimeEnvironment.getApplication()
        ThemeManager.setAppearanceEnabled(context, false)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        assertEquals(View.GONE, activity.findViewById<View>(R.id.home_appearance_toggle).visibility)
        activity.findViewById<View>(R.id.nav_more).performClick()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.appearance_mode_options).visibility)
        assertFalse(activity.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.appearance_enabled_switch).isChecked)
        controller.pause().stop().destroy()
    }

    @Test
    fun selectingSavedDarkModeResynchronizesAppCompatDelegate() {
        val context = RuntimeEnvironment.getApplication()
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_DARK)
        assertEquals(
            ThemeManager.APPEARANCE_DARK,
            context.getSharedPreferences("money_manager", android.content.Context.MODE_PRIVATE)
                .getString("theme_mode", null)
        )

        // Simulate another component changing the process-wide delegate.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_DARK)

        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode())
    }

    @Test
    fun mainActivityUsesDarkNightResourcesWhenDarkIsSaved() {
        val context = RuntimeEnvironment.getApplication()
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_DARK)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val nightMask = activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK

        assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_YES, nightMask)
        assertEquals(
            android.graphics.Color.parseColor("#1A1D24"),
            androidx.core.content.ContextCompat.getColor(activity, R.color.rss_surface)
        )
        controller.pause().stop().destroy()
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

        controller.pause().stop().destroy()
    }

    @Test
    fun systemAppearanceSelectionLivesInMineToolsAndPersists() {
        val context = RuntimeEnvironment.getApplication()
        // Set System before launch so the test does not trigger an AppCompat recreation.
        ThemeManager.setAppearanceMode(context, ThemeManager.APPEARANCE_SYSTEM)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.findViewById<View>(R.id.nav_more).performClick()
        assertTrue(activity.findViewById<View>(R.id.appearance_system_pill).performClick())

        assertEquals(ThemeManager.APPEARANCE_SYSTEM, ThemeManager.getAppearanceMode(context))
        assertEquals(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.getDefaultNightMode())
        controller.pause().stop().destroy()
    }


    @Test
    fun customColourWheelSelectionPersistsExactColourAndCanBeEdited() {
        val context = RuntimeEnvironment.getApplication()
        val firstColor = android.graphics.Color.rgb(12, 134, 219)
        val saved = ThemeManager.saveCustomTheme(context, firstColor)

        assertEquals(firstColor, saved.accent)
        assertEquals(saved.id, ThemeManager.getAllThemes(context).first { it.id == saved.id }.id)
        assertEquals(6, ThemeManager.AVAILABLE_THEMES.size)
        assertEquals(listOf(saved.id), ThemeManager.getSavedCustomThemes(context).map { it.id })

        ThemeManager.setColorTheme(context, saved.id)
        assertEquals(firstColor, ThemeManager.getColorTheme(context).accent)

        val replacementColor = android.graphics.Color.rgb(211, 45, 98)
        val edited = ThemeManager.saveCustomTheme(context, replacementColor, saved.id)
        assertEquals(saved.id, edited.id)
        assertEquals(replacementColor, ThemeManager.getColorTheme(context).let {
            ThemeManager.getAllThemes(context).first { theme -> theme.id == edited.id }.accent
        })
        assertEquals(1, ThemeManager.getAllThemes(context).count { it.id == saved.id })
    }

}
