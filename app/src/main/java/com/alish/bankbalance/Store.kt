package com.alish.bankbalance

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.security.MessageDigest

/** A named amount set aside (rent, savings…). The widget subtracts the sum of all holds. */
data class Hold(val name: String, val amount: BigDecimal)

/**
 * A remittance SMS that came without an amount, waiting for Taptap Send or the user.
 * [absorbed]: a later card message already brought the real balance (which includes it),
 * so when the amount arrives it is only recorded, the balance is not changed again.
 * [asked]: the "how much was it?" notification was already shown.
 */
data class PendingRemit(val time: Long, val key: String, val absorbed: Boolean = false, val asked: Boolean = false)

/** An amount read from a Taptap Send notification, not matched to a bank SMS yet. */
data class TapAmount(val time: Long, val amount: BigDecimal, val id: String)

/**
 * Saved state: balance, holds, settings, history, monthly totals and short hashes of handled
 * messages (so the same SMS is never counted twice). No message text is stored.
 */
class Store(context: Context) {
    val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("data", Context.MODE_PRIVATE)

    fun holds(): List<Hold> {
        val json = prefs.getString(K_HOLDS, null)
            ?: return listOf(Hold("الحجز", prefs.getString(K_HOLD_OLD, null)?.toBigDecimalOrNull() ?: DEFAULT_HOLD))
        val arr = JSONArray(json)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            o.getString("a").toBigDecimalOrNull()?.let { Hold(o.optString("n"), it) }
        }
    }

    fun setHolds(list: List<Hold>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("n", it.name).put("a", it.amount.toPlainString())) }
        prefs.edit().putString(K_HOLDS, arr.toString()).commit()
    }

    /** Sum of all holds. */
    val hold: BigDecimal get() = holds().fold(BigDecimal.ZERO) { s, h -> s.add(h.amount) }

    fun available(): BigDecimal? = ledger().balance?.subtract(hold)

    /** Day of month the salary arrives, 0 = not set. */
    var salaryDay: Int
        get() = prefs.getInt(K_SALARY_DAY, 0)
        set(v) { prefs.edit().putInt(K_SALARY_DAY, v).commit() }

    /** Notify when "available after hold" drops below this. Null = off. */
    var alertBelow: BigDecimal?
        get() = prefs.getString(K_ALERT, null)?.toBigDecimalOrNull()
        set(v) { prefs.edit().apply { if (v == null) remove(K_ALERT) else putString(K_ALERT, v.toPlainString()) }.commit() }

    var hideOnWidget: Boolean
        get() = prefs.getBoolean(K_HIDE, false)
        set(v) { prefs.edit().putBoolean(K_HIDE, v).putBoolean(K_REVEALED, false).commit() }

    /** Widget number shown for a moment after a tap (only matters when hidden). */
    var revealed: Boolean
        get() = prefs.getBoolean(K_REVEALED, false)
        set(v) { prefs.edit().putBoolean(K_REVEALED, v).commit() }

    val lastUpdate: Long get() = prefs.getLong(K_UPDATED, 0L)

    /** Notification with what's left after every bank SMS. On by default. */
    var notifyEachSms: Boolean
        get() = prefs.getBoolean(K_NOTIFY_SMS, true)
        set(v) { prefs.edit().putBoolean(K_NOTIFY_SMS, v).commit() }

    /** Low-balance notification on/off (the limit itself is [alertBelow]). */
    var alertEnabled: Boolean
        get() = prefs.getBoolean(K_ALERT_ON, true)
        set(v) { prefs.edit().putBoolean(K_ALERT_ON, v).commit() }

    /** Read the amount of a remittance from Taptap Send's notification. */
    var readTaptap: Boolean
        get() = prefs.getBoolean(K_TAPTAP, true)
        set(v) { prefs.edit().putBoolean(K_TAPTAP, v).commit() }

    /** Ask by notification for the amount if it isn't known 10 minutes after the SMS. */
    var askRemit: Boolean
        get() = prefs.getBoolean(K_ASK_REMIT, true)
        set(v) { prefs.edit().putBoolean(K_ASK_REMIT, v).commit() }

    /** Minutes to wait for Taptap Send before asking (1–120). Starts at 1 for trying it out. */
    var askAfterMin: Int
        get() = prefs.getInt(K_ASK_MIN, 1).coerceIn(1, 120)
        set(v) { prefs.edit().putInt(K_ASK_MIN, v.coerceIn(1, 120)).commit() }

    fun pendingRemits(): List<PendingRemit> {
        val arr = JSONArray(prefs.getString(K_PENDING, "[]"))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PendingRemit(o.getLong("t"), o.getString("k"), o.optBoolean("ab"), o.optBoolean("as"))
        }
    }

    fun setPendingRemits(list: List<PendingRemit>) {
        val arr = JSONArray()
        list.takeLast(20).forEach { arr.put(JSONObject().put("t", it.time).put("k", it.key).put("ab", it.absorbed).put("as", it.asked)) }
        prefs.edit().putString(K_PENDING, arr.toString()).commit()
    }

    fun tapAmounts(): List<TapAmount> {
        val arr = JSONArray(prefs.getString(K_TAPS, "[]"))
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            o.getString("a").toBigDecimalOrNull()?.let { TapAmount(o.getLong("t"), it, o.getString("i")) }
        }
    }

    fun setTapAmounts(list: List<TapAmount>) {
        val arr = JSONArray()
        list.takeLast(20).forEach { arr.put(JSONObject().put("t", it.time).put("a", it.amount.toPlainString()).put("i", it.id)) }
        prefs.edit().putString(K_TAPS, arr.toString()).commit()
    }

    /** Amounts learned for remittance SMS (by message key), so "sync" can use them again. */
    fun remitAmounts(): Map<String, BigDecimal> {
        val o = JSONObject(prefs.getString(K_REMIT_AMOUNTS, "{}"))
        return o.keys().asSequence().mapNotNull { k -> o.getString(k).toBigDecimalOrNull()?.let { k to it } }.toMap()
    }

    fun setRemitAmount(key: String, amount: BigDecimal) {
        val o = JSONObject(prefs.getString(K_REMIT_AMOUNTS, "{}"))
        o.put(key, amount.toPlainString())
        val keys = o.keys().asSequence().toList()
        keys.take((keys.size - 100).coerceAtLeast(0)).forEach { o.remove(it) }
        prefs.edit().putString(K_REMIT_AMOUNTS, o.toString()).commit()
    }

    /** Remembers a handled message without changing the balance. */
    fun markSeen(key: String) {
        prefs.edit().putString(K_SEEN, JSONArray((seen() + key).takeLast(MAX_SEEN)).toString()).commit()
    }

    /** Ask for fingerprint / screen lock when opening the app. */
    var lockEnabled: Boolean
        get() = prefs.getBoolean(K_LOCK, false)
        set(v) { prefs.edit().putBoolean(K_LOCK, v).commit() }

    /** Shops the user moved to another category (key: [Categories.key]). */
    fun categoryOverrides(): Map<String, Category> {
        val o = JSONObject(prefs.getString(K_CATS, "{}"))
        return o.keys().asSequence().mapNotNull { k -> runCatching { k to Category.valueOf(o.getString(k)) }.getOrNull() }.toMap()
    }

    fun setCategory(merchant: String, category: Category) {
        val o = JSONObject(prefs.getString(K_CATS, "{}"))
        o.put(Categories.key(merchant), category.name)
        prefs.edit().putString(K_CATS, o.toString()).commit()
    }

    /** Everything the app saved, as JSON (no message text is ever saved, so none is in here). */
    fun exportJson(): String {
        val data = JSONObject()
        for ((k, v) in prefs.all) {
            if (k == K_REVEALED) continue
            val t = when (v) { is String -> "s"; is Int -> "i"; is Long -> "l"; is Boolean -> "b"; else -> continue }
            data.put(k, JSONObject().put("t", t).put("v", v))
        }
        return JSONObject().put("app", BACKUP_APP).put("version", 1).put("data", data).toString(2)
    }

    /** Replaces all saved data with a backup. Returns false (and changes nothing) if the file isn't one. */
    fun importJson(text: String): Boolean {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return false
        if (root.optString("app") != BACKUP_APP) return false
        val data = root.optJSONObject("data") ?: return false
        val edit = prefs.edit().clear()
        for (k in data.keys()) {
            val o = data.getJSONObject(k)
            when (o.getString("t")) {
                "s" -> edit.putString(k, o.getString("v"))
                "i" -> edit.putInt(k, o.getInt("v"))
                "l" -> edit.putLong(k, o.getLong("v"))
                "b" -> edit.putBoolean(k, o.getBoolean("v"))
            }
        }
        return edit.commit()
    }

    fun ledger(): Ledger {
        val balance = prefs.getString(K_BALANCE, null)?.toBigDecimalOrNull()
        val arr = JSONArray(prefs.getString(K_HISTORY, "[]"))
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Entry(
                time = o.getLong("t"),
                type = EntryType.valueOf(o.getString("k")),
                amount = o.dec("a"),
                fee = o.dec("f"),
                balanceBefore = o.dec("b0"),
                balanceAfter = o.dec("b1"),
                note = if (o.has("n")) o.getString("n") else null,
                diff = o.dec("d"),
            )
        }
        return Ledger(balance, list)
    }

    fun totals(): Map<String, MonthTotals> {
        val o = JSONObject(prefs.getString(K_TOTALS, "{}"))
        return o.keys().asSequence().associateWith { k ->
            val m = o.getJSONObject(k)
            fun d(key: String) = m.dec(key) ?: BigDecimal.ZERO
            val mo = m.optJSONObject("m") ?: JSONObject()
            val shops = mo.keys().asSequence().associateWith { BigDecimal(mo.getString(it)) }
            MonthTotals(d("card"), d("pay"), d("out"), d("fees"), d("in"), d("ref"), shops)
        }
    }

    fun save(
        ledger: Ledger,
        seenKeys: Collection<String> = emptyList(),
        replaceSeen: Boolean = false,
        totals: Map<String, MonthTotals>? = null,
    ) {
        val arr = JSONArray()
        for (e in ledger.history) {
            arr.put(JSONObject().apply {
                put("t", e.time)
                put("k", e.type.name)
                e.amount?.let { put("a", it.toPlainString()) }
                e.fee?.let { put("f", it.toPlainString()) }
                e.balanceBefore?.let { put("b0", it.toPlainString()) }
                e.balanceAfter?.let { put("b1", it.toPlainString()) }
                e.note?.let { put("n", it) }
                e.diff?.let { put("d", it.toPlainString()) }
            })
        }
        val seen = (if (replaceSeen) emptyList() else seen()) + seenKeys
        prefs.edit()
            .apply { if (ledger.balance == null) remove(K_BALANCE) else putString(K_BALANCE, ledger.balance.toPlainString()) }
            .putString(K_HISTORY, arr.toString())
            .putString(K_SEEN, JSONArray(seen.takeLast(MAX_SEEN)).toString())
            .putLong(K_UPDATED, System.currentTimeMillis())
            .apply { if (totals != null) putString(K_TOTALS, totalsJson(totals)) }
            .commit()
    }

    private fun totalsJson(map: Map<String, MonthTotals>): String {
        val o = JSONObject()
        for ((k, t) in map) {
            o.put(k, JSONObject()
                .put("card", t.card.toPlainString()).put("pay", t.pay.toPlainString())
                .put("out", t.out.toPlainString()).put("fees", t.fees.toPlainString())
                .put("in", t.received.toPlainString()).put("ref", t.refunds.toPlainString())
                .put("m", JSONObject().apply { t.merchants.forEach { (k, v) -> put(k, v.toPlainString()) } }))
        }
        return o.toString()
    }

    fun seen(): List<String> {
        val arr = JSONArray(prefs.getString(K_SEEN, "[]"))
        return (0 until arr.length()).map { arr.getString(it) }
    }

    private fun JSONObject.dec(key: String): BigDecimal? = if (has(key)) getString(key).toBigDecimalOrNull() else null

    companion object {
        private const val K_BALANCE = "balance"
        private const val K_HOLD_OLD = "hold"
        private const val K_HOLDS = "holds"
        private const val K_SALARY_DAY = "salary_day"
        private const val K_ALERT = "alert_below"
        private const val K_HIDE = "hide_widget"
        private const val K_REVEALED = "revealed"
        private const val K_UPDATED = "updated"
        private const val K_HISTORY = "history"
        private const val K_TOTALS = "totals"
        private const val K_SEEN = "seen"
        private const val K_LOCK = "lock"
        private const val K_NOTIFY_SMS = "notify_sms"
        private const val K_ALERT_ON = "alert_on"
        private const val K_CATS = "cats"
        private const val K_TAPTAP = "read_taptap"
        private const val K_ASK_REMIT = "ask_remit"
        private const val K_PENDING = "pending_remits"
        private const val K_TAPS = "taptap_amounts"
        private const val K_REMIT_AMOUNTS = "remit_amounts"
        private const val K_ASK_MIN = "ask_after_min"
        private const val BACKUP_APP = "rasidy"
        private const val MAX_SEEN = 400
        val DEFAULT_HOLD = BigDecimal("40000")

        /** One-way short hash of a message, only to recognise it again. */
        fun keyOf(sender: String, body: String, time: Long): String {
            val d = MessageDigest.getInstance("SHA-256").digest("$sender|$time|$body".toByteArray())
            return d.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}
