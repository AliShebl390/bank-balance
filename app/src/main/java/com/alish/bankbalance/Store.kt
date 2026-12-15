package com.alish.bankbalance

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.security.MessageDigest

/**
 * Saved state: balance, hold, last update time, history and short hashes of handled
 * messages (so the same SMS is never counted twice). No message text is stored.
 */
class Store(context: Context) {
    val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("data", Context.MODE_PRIVATE)

    var hold: BigDecimal
        get() = prefs.getString(K_HOLD, null)?.toBigDecimalOrNull() ?: DEFAULT_HOLD
        set(v) { prefs.edit().putString(K_HOLD, v.toPlainString()).commit() }

    val lastUpdate: Long get() = prefs.getLong(K_UPDATED, 0L)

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
            )
        }
        return Ledger(balance, list)
    }

    fun save(ledger: Ledger, seenKeys: Collection<String> = emptyList(), replaceSeen: Boolean = false) {
        val arr = JSONArray()
        for (e in ledger.history) {
            arr.put(JSONObject().apply {
                put("t", e.time)
                put("k", e.type.name)
                e.amount?.let { put("a", it.toPlainString()) }
                e.fee?.let { put("f", it.toPlainString()) }
                e.balanceBefore?.let { put("b0", it.toPlainString()) }
                e.balanceAfter?.let { put("b1", it.toPlainString()) }
            })
        }
        val seen = (if (replaceSeen) emptyList() else seen()) + seenKeys
        prefs.edit()
            .apply { if (ledger.balance == null) remove(K_BALANCE) else putString(K_BALANCE, ledger.balance.toPlainString()) }
            .putString(K_HISTORY, arr.toString())
            .putString(K_SEEN, JSONArray(seen.takeLast(MAX_SEEN)).toString())
            .putLong(K_UPDATED, System.currentTimeMillis())
            .commit()
    }

    fun seen(): List<String> {
        val arr = JSONArray(prefs.getString(K_SEEN, "[]"))
        return (0 until arr.length()).map { arr.getString(it) }
    }

    private fun JSONObject.dec(key: String): BigDecimal? = if (has(key)) getString(key).toBigDecimalOrNull() else null

    companion object {
        private const val K_BALANCE = "balance"
        private const val K_HOLD = "hold"
        private const val K_UPDATED = "updated"
        private const val K_HISTORY = "history"
        private const val K_SEEN = "seen"
        private const val MAX_SEEN = 200
        val DEFAULT_HOLD = BigDecimal("40000")

        /** One-way short hash of a message, only to recognise it again. */
        fun keyOf(sender: String, body: String, time: Long): String {
            val d = MessageDigest.getInstance("SHA-256").digest("$sender|$time|$body".toByteArray())
            return d.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}
