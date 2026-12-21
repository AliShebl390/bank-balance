package com.alish.bankbalance

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import java.math.BigDecimal
import kotlin.math.abs

/**
 * Remittances ("اضيف لحسابكم حوالة رقم …") come without an amount. The amount is taken from
 * Taptap Send's "transfer delivered" notification when one shows up within [WINDOW] of the SMS.
 * If none did after the wait set in the app, a notification asks the user to type it.
 * Only the amount and the time are kept, never the notification text or names.
 */
object Remittances {
    const val WINDOW = 30 * 60_000L

    /** Wait before asking, set in the app ([Store.askAfterMin]). */
    private fun askAfter(store: Store) = store.askAfterMin * 60_000L

    private const val CH_ASK = "remit_amount"
    private const val ACTION_CHECK = "com.alish.bankbalance.REMIT_CHECK"
    private const val ACTION_REPLY = "com.alish.bankbalance.REMIT_REPLY"
    private const val ACTION_DISMISS = "com.alish.bankbalance.REMIT_DISMISS"
    private const val EXTRA_KEY = "key"
    private const val KEY_AMOUNT = "amount"

    /**
     * Remittance SMS are recognised by their text only (it has a unique reference number):
     * the time of a live SMS and of the same SMS in the inbox are not the same.
     */
    fun keyOf(body: String): String = Store.keyOf("remit", body, 0)

    /** The item closest in time to [time], if it is within [WINDOW]. */
    fun <T> closest(time: Long, items: List<T>, timeOf: (T) -> Long): T? =
        items.filter { abs(timeOf(it) - time) <= WINDOW }.minByOrNull { abs(timeOf(it) - time) }

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /** Bank SMS: a remittance arrived with no amount. */
    fun onSms(context: Context, key: String, time: Long) {
        var matched: BigDecimal? = null
        synchronized(BankSms.lock) {
            val store = Store(context)
            if (key in store.seen()) return
            store.markSeen(key)
            val taps = store.tapAmounts()
            val tap = closest(time, taps) { it.time }
            if (tap != null) {
                store.setTapAmounts(taps - tap)
                matched = tap.amount
            } else {
                store.setPendingRemits(store.pendingRemits() + PendingRemit(time, key))
            }
        }
        val amount = matched
        if (amount != null) resolve(context, PendingRemit(time, key), amount) else scheduleCheck(context)
    }

    /** Taptap Send says a transfer was delivered. [id] recognises the same notification again. */
    fun onTaptap(context: Context, amount: BigDecimal, time: Long, id: String) {
        var target: PendingRemit? = null
        synchronized(BankSms.lock) {
            val store = Store(context)
            val seenKey = Store.keyOf("taptap", id, 0)
            if (seenKey in store.seen()) return
            store.markSeen(seenKey)
            val pending = closest(time, store.pendingRemits()) { it.time }
            if (pending != null) target = pending
            else store.setTapAmounts(store.tapAmounts().filter { abs(time - it.time) < 2 * WINDOW } + TapAmount(time, amount, id))
        }
        target?.let { resolve(context, it, amount) }
    }

    /** Records the amount of a waiting remittance (from Taptap Send, the notification or the app). */
    fun resolve(context: Context, p: PendingRemit, amount: BigDecimal) {
        val before: BigDecimal?
        val after: BigDecimal?
        val entry: Entry
        synchronized(BankSms.lock) {
            val store = Store(context)
            before = store.available()
            val ledger = store.ledger().let {
                if (p.absorbed) it.recordOnly(amount, p.time) else it.apply(Parsed.Remittance(amount), p.time)
            }
            entry = ledger.history.first()
            store.save(ledger, totals = Totals.add(store.totals(), entry))
            store.setPendingRemits(store.pendingRemits().filter { it.key != p.key })
            store.setRemitAmount(p.key, amount)
            after = store.available()
        }
        NotificationManagerCompat.from(context).cancel(notifId(p.key))
        BalanceWidget.updateAll(context)
        Alerts.check(context, before, after)
        Alerts.afterSms(context, entry)
    }

    fun resolveKey(context: Context, key: String, amount: BigDecimal): Boolean {
        val p = Store(context).pendingRemits().find { it.key == key } ?: return false
        resolve(context, p, amount)
        return true
    }

    /** "Not a remittance in pounds" / "ignore": forget it. */
    fun dismiss(context: Context, key: String) {
        synchronized(BankSms.lock) {
            val store = Store(context)
            store.setPendingRemits(store.pendingRemits().filter { it.key != key })
        }
        NotificationManagerCompat.from(context).cancel(notifId(key))
    }

    /** A card message brought the real balance: remittances before it are already inside it. Call under the lock. */
    fun absorbBefore(store: Store, time: Long) {
        val list = store.pendingRemits()
        if (list.none { it.time < time && !it.absorbed }) return
        store.setPendingRemits(list.map { if (it.time < time) it.copy(absorbed = true) else it })
    }

