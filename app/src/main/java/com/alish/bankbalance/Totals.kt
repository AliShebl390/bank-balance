package com.alish.bankbalance

import java.math.BigDecimal
import java.math.BigDecimal.ZERO
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Money in and out for one month. Kept apart from the history, which only holds 50 entries.
 * [merchants]: spending per shop (refunds subtracted), plus [Categories.TRANSFER_KEY] and
 * [Categories.FEE_KEY]; used for the per-category breakdown.
 */
data class MonthTotals(
    val card: BigDecimal = ZERO,
    val pay: BigDecimal = ZERO,
    val out: BigDecimal = ZERO,
    val fees: BigDecimal = ZERO,
    val received: BigDecimal = ZERO,
    val refunds: BigDecimal = ZERO,
    val merchants: Map<String, BigDecimal> = emptyMap(),
) {
    val spent: BigDecimal get() = card.add(pay).add(out).add(fees).subtract(refunds)

    fun plus(e: Entry, sign: Int): MonthTotals {
        fun s(v: BigDecimal?) = (v ?: ZERO).let { if (sign < 0) it.negate() else it }
        fun Map<String, BigDecimal>.add(key: String, v: BigDecimal): Map<String, BigDecimal> {
            val n = (this[key] ?: ZERO).add(v)
            return if (n.signum() == 0) this - key else this + (key to n)
        }
        val shop = e.note ?: ""
        return when (e.type) {
            EntryType.CARD -> copy(card = card.add(s(e.amount)), merchants = merchants.add(shop, s(e.amount)))
            EntryType.PAY -> copy(pay = pay.add(s(e.amount)), merchants = merchants.add(shop, s(e.amount)))
            EntryType.OUT -> copy(
                out = out.add(s(e.amount)),
                fees = fees.add(s(e.fee)),
                merchants = merchants.add(Categories.TRANSFER_KEY, s(e.amount)).add(Categories.FEE_KEY, s(e.fee)),
            )
            EntryType.IN, EntryType.REMIT -> copy(received = received.add(s(e.amount)))
            EntryType.REFUND -> copy(refunds = refunds.add(s(e.amount)), merchants = merchants.add(shop, s(e.amount).negate()))
            EntryType.MANUAL -> this
        }
    }
}

object Totals {
    private const val KEEP_MONTHS = 13

    fun monthKey(time: Long): String = SimpleDateFormat("yyyy-MM", Locale.US).format(Date(time))

    /** Adds (sign 1) or removes (sign -1, for undo) one entry. Keeps the last 13 months. */
    fun add(map: Map<String, MonthTotals>, e: Entry, sign: Int = 1): Map<String, MonthTotals> {
        if (e.type == EntryType.MANUAL) return map
        val key = monthKey(e.time)
        val updated = map + (key to (map[key] ?: MonthTotals()).plus(e, sign))
        return updated.toSortedMap().entries.toList().takeLast(KEEP_MONTHS).associate { it.key to it.value }
    }

    private val MONTHS = listOf(
        "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
        "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر",
    )

    /** "2026-12" -> "ديسمبر 2026" */
    fun monthName(key: String): String {
        val (y, m) = key.split("-")
        return "${MONTHS[m.toInt() - 1]} $y"
    }
}
