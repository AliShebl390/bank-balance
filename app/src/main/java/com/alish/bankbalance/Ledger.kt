package com.alish.bankbalance

import java.math.BigDecimal

enum class EntryType(val label: String) {
    OUT("إنستاباي صادر"),
    IN("إنستاباي وارد"),
    CARD("بطاقة"),
    PAY("دفع لحظي"),
    REFUND("استرداد"),
    MANUAL("تعديل يدوي"),
}

/**
 * One handled message (or manual correction). [balanceAfter] is null when the balance
 * was not known yet, so the entry is kept for history but changed nothing.
 */
data class Entry(
    val time: Long,
    val type: EntryType,
    val amount: BigDecimal?,
    val fee: BigDecimal?,
    val balanceBefore: BigDecimal?,
    val balanceAfter: BigDecimal?,
)

/** Current balance plus history, newest first. Immutable: every change returns a new Ledger. */
data class Ledger(val balance: BigDecimal?, val history: List<Entry>) {

    fun apply(p: Parsed, time: Long): Ledger {
        val b = balance
        val entry = when (p) {
            is Parsed.Card -> Entry(time, EntryType.CARD, p.purchase, null, b, p.balance)
            is Parsed.TransferOut -> {
                val fee = p.fee
                Entry(time, EntryType.OUT, p.amount, fee, b, b?.subtract(p.amount)?.subtract(fee))
            }
            is Parsed.PaymentOut -> Entry(time, EntryType.PAY, p.amount, null, b, b?.subtract(p.amount))
            is Parsed.TransferIn -> Entry(time, EntryType.IN, p.amount, null, b, b?.add(p.amount))
            is Parsed.Refund -> Entry(time, EntryType.REFUND, p.amount, null, b, b?.add(p.amount))
        }
        return push(entry)
    }

    fun setManual(value: BigDecimal, time: Long): Ledger =
        push(Entry(time, EntryType.MANUAL, null, null, balance, value))

    fun undo(): Ledger {
        val last = history.firstOrNull() ?: return this
        val restored = if (last.balanceAfter != null) last.balanceBefore else balance
        return Ledger(restored, history.drop(1))
    }

    private fun push(e: Entry): Ledger =
        Ledger(e.balanceAfter ?: balance, (listOf(e) + history).take(MAX_HISTORY))

    companion object {
        const val MAX_HISTORY = 50
        val EMPTY = Ledger(null, emptyList())
    }
}