    /** One alarm, set for the earliest remittance not asked about yet (the wait after its SMS). */
    fun scheduleCheck(context: Context) {
        val store = Store(context)
        val first = store.pendingRemits().filter { !it.asked }.minOfOrNull { it.time } ?: return
        val am = context.getSystemService(AlarmManager::class.java)
        val at = maxOf(System.currentTimeMillis() + 5_000, first + askAfter(store) + 5_000)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, checkIntent(context))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, checkIntent(context))
        }.onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, checkIntent(context)) }
    }

    private fun checkIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, RemitReceiver::class.java).setAction(ACTION_CHECK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** The wait is over: ask about every remittance still without an amount. */
    fun check(context: Context) {
        val now = System.currentTimeMillis()
        val due = mutableListOf<PendingRemit>()
        var later = false
        synchronized(BankSms.lock) {
            val store = Store(context)
            if (!store.askRemit) return
            val list = store.pendingRemits()
            // SMS times come from the bank's side: allow a little clock difference.
            val wait = askAfter(store)
            for (p in list) if (!p.asked) { if (now - p.time >= wait - minOf(60_000L, wait / 4)) due += p else later = true }
            if (due.isNotEmpty()) store.setPendingRemits(list.map { p -> if (due.any { it.key == p.key }) p.copy(asked = true) else p })
        }
        due.forEach { ask(context, it) }
        if (later) scheduleCheck(context)
    }

    fun notifId(key: String) = 1000 + (key.hashCode() and 0xffff)

    fun ask(context: Context, p: PendingRemit, retry: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH_ASK) == null) {
            nm.createNotificationChannel(NotificationChannel(CH_ASK, "مبلغ الحوالة", NotificationManager.IMPORTANCE_HIGH))
        }
        val id = notifId(p.key)
        // Must be mutable: the typed amount is added to it.
        val reply = PendingIntent.getBroadcast(
            context, id,
            Intent(context, RemitReceiver::class.java).setAction(ACTION_REPLY).putExtra(EXTRA_KEY, p.key),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val ignore = PendingIntent.getBroadcast(
            context, id + 1,
            Intent(context, RemitReceiver::class.java).setAction(ACTION_DISMISS).putExtra(EXTRA_KEY, p.key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val input = RemoteInput.Builder(KEY_AMOUNT).setLabel("المبلغ بالجنيه").build()
        val typeAction = NotificationCompat.Action.Builder(R.drawable.ic_stat, "اكتب المبلغ", reply)
            .addRemoteInput(input).setAllowGeneratedReplies(false).build()
        val text = if (retry) "الرقم مش مفهوم، اكتبه تاني بالأرقام (زي 7350)"
        else "حوالة ${Money.time(p.time)}: مالقيتش مبلغها في إشعار Taptap Send. اكتب المبلغ هنا."
        val hidden = NotificationCompat.Builder(context, CH_ASK)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle("رصيدي").setContentText("محتاج مبلغ الحوالة").build()
        val n = NotificationCompat.Builder(context, CH_ASK)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("وصلتك حوالة بكام؟")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setContentIntent(open)
            .addAction(typeAction)
            .addAction(R.drawable.ic_stat, "مش حوالة بالجنيه", ignore)
            .setOnlyAlertOnce(retry)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    class RemitReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val key = intent.getStringExtra(EXTRA_KEY)
            when (intent.action) {
                ACTION_CHECK -> check(context)
                ACTION_DISMISS -> if (key != null) dismiss(context, key)
                ACTION_REPLY -> {
                    key ?: return
                    val typed = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_AMOUNT)?.toString().orEmpty()
                    val amount = SmsParser.parseNumber(typed)?.takeIf { it.signum() > 0 }
                    val p = Store(context).pendingRemits().find { it.key == key }
                    when {
                        p == null -> NotificationManagerCompat.from(context).cancel(notifId(key))
                        amount == null -> ask(context, p, retry = true)
                        else -> resolve(context, p, amount)
                    }
                }
            }
        }
    }

    /** Sees notifications only to pick Taptap Send's; everything else is skipped at once. */
    class TaptapListener : NotificationListenerService() {
        override fun onListenerConnected() {
            runCatching { activeNotifications?.forEach { read(it) } }
        }

        override fun onNotificationPosted(sbn: StatusBarNotification) = read(sbn)

        private fun read(sbn: StatusBarNotification) {
            if (!sbn.packageName.contains("taptap", ignoreCase = true)) return
            if (!Store(this).readTaptap) return
            val extras = sbn.notification?.extras ?: return
            val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT)
                .mapNotNull { extras.getCharSequence(it)?.toString() }
                .joinToString(" ")
            val amount = SmsParser.taptapAmount(text) ?: return
            onTaptap(this, amount, sbn.postTime, sbn.key + "|" + amount.toPlainString())
        }
    }
}
