package com.riyaz.rssmoneymanager

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * RSS Money Manager Home Screen Widget.
 * Displays Net Balance, Total Income, Total Expense, and a quick "+ Add" button
 * that launches the full-page AddTransactionActivity.
 */
class RssMoneyWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val component = ComponentName(appContext, RssMoneyWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids != null && ids.isNotEmpty()) {
                    for (id in ids) {
                        updateAppWidget(appContext, manager, id)
                    }
                }
            }
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val prefs = context.getSharedPreferences("money_manager", Context.MODE_PRIVATE)
            val balanceMinor = prefs.getLong("balanceMinor", 0L)
            val incomeMinor = prefs.getLong("incomeMinor", 0L)
            val expenseMinor = prefs.getLong("expenseMinor", 0L)
            val currency = CurrencyManager.getSelectedCurrency(context)

            val views = RemoteViews(context.packageName, R.layout.widget_rss_money)
            views.setTextViewText(R.id.widget_currency_badge, "${currency.code} (${currency.symbol})")
            views.setTextViewText(R.id.widget_balance_value, CurrencyManager.formatMinor(balanceMinor, currency))
            views.setTextViewText(R.id.widget_income_value, CurrencyManager.formatMinor(incomeMinor, currency))
            views.setTextViewText(R.id.widget_expense_value, CurrencyManager.formatMinor(expenseMinor, currency))

            val openMainIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openMainPending = PendingIntent.getActivity(
                context,
                1001,
                openMainIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root_container, openMainPending)

            val addTxIntent = Intent(context, AddTransactionActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val addTxPending = PendingIntent.getActivity(
                context,
                1002,
                addTxIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_add_button, addTxPending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
