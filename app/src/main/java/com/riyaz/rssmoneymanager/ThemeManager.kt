package com.riyaz.rssmoneymanager

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.widget.ImageViewCompat

data class AppColorTheme(
    val id: String,
    val displayName: String,
    val accentHex: String,
    val accentDarkHex: String,
    val accentSoftLightHex: String,
    val accentSoftDarkHex: String,
    val onAccentHex: String
) {
    val accent: Int get() = Color.parseColor(accentHex)
    val accentDark: Int get() = Color.parseColor(accentDarkHex)
    val onAccent: Int get() = Color.parseColor(onAccentHex)

    fun accentSoft(isDark: Boolean): Int =
        Color.parseColor(if (isDark) accentSoftDarkHex else accentSoftLightHex)
}

object ThemeManager {
    private const val PREFS_NAME = "money_manager"
    private const val KEY_APPEARANCE_MODE = "theme_mode"
    private const val KEY_COLOR_THEME = "app_color_theme"

    const val APPEARANCE_LIGHT = "light"
    const val APPEARANCE_DARK = "dark"
    const val APPEARANCE_SYSTEM = "system"

    val AVAILABLE_THEMES: List<AppColorTheme> = listOf(
        AppColorTheme(
            id = "gold",
            displayName = "Sunshine Gold",
            accentHex = "#FFD93D",
            accentDarkHex = "#E8832A",
            accentSoftLightHex = "#FFF6CC",
            accentSoftDarkHex = "#3A3319",
            onAccentHex = "#1E1F22"
        ),
        AppColorTheme(
            id = "emerald",
            displayName = "Emerald Mint",
            accentHex = "#10B981",
            accentDarkHex = "#059669",
            accentSoftLightHex = "#D1FAE5",
            accentSoftDarkHex = "#123529",
            onAccentHex = "#FFFFFF"
        ),
        AppColorTheme(
            id = "ocean",
            displayName = "Ocean Blue",
            accentHex = "#2F80ED",
            accentDarkHex = "#1D4ED8",
            accentSoftLightHex = "#DBEAFE",
            accentSoftDarkHex = "#162A45",
            onAccentHex = "#FFFFFF"
        ),
        AppColorTheme(
            id = "violet",
            displayName = "Royal Violet",
            accentHex = "#7C3AED",
            accentDarkHex = "#6D28D9",
            accentSoftLightHex = "#EDE9FE",
            accentSoftDarkHex = "#291C4A",
            onAccentHex = "#FFFFFF"
        ),
        AppColorTheme(
            id = "coral",
            displayName = "Sunset Coral",
            accentHex = "#F97316",
            accentDarkHex = "#EA580C",
            accentSoftLightHex = "#FFEDD5",
            accentSoftDarkHex = "#3F2312",
            onAccentHex = "#FFFFFF"
        ),
        AppColorTheme(
            id = "rose",
            displayName = "Rose Berry",
            accentHex = "#E11D48",
            accentDarkHex = "#BE123C",
            accentSoftLightHex = "#FFE4E6",
            accentSoftDarkHex = "#3E1521",
            onAccentHex = "#FFFFFF"
        )
    )

    fun getAppearanceMode(context: Context): String {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_APPEARANCE_MODE, APPEARANCE_LIGHT)
            ?.lowercase()
        return when (raw) {
            APPEARANCE_DARK, APPEARANCE_SYSTEM, APPEARANCE_LIGHT -> raw
            else -> APPEARANCE_LIGHT
        }
    }

    fun setAppearanceMode(context: Context, mode: String) {
        val normalized = when (mode.lowercase()) {
            APPEARANCE_DARK -> APPEARANCE_DARK
            APPEARANCE_SYSTEM -> APPEARANCE_SYSTEM
            else -> APPEARANCE_LIGHT
        }
        // Persist the selected mode before AppCompat recreates active activities.
        // This prevents a recreated Activity from reading a stale appearance value.
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APPEARANCE_MODE, normalized)
            .commit()
        applyNightMode(normalized)
    }

    fun applySavedAppearance(context: Context) {
        applyNightMode(getAppearanceMode(context))
    }

    fun isDarkActive(context: Context): Boolean {
        return when (getAppearanceMode(context)) {
            APPEARANCE_DARK -> true
            APPEARANCE_LIGHT -> false
            else -> {
                val nightFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightFlags == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    fun toggleLightDark(context: Context): String {
        val next = if (isDarkActive(context)) APPEARANCE_LIGHT else APPEARANCE_DARK
        setAppearanceMode(context, next)
        return next
    }

    fun getAppearanceLabel(context: Context): String = when (getAppearanceMode(context)) {
        APPEARANCE_DARK -> "Dark"
        APPEARANCE_SYSTEM -> "System"
        else -> "Light"
    }

    fun getColorTheme(context: Context): AppColorTheme {
        val savedId = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_COLOR_THEME, "gold")
        return AVAILABLE_THEMES.firstOrNull { it.id == savedId } ?: AVAILABLE_THEMES.first()
    }

    fun setColorTheme(context: Context, themeId: String): AppColorTheme {
        val theme = AVAILABLE_THEMES.firstOrNull { it.id == themeId } ?: AVAILABLE_THEMES.first()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_COLOR_THEME, theme.id)
            .apply()
        return theme
    }

    fun pillDrawable(context: Context): GradientDrawable {
        val theme = getColorTheme(context)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * context.resources.displayMetrics.density
            setColor(theme.accent)
        }
    }

    fun circleDrawable(context: Context, color: Int = getColorTheme(context).accent): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    fun selectedCircleDrawable(context: Context): GradientDrawable {
        val theme = getColorTheme(context)
        val density = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(theme.accentSoft(isDarkActive(context)))
            setStroke((2f * density).toInt(), theme.accent)
        }
    }

    fun roundedAccentDrawable(context: Context, radiusDp: Float = 12f): GradientDrawable {
        val theme = getColorTheme(context)
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            setColor(theme.accent)
        }
    }

    fun applyAccentPill(view: TextView) {
        val theme = getColorTheme(view.context)
        view.background = pillDrawable(view.context)
        view.setTextColor(theme.onAccent)
    }

    fun applyFabTheme(fabContainer: View, plusIcon: ImageView) {
        val theme = getColorTheme(fabContainer.context)
        fabContainer.background = circleDrawable(fabContainer.context, theme.accent)
        ImageViewCompat.setImageTintList(plusIcon, ColorStateList.valueOf(theme.onAccent))
    }

    private fun applyNightMode(mode: String) {
        val nightMode = when (mode) {
            APPEARANCE_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            APPEARANCE_SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            else -> AppCompatDelegate.MODE_NIGHT_NO
        }
        // Always synchronize AppCompat's process-wide delegate with the saved
        // preference. Another Activity or library may have changed the delegate.
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }
}
