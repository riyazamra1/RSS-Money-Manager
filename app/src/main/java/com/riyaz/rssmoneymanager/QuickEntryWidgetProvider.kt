package com.riyaz.rssmoneymanager

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/**
 * Standalone Quick Entry AppWidget:
 * Allows user to instantly record a new transaction in a compact view with all full features
 * of the app, WITHOUT needing to unlock the app or device PIN lock.
 * When saved or canceled, it commits and closes immediately without revealing the rest of the app.
 */
class QuickEntryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    companion object {
        fun updateAll(context: Context) {
            runCatching {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val ids = manager.getAppWidgetIds(ComponentName(appContext, QuickEntryWidgetProvider::class.java))
                if (ids != null && ids.isNotEmpty()) {
                    for (id in ids) {
                        updateWidget(appContext, manager, id)
                    }
                }
            }
        }

        private fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_quick_entry)
            val intent = Intent(context, AddTransactionActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra(AddTransactionActivity.EXTRA_STANDALONE_ENTRY, true)
                putExtra(AddTransactionActivity.EXTRA_INITIAL_TYPE, "Expense")
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                3001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            views.setOnClickPendingIntent(R.id.quick_entry_root, pendingIntent)
            views.setOnClickPendingIntent(R.id.quick_entry_action_btn, pendingIntent)
            manager.updateAppWidget(widgetId, views)
        }
    }
}
