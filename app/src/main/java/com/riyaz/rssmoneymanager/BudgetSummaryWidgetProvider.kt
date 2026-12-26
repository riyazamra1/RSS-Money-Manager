package com.riyaz.rssmoneymanager

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Widget 5: Smart Budget Summary Widget (4x2).
 * Shows current month's budget spending vs remaining limits and progress bar.
 */
class BudgetSummaryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snapshot = WidgetDataHelper.computeLiveSnapshot(context)
                val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                val budgetsJson = prefs.getString("budgets", "[]") ?: "[]"
                val budgets = BudgetRecord.fromJsonArray(budgetsJson)
                for (id in appWidgetIds) {
                    updateWidget(context, appWidgetManager, id, snapshot, budgets)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        fun updateWithSnapshot(context: Context, snapshot: WidgetDataHelper.WidgetSnapshot) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val ids = manager.getAppWidgetIds(ComponentName(appContext, BudgetSummaryWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    val prefs = appContext.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
                    val budgetsJson = prefs.getString("budgets", "[]") ?: "[]"
                    val budgets = BudgetRecord.fromJsonArray(budgetsJson)
                    for (id in ids) {
                        updateWidget(appContext, manager, id, snapshot, budgets)
                    }
                }
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            snapshot: WidgetDataHelper.WidgetSnapshot,
            budgets: List<BudgetRecord>
        ) {
            val currency = CurrencyManager.getSelectedCurrency(context)
            val monthName = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date())
            val views = RemoteViews(context.packageName, R.layout.widget_budget_summary)

            val totalLimit = budgets.sumOf { it.limitMinor }
            val totalSpent = snapshot.monthExpenseMinor
            val remaining = (totalLimit - totalSpent).coerceAtLeast(0L)
            val progressPercent = if (totalLimit > 0L) {
                ((totalSpent * 100L) / totalLimit).toInt().coerceIn(0, 100)
            } else 0

            views.setTextViewText(R.id.widget_budget_month_label, monthName)
            views.setTextViewText(R.id.widget_budget_spent_text, CurrencyManager.formatMinor(totalSpent, currency))
            views.setTextViewText(R.id.widget_budget_remaining_text, CurrencyManager.formatMinor(remaining, currency))
            views.setProgressBar(R.id.widget_budget_progress, 100, progressPercent, false)

            manager.updateAppWidget(widgetId, views)
        }
    }
}
