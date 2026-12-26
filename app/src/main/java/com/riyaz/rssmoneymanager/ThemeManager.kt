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
    val id: String, val displayName: String, val accentHex: String,
    val accentDarkHex: String, val accentSoftLightHex: String,
    val accentSoftDarkHex: String, val onAccentHex: String
) {
    val accent: Int get() = Color.parseColor(accentHex)
    val accentDark: Int get() = Color.parseColor(accentDarkHex)
    val onAccent: Int get() = Color.parseColor(onAccentHex)
    fun accentSoft(isDark: Boolean): Int =
        Color.parseColor(if (isDark) accentSoftDarkHex else accentSoftLightHex)
}

object ThemeManager {
    private const val PREFS_NAME = "money_manager"
    private const val KEY_APPEARANCE_ENABLED = "appearance_enabled"
    private const val KEY_APPEARANCE_MODE = "theme_mode"
    private const val KEY_COLOR_THEME = "app_color_theme"

    const val APPEARANCE_LIGHT = "light"
    const val APPEARANCE_DARK = "dark"
    const val APPEARANCE_SYSTEM = "system"

    val AVAILABLE_THEMES: List<AppColorTheme> = listOf(
        AppColorTheme("gold", "Sunshine Gold", "#FFD93D", "#E8832A", "#FFF6CC", "#3A3319", "#1E1F22"),
        AppColorTheme("emerald", "Emerald Mint", "#10B981", "#059669", "#D1FAE5", "#123529", "#FFFFFF"),
        AppColorTheme("ocean", "Ocean Blue", "#2F80ED", "#1D4ED8", "#DBEAFE", "#162A45", "#FFFFFF"),
        AppColorTheme("violet", "Royal Violet", "#7C3AED", "#6D28D9", "#EDE9FE", "#291C4A", "#FFFFFF"),
        AppColorTheme("coral", "Sunset Coral", "#F97316", "#EA580C", "#FFEDD5", "#3F2312", "#FFFFFF"),
        AppColorTheme("rose", "Rose Berry", "#E11D48", "#BE123C", "#FFE4E6", "#3E1521", "#FFFFFF")
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAppearanceEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APPEARANCE_ENABLED, true)

