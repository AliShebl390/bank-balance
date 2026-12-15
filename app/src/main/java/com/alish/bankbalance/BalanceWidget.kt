package com.alish.bankbalance

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

class BalanceWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = updateAll(context)

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BalanceWidget::class.java))
            if (ids.isEmpty()) return
            val views = build(context)
            for (id in ids) manager.updateAppWidget(id, views)
        }

        private fun build(context: Context): RemoteViews {
            val store = Store(context)
            val balance = store.ledger().balance
            val hold = store.hold
            val v = RemoteViews(context.packageName, R.layout.widget)

            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.root, open)

            if (balance == null) {
                v.setViewVisibility(R.id.waiting, View.VISIBLE)
                v.setViewVisibility(R.id.content, View.GONE)
                return v
            }
            v.setViewVisibility(R.id.waiting, View.GONE)
            v.setViewVisibility(R.id.content, View.VISIBLE)
            v.setTextViewText(R.id.available, Money.full(balance.subtract(hold)))
            v.setTextViewText(R.id.details, "الرصيد ${Money.full(balance)} · محجوز ${Money.short(hold)}")
            val t = store.lastUpdate
            v.setTextViewText(R.id.updated, if (t > 0) "آخر تحديث ${Money.time(t)}" else "")
            return v
        }
    }
}
