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
 * Widget 3: Today & Monthly Cashflow Pulse Widget (4x2).
 * Shows Today's Spending, Current Month Income / Expense / Net, and Top Spending Category with colorful icon.
 */
class MonthlySummaryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snapshot = WidgetDataHelper.computeLiveSnapshot(context)
                for (id in appWidgetIds) {
                    updateWidget(context, appWidgetManager, id, snapshot)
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
                val ids = manager.getAppWidgetIds(ComponentName(appContext, MonthlySummaryWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    for (id in ids) {
                        updateWidget(appContext, manager, id, snapshot)
                    }
                }
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            snapshot: WidgetDataHelper.WidgetSnapshot
        ) {
            val currency = CurrencyManager.getSelectedCurrency(context)
            val monthName = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date())
            val views = RemoteViews(context.packageName, R.layout.widget_monthly_summary)

            views.setTextViewText(R.id.monthly_widget_title, "📅 $monthName")
            views.setTextViewText(
                R.id.monthly_widget_today_pill,
                "Today: -${CurrencyManager.formatMinor(snapshot.todayExpenseMinor, currency)}"
            )
            views.setTextViewText(R.id.monthly_widget_income, CurrencyManager.formatMinor(snapshot.monthIncomeMinor, currency))
            views.setTextViewText(R.id.monthly_widget_expense, CurrencyManager.formatMinor(snapshot.monthExpenseMinor, currency))
            views.setTextViewText(R.id.monthly_widget_net, CurrencyManager.formatMinor(snapshot.monthNetMinor, currency))

            val topLabel = if (!snapshot.topCategoryName.isNullOrBlank() && snapshot.topCategoryMinor > 0L) {
                val badge = CategoryIconHelper.badgeForCategory(snapshot.topCategoryName, context)
                "${badge.emoji} Top: ${snapshot.topCategoryName} (${CurrencyManager.formatMinor(snapshot.topCategoryMinor, currency)})"
            } else {
                "🏷️ Top Category: No expenses yet"
            }
            views.setTextViewText(R.id.monthly_widget_top_cat, topLabel)

            views.setOnClickPendingIntent(
                R.id.monthly_widget_root,
                PendingIntent.getActivity(
                    context,
                    3001,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("open_screen", "reports")
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.monthly_widget_add_btn,
                PendingIntent.getActivity(
                    context,
                    3002,
                    Intent(context, AddTransactionActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Expense")
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            manager.updateAppWidget(widgetId, views)
        }
    }
}
