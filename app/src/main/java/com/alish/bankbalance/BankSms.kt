package com.alish.bankbalance

import android.content.Context
import android.provider.Telephony

object BankSms {
    private val lock = Any()

    /** Handles one complete (already joined) SMS. Returns true if it changed anything. */
    fun handle(context: Context, sender: String?, body: String, time: Long): Boolean {
        if (!SmsParser.isBankSender(sender)) return false
        val parsed = SmsParser.parse(body) ?: return false
        val key = Store.keyOf(sender!!, body, time)
        synchronized(lock) {
            val store = Store(context)
            if (key in store.seen()) return false
            store.save(store.ledger().apply(parsed, time), listOf(key))
        }
        BalanceWidget.updateAll(context)
        return true
    }

    /** Bank messages (not OTP) that no rule understands, masked and grouped by kind. */
    fun unknownSamples(context: Context): List<Samples.Sample> {
        val masked = mutableListOf<String>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
            "${Telephony.Sms.ADDRESS} LIKE ?",
            arrayOf("%AlAhly%"),
            "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val body = c.getString(1) ?: continue
                if (!SmsParser.isBankSender(c.getString(0)) || SmsParser.isKnownIgnored(body)) continue
                if (!SmsParser.looksLikeMoney(body)) continue
                if (SmsParser.parse(body) == null) masked += Samples.mask(body)
            }
        }
        return Samples.group(masked)
    }

    sealed class SyncResult {
        data class Done(val applied: Int) : SyncResult()
        data object NoBalanceMessage : SyncResult()
    }

    /**
     * Finds the newest bank message that carries the balance ("المتاح"), starts from it,
     * then applies every later transfer in time order. Replaces the saved history.
     */
    fun sync(context: Context): SyncResult {
        data class Msg(val sender: String, val body: String, val time: Long)

        val msgs = mutableListOf<Msg>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.ADDRESS} LIKE ?",
            arrayOf("%AlAhly%"),
            "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val sender = c.getString(0) ?: continue
                val body = c.getString(1) ?: continue
                if (SmsParser.isBankSender(sender)) msgs += Msg(sender, body, c.getLong(2))
            }
        }

        val parsed = msgs.map { it to SmsParser.parse(it.body) }
        val start = parsed.indexOfLast { it.second is Parsed.Card }
        if (start < 0) return SyncResult.NoBalanceMessage

        var ledger = Ledger.EMPTY
        val keys = mutableListOf<String>()
        for ((m, p) in parsed.drop(start)) {
            if (p == null) continue
            ledger = ledger.apply(p, m.time)
            keys += Store.keyOf(m.sender, m.body, m.time)
        }
        synchronized(lock) { Store(context).save(ledger, keys, replaceSeen = true) }
        BalanceWidget.updateAll(context)
        return SyncResult.Done(keys.size)
    }
}
