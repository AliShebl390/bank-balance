package com.alish.bankbalance

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.math.BigDecimal

/**
 * Two notifications, each with its own switch in the app:
 *  - after every bank SMS: what happened and what's left after the hold;
 *  - low balance: once each time "available after hold" crosses the limit.
 * On the lock screen both show only a neutral line, never the amounts.
 */
object Alerts {
    private const val CH_LOW = "low_balance"
    private const val CH_UPDATE = "balance_update_v2" // v1 was IMPORTANCE_LOW (landed under "Silent")
    private const val ID_LOW = 1
    private const val ID_UPDATE = 2

    fun check(context: Context, before: BigDecimal?, after: BigDecimal?) {
        val store = Store(context)
        if (!store.alertEnabled) return
        val limit = store.alertBelow ?: return
        if (after == null || after >= limit) return
        if (before != null && before < limit) return // already below: don't repeat
        post(
            context, CH_LOW, ID_LOW,
            "المتاح بعد الحجز نزل تحت ${Money.short(limit)}",
            "المتاح دلوقتي ${Money.full(after)}",
        )
    }

    /** After a handled bank SMS. Replaces the previous one, so only the latest stays. */
    fun afterSms(context: Context, e: Entry) {
        val store = Store(context)
        if (!store.notifyEachSms) return
        val what = buildList {
            add(e.type.label)
            e.note?.let { add(it) }
            e.amount?.let { add(Money.full(it)) }
            e.fee?.let { add("رسوم ${Money.full(it)}") }
        }.joinToString(" · ")
        val balance = store.ledger().balance
        if (balance == null) {
            post(context, CH_UPDATE, ID_UPDATE, what, "الرصيد مش معروف لسه: اضغط مزامنة من الرسايل")
            return
        }
        val available = balance.subtract(store.hold)
        post(
            context, CH_UPDATE, ID_UPDATE,
            "المتاح بعد الحجز ${Money.full(available)}",
            "$what\nالرصيد ${Money.full(balance)} · محجوز ${Money.short(store.hold)}",
        )
    }

    private fun post(context: Context, channel: String, id: Int, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH_LOW) == null) {
            nm.createNotificationChannel(NotificationChannel(CH_LOW, "تنبيه الرصيد", NotificationManager.IMPORTANCE_DEFAULT))
        }
        nm.deleteNotificationChannel("balance_update")
        if (nm.getNotificationChannel(CH_UPDATE) == null) {
            // Shown with the normal notifications; no sound of its own (setSilent), the SMS already rang.
            nm.createNotificationChannel(NotificationChannel(CH_UPDATE, "المتبقي بعد كل رسالة", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val hidden = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("رصيدي")
            .setContentText("اتحدّث الرصيد")
            .build()
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(channel == CH_UPDATE)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }
}
