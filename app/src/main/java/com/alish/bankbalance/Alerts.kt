package com.alish.bankbalance

import android.Manifest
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

/** Low-balance notification: fires once each time "available after hold" crosses the limit. */
object Alerts {
    private const val CHANNEL = "low_balance"

    fun check(context: Context, before: BigDecimal?, after: BigDecimal?) {
        val limit = Store(context).alertBelow ?: return
        if (after == null || after >= limit) return
        if (before != null && before < limit) return // already below: don't repeat
        notify(context, after, limit)
    }

    private fun notify(context: Context, available: BigDecimal, limit: BigDecimal) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "تنبيه الرصيد", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("المتاح بعد الحجز نزل تحت ${Money.short(limit)}")
            .setContentText("المتاح دلوقتي ${Money.full(available)}")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(1, n)
    }
}