    fun setAppearanceEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APPEARANCE_ENABLED, enabled).commit()
        applySavedAppearance(context)
    }

    fun getAppearanceMode(context: Context): String =
        when (prefs(context).getString(KEY_APPEARANCE_MODE, APPEARANCE_LIGHT)?.lowercase()) {
            APPEARANCE_DARK -> APPEARANCE_DARK
            APPEARANCE_SYSTEM -> APPEARANCE_SYSTEM
            else -> APPEARANCE_LIGHT
        }

    fun setAppearanceMode(context: Context, mode: String) {
        val normalized = when (mode.lowercase()) {
            APPEARANCE_DARK -> APPEARANCE_DARK
            APPEARANCE_SYSTEM -> APPEARANCE_SYSTEM
            else -> APPEARANCE_LIGHT
        }
        prefs(context).edit().putString(KEY_APPEARANCE_MODE, normalized).commit()
        applySavedAppearance(context)
    }

    fun applySavedAppearance(context: Context) {
        val mode = if (isAppearanceEnabled(context)) getAppearanceMode(context) else APPEARANCE_SYSTEM
        val nightMode = when (mode) {
            APPEARANCE_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            APPEARANCE_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }

    fun isDarkActive(context: Context): Boolean {
        val flags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return flags == Configuration.UI_MODE_NIGHT_YES
    }

    fun toggleLightDark(context: Context): String {
        if (!isAppearanceEnabled(context)) return getAppearanceMode(context)

        // Prefer the persisted explicit mode. Application-context resources may not
        // be recreated after AppCompatDelegate changes, so they are not reliable
        // for deciding the next toggle state.
        val currentMode = getAppearanceMode(context)
        val currentlyDark = when (currentMode) {
            APPEARANCE_DARK -> true
            APPEARANCE_LIGHT -> false
            else -> isDarkActive(context)
        }
        val next = if (currentlyDark) APPEARANCE_LIGHT else APPEARANCE_DARK
        setAppearanceMode(context, next)
        return next
    }

    fun getAppearanceLabel(context: Context): String = when {
        !isAppearanceEnabled(context) -> "Off"
        getAppearanceMode(context) == APPEARANCE_DARK -> "Dark"
        getAppearanceMode(context) == APPEARANCE_SYSTEM -> "System"
        else -> "Light"
    }

    private const val KEY_CUSTOM_THEMES = "app_custom_color_themes"

    /** Saved custom palettes are kept separate from the six built-in presets. */
    fun getSavedCustomThemes(context: Context): List<AppColorTheme> =
        getAllThemes(context).filter { it.id.startsWith("custom_") }

    fun getAllThemes(context: Context): List<AppColorTheme> =
        AVAILABLE_THEMES + runCatching {
            val json = org.json.JSONArray(prefs(context).getString(KEY_CUSTOM_THEMES, "[]"))
            (0 until json.length()).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                AppColorTheme(
                    item.getString("id"), item.getString("name"), item.getString("accent"),
                    item.getString("dark"), item.getString("softLight"), item.getString("softDark"),
                    item.optString("onAccent", "#FFFFFF")
                )
            }
        }.getOrDefault(emptyList())

    fun saveCustomTheme(
        context: Context,
        color: Int,
        existingId: String? = null,
        customName: String? = null
    ): AppColorTheme {
        val hex = String.format("#%06X", 0xFFFFFF and color)
        val existingCustomThemes = getSavedCustomThemes(context)
        val previous = if (existingId != null) existingCustomThemes.firstOrNull { it.id == existingId } else null
        val resolvedName = customName?.trim()?.takeIf { it.isNotEmpty() }
            ?: previous?.displayName?.takeIf { it.isNotBlank() && !it.startsWith("Custom #") }
            ?: "Custom $hex"
        val resolvedId = existingId ?: run {
            val base = "custom_${Integer.toHexString(color).uppercase()}"
            if (existingCustomThemes.none { it.id == base }) base else "${base}_${System.currentTimeMillis()}"
        }
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(color, hsl)
        val dark = androidx.core.graphics.ColorUtils.blendARGB(color, Color.BLACK, 0.20f)
        val softLight = androidx.core.graphics.ColorUtils.blendARGB(color, Color.WHITE, 0.84f)
        val softDark = androidx.core.graphics.ColorUtils.blendARGB(color, Color.BLACK, 0.72f)
        val theme = AppColorTheme(
            resolvedId,
            resolvedName, hex,
            String.format("#%06X", 0xFFFFFF and dark),
            String.format("#%06X", 0xFFFFFF and softLight),
            String.format("#%06X", 0xFFFFFF and softDark),
            if (androidx.core.graphics.ColorUtils.calculateLuminance(color) < 0.42) "#FFFFFF" else "#171717"
        )
        val json = org.json.JSONArray()
        existingCustomThemes.filter { it.id != theme.id }.forEach {
            json.put(org.json.JSONObject().put("id", it.id).put("name", it.displayName)
                .put("accent", it.accentHex).put("dark", it.accentDarkHex)
                .put("softLight", it.accentSoftLightHex).put("softDark", it.accentSoftDarkHex)
                .put("onAccent", it.onAccentHex))
        }
        json.put(org.json.JSONObject().put("id", theme.id).put("name", theme.displayName)
            .put("accent", theme.accentHex).put("dark", theme.accentDarkHex)
            .put("softLight", theme.accentSoftLightHex).put("softDark", theme.accentSoftDarkHex)
            .put("onAccent", theme.onAccentHex))
        prefs(context).edit().putString(KEY_CUSTOM_THEMES, json.toString()).commit()
        return theme
    }

    fun renameCustomTheme(context: Context, themeId: String, newName: String): AppColorTheme? {
        if (!themeId.startsWith("custom_")) return null
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return null
        val target = getSavedCustomThemes(context).firstOrNull { it.id == themeId } ?: return null
        return saveCustomTheme(context, target.accent, existingId = themeId, customName = trimmed)
    }

    fun deleteCustomTheme(context: Context, themeId: String) {
        if (!themeId.startsWith("custom_")) return
        val json = org.json.JSONArray()
        getAllThemes(context).filter { it.id.startsWith("custom_") && it.id != themeId }.forEach {
            json.put(org.json.JSONObject().put("id", it.id).put("name", it.displayName)
                .put("accent", it.accentHex).put("dark", it.accentDarkHex)
                .put("softLight", it.accentSoftLightHex).put("softDark", it.accentSoftDarkHex)
                .put("onAccent", it.onAccentHex))
        }
        prefs(context).edit().putString(KEY_CUSTOM_THEMES, json.toString()).commit()
        if (prefs(context).getString(KEY_COLOR_THEME, "gold") == themeId) {
            prefs(context).edit().putString(KEY_COLOR_THEME, "gold").commit()
        }
    }

    fun getColorTheme(context: Context): AppColorTheme {
        val id = prefs(context).getString(KEY_COLOR_THEME, "gold")
        return getAllThemes(context).firstOrNull { it.id == id } ?: AVAILABLE_THEMES.first()
    }

    fun setColorTheme(context: Context, themeId: String): AppColorTheme {
        val theme = getAllThemes(context).firstOrNull { it.id == themeId } ?: AVAILABLE_THEMES.first()
        prefs(context).edit().putString(KEY_COLOR_THEME, theme.id).commit()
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

    fun circleDrawable(context: Context, color: Int = getColorTheme(context).accent): GradientDrawable =
        GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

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
}
