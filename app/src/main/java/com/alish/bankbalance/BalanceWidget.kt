package com.alish.bankbalance

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

class BalanceWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = updateAll(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE -> {
                val store = Store(context)
                store.revealed = !store.revealed
                if (store.revealed) scheduleHide(context)
                updateAll(context)
            }
            ACTION_HIDE -> {
                Store(context).revealed = false
                updateAll(context)
            }
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "com.alish.bankbalance.TOGGLE"
        private const val ACTION_HIDE = "com.alish.bankbalance.HIDE"
        private const val REVEAL_MS = 15_000L
        private const val HIDDEN = "••••••"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BalanceWidget::class.java))
            if (ids.isEmpty()) return
            val views = build(context)
            for (id in ids) manager.updateAppWidget(id, views)
        }

        private fun broadcast(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            context, code,
            Intent(context, BalanceWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Hides the number again after a while (inexact: the phone may delay it a little). */
        private fun scheduleHide(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java)
            am.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + REVEAL_MS, broadcast(context, ACTION_HIDE, 2))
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

            val available = balance.subtract(hold)
            val hidden = store.hideOnWidget && !store.revealed
            // When hiding is on, tapping the number shows/hides it; the rest opens the app.
            v.setOnClickPendingIntent(R.id.available, if (store.hideOnWidget) broadcast(context, ACTION_TOGGLE, 1) else open)

            if (hidden) {
                v.setTextViewText(R.id.available, HIDDEN)
                v.setTextViewText(R.id.details, "اضغط على النقط عشان الرقم يظهر")
                v.setViewVisibility(R.id.daily, View.GONE)
            } else {
                v.setTextViewText(R.id.available, Money.full(available))
                v.setTextViewText(R.id.details, "الرصيد ${Money.full(balance)} · محجوز ${Money.short(hold)}")
                val a = Allowance.compute(available, store.salaryDay)
                if (a == null) {
                    v.setViewVisibility(R.id.daily, View.GONE)
                } else {
                    v.setViewVisibility(R.id.daily, View.VISIBLE)
                    v.setTextViewText(R.id.daily, "في اليوم ${Money.short(a.perDay)} · فاضل ${a.daysLeft} يوم للمرتب")
                }
            }
            val t = store.lastUpdate
            v.setTextViewText(R.id.updated, if (t > 0) "آخر تحديث ${Money.time(t)}" else "")
            return v
        }
    }
}
