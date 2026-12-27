package com.riyaz.rssmoneymanager

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Widget 4: Wallets & Net Assets Overview Widget (4x2).
 * Displays live Total Balance plus individual real balances of up to 4 wallets with colorful icons.
 */
class WalletsWidgetProvider : AppWidgetProvider() {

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
                val ids = manager.getAppWidgetIds(ComponentName(appContext, WalletsWidgetProvider::class.java))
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
            val views = RemoteViews(context.packageName, R.layout.widget_wallets_overview)

            views.setTextViewText(R.id.wallets_widget_total, CurrencyManager.formatMinor(snapshot.netBalanceMinor, currency))

            val slots = listOf(
                Triple(R.id.wallets_widget_slot_1, R.id.wallets_widget_name_1, R.id.wallets_widget_bal_1),
                Triple(R.id.wallets_widget_slot_2, R.id.wallets_widget_name_2, R.id.wallets_widget_bal_2),
                Triple(R.id.wallets_widget_slot_3, R.id.wallets_widget_name_3, R.id.wallets_widget_bal_3),
                Triple(R.id.wallets_widget_slot_4, R.id.wallets_widget_name_4, R.id.wallets_widget_bal_4)
            )
            slots.forEachIndexed { idx, (slotId, nameId, balId) ->
                val wallet = snapshot.wallets.getOrNull(idx)
                if (wallet != null) {
                    val badge = CategoryIconHelper.badgeForWallet(wallet.name.ifBlank { wallet.type }, wallet.icon)
                    views.setViewVisibility(slotId, View.VISIBLE)
                    views.setTextViewText(nameId, "${badge.emoji} ${wallet.name}")
                    val formatted = CurrencyManager.formatMinor(wallet.balanceMinor, currency)
                    views.setTextViewText(
                        balId,
                        if (wallet.payLaterEnabled) "Due $formatted" else formatted
                    )
                } else {
                    views.setViewVisibility(slotId, View.INVISIBLE)
                }
            }

            views.setOnClickPendingIntent(
                R.id.wallets_widget_root,
                PendingIntent.getActivity(
                    context,
                    4001,
                    Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("open_screen", "accounts")
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            manager.updateAppWidget(widgetId, views)
        }
    }
}
