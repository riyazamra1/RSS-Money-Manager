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
 * Widget 2: Compact 4x1 Quick Add Bar Widget showing live Net Balance + one-tap Expense, Income, Transfer buttons.
 */
class QuickAddWidgetProvider : AppWidgetProvider() {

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
                val ids = manager.getAppWidgetIds(ComponentName(appContext, QuickAddWidgetProvider::class.java))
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
            val views = RemoteViews(context.packageName, R.layout.widget_quick_add)
            views.setTextViewText(R.id.quick_widget_balance, CurrencyManager.formatMinor(snapshot.netBalanceMinor, currency))

            views.setOnClickPendingIntent(
                R.id.quick_widget_balance_area,
                PendingIntent.getActivity(
                    context,
                    2001,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.quick_btn_expense,
                PendingIntent.getActivity(
                    context,
                    2002,
                    Intent(context, AddTransactionActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        putExtra(AddTransactionActivity.EXTRA_STANDALONE_ENTRY, true)
                        putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Expense")
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.quick_btn_income,
                PendingIntent.getActivity(
                    context,
                    2003,
                    Intent(context, AddTransactionActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        putExtra(AddTransactionActivity.EXTRA_STANDALONE_ENTRY, true)
                        putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Income")
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            views.setOnClickPendingIntent(
                R.id.quick_btn_transfer,
                PendingIntent.getActivity(
                    context,
                    2004,
                    Intent(context, AddTransactionActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        putExtra(AddTransactionActivity.EXTRA_STANDALONE_ENTRY, true)
                        putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Transfer")
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            manager.updateAppWidget(widgetId, views)
        }
    }
}
