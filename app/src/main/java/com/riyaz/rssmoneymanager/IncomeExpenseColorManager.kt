package com.riyaz.rssmoneymanager

import android.content.Context
import android.graphics.Color

/** Resolves the user's Income/Expense palette everywhere transaction amounts are rendered. */
object IncomeExpenseColorManager {
    private const val PREFS = "money_manager"
    private const val KEY = "cfg_income_expense_colors"

    fun colorFor(context: Context, type: String): Int {
        val palette = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "Green/Red") ?: "Green/Red"
        return when (type) {
            "Income" -> when (palette) {
                "Blue/Orange" -> Color.parseColor("#2563EB")
                "Emerald/Crimson" -> Color.parseColor("#059669")
                else -> Color.parseColor("#129A5A")
            }
            "Expense" -> when (palette) {
                "Blue/Orange" -> Color.parseColor("#F97316")
                "Emerald/Crimson" -> Color.parseColor("#DC2626")
                else -> Color.parseColor("#E5484D")
            }
            else -> Color.parseColor("#2684D9")
        }
    }
}
