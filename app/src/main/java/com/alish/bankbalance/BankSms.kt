package com.alish.bankbalance

import android.content.Context
import android.provider.Telephony

object BankSms {
    val lock = Any()

    private data class Msg(val sender: String, val body: String, val time: Long)

    /** Handles one complete (already joined) SMS. Returns true if it changed anything. */
    fun handle(context: Context, sender: String?, body: String, time: Long): Boolean {
        if (!SmsParser.isBankSender(sender)) return false
        if (SmsParser.isRemittanceWithoutAmount(body)) {
            Remittances.onSms(context, Remittances.keyOf(body), time)
            return true
        }
        val parsed = SmsParser.parse(body) ?: return false
        val key = Store.keyOf(sender!!, body, time)
        val before: java.math.BigDecimal?
        val after: java.math.BigDecimal?
        var entry: Entry? = null
        synchronized(lock) {
            val store = Store(context)
            if (key in store.seen()) return false
            before = store.available()
            val ledger = store.ledger().apply(parsed, time)
            store.save(ledger, listOf(key), totals = Totals.add(store.totals(), ledger.history.first()))
            entry = ledger.history.first()
            if (parsed is Parsed.Card) Remittances.absorbBefore(store, time)
            after = store.available()
        }
        BalanceWidget.updateAll(context)
        Alerts.check(context, before, after)
        entry?.let { Alerts.afterSms(context, it) }
        return true
    }

    sealed class SyncResult {
        data class Done(val applied: Int) : SyncResult()
        data object NoBalanceMessage : SyncResult()
    }

    private fun readInbox(context: Context, newestFirst: Boolean): List<Msg> {
        val msgs = mutableListOf<Msg>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.ADDRESS} LIKE ?",
            arrayOf("%AlAhly%"),
            "${Telephony.Sms.DATE} " + if (newestFirst) "DESC" else "ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val sender = c.getString(0) ?: continue
                val body = c.getString(1) ?: continue
                if (SmsParser.isBankSender(sender)) msgs += Msg(sender, body, c.getLong(2))
            }
        }
        return msgs
    }

    /**
     * Finds the newest bank message that carries the balance ("المتاح"), starts from it,
     * then applies every later transfer in time order. Replaces the saved history.
     * Monthly totals are rebuilt from every bank message in the inbox.
     */
    fun sync(context: Context): SyncResult {
        val known = Store(context).remitAmounts()
        val parsed = readInbox(context, newestFirst = false).map { m ->
            m to (SmsParser.parse(m.body) ?: if (SmsParser.isRemittanceWithoutAmount(m.body)) {
                known[Remittances.keyOf(m.body)]?.let { Parsed.Remittance(it) }
            } else null)
        }
        val start = parsed.indexOfLast { it.second is Parsed.Card }
        if (start < 0) return SyncResult.NoBalanceMessage

        var totals = emptyMap<String, MonthTotals>()
        for ((m, p) in parsed) if (p != null) totals = Totals.add(totals, Ledger.entryFor(p, m.time, null))

        var ledger = Ledger.EMPTY
        val keys = mutableListOf<String>()
        for ((m, p) in parsed.drop(start)) {
            if (p == null) continue
            ledger = ledger.apply(p, m.time)
            keys += Store.keyOf(m.sender, m.body, m.time)
        }
        synchronized(lock) {
            val store = Store(context)
            // Keep the keys of remittances still waiting, so the same SMS isn't taken again.
            val waiting = store.pendingRemits().map { it.key }
            store.save(ledger, keys + waiting, replaceSeen = true, totals = totals)
            Remittances.absorbBefore(store, parsed[start].first.time)
        }
        BalanceWidget.updateAll(context)
        return SyncResult.Done(keys.size)
    }

    /** Bank messages with money in them that no rule understands, masked and grouped by kind. */
    fun unknownSamples(context: Context): List<Samples.Sample> =
        Samples.group(
            readInbox(context, newestFirst = true)
                .filter { !SmsParser.isKnownIgnored(it.body) && SmsParser.looksLikeMoney(it.body) && SmsParser.parse(it.body) == null }
                .map { Samples.mask(it.body) }
        )

    /** Undo the newest entry, from the app. */
    fun undo(context: Context) {
        synchronized(lock) {
            val store = Store(context)
            val ledger = store.ledger()
            val last = ledger.history.firstOrNull() ?: return
            store.save(ledger.undo(), totals = Totals.add(store.totals(), last, -1))
        }
        BalanceWidget.updateAll(context)
    }

    /** Manual balance correction, from the app. */
    fun setBalance(context: Context, value: java.math.BigDecimal) {
        synchronized(lock) {
            val store = Store(context)
            val ledger = store.ledger()
            if (ledger.balance != null && ledger.balance.compareTo(value) == 0) return
            store.save(ledger.setManual(value, System.currentTimeMillis()))
        }
        BalanceWidget.updateAll(context)
    }
}
