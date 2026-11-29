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

/**
 * Widget 1: RSS Balance Overview Widget (4x2).
 * Always calculates real live Net Balance, Total Income, and Total Expense directly from Room DB + Wallets.
 */
class RssMoneyWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val snapshot = WidgetDataHelper.computeLiveSnapshot(context)
                for (appWidgetId in appWidgetIds) {
                    updateAppWidgetWithSnapshot(context, appWidgetManager, appWidgetId, snapshot)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGETS) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val snapshot = WidgetDataHelper.computeLiveSnapshot(context)
                    updateWithSnapshot(context, snapshot)
                    QuickAddWidgetProvider.updateWithSnapshot(context, snapshot)
                    MonthlySummaryWidgetProvider.updateWithSnapshot(context, snapshot)
                    WalletsWidgetProvider.updateWithSnapshot(context, snapshot)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGETS = "com.riyaz.rssmoneymanager.ACTION_REFRESH_WIDGETS"

        fun updateAllWidgets(context: Context) {
            WidgetDataHelper.refreshAllWidgetsAsync(context)
        }

        fun updateWithSnapshot(context: Context, snapshot: WidgetDataHelper.WidgetSnapshot) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val ids = manager.getAppWidgetIds(ComponentName(appContext, RssMoneyWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    for (id in ids) {
                        updateAppWidgetWithSnapshot(appContext, manager, id, snapshot)
                    }
                }
            }
        }

        fun updateAppWidgetWithSnapshot(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            snapshot: WidgetDataHelper.WidgetSnapshot
        ) {
            val currency = CurrencyManager.getSelectedCurrency(context)
            val views = RemoteViews(context.packageName, R.layout.widget_rss_money)
            views.setTextViewText(R.id.widget_currency_badge, "${currency.code} (${currency.symbol})")
            views.setTextViewText(R.id.widget_balance_value, CurrencyManager.formatMinor(snapshot.netBalanceMinor, currency))
            views.setTextViewText(R.id.widget_income_value, CurrencyManager.formatMinor(snapshot.totalIncomeMinor, currency))
            views.setTextViewText(R.id.widget_expense_value, CurrencyManager.formatMinor(snapshot.totalExpenseMinor, currency))

            val openMainPending = PendingIntent.getActivity(
                context,
                1001,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root_container, openMainPending)

            val addTxPending = PendingIntent.getActivity(
                context,
                1002,
                Intent(context, AddTransactionActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Expense")
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_add_button, addTxPending)

            val addIncomePending = PendingIntent.getActivity(
                context,
                1003,
                Intent(context, AddTransactionActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Income")
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_income_box, addIncomePending)
            views.setOnClickPendingIntent(R.id.widget_expense_box, addTxPending)

            val refreshPending = PendingIntent.getBroadcast(
                context,
                1004,
                Intent(context, RssMoneyWidgetProvider::class.java).apply {
                    action = ACTION_REFRESH_WIDGETS
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPending)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
