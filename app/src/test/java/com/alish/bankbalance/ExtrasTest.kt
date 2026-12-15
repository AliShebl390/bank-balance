package com.alish.bankbalance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

class ExtrasTest {
    private fun bd(s: String) = BigDecimal(s)
    private fun same(expected: String, actual: BigDecimal?) = assertEquals(0, bd(expected).compareTo(actual ?: bd("-999999")))

    @Test fun noDiffWhenEverythingCounted() {
        val l = Ledger(bd("63799.37"), emptyList()).apply(Parsed.Card(bd("63534.87"), bd("264.5")), 1)
        assertNull(l.history.first().diff)
    }

    @Test fun diffWhenSomethingMissed() {
        // App thought 1000, bought 100, bank says 880: 20 went somewhere the app didn't see.
        val l = Ledger(bd("1000"), emptyList()).apply(Parsed.Card(bd("880"), bd("100")), 1)
        same("-20", l.history.first().diff)
        same("880", l.balance)
    }

    @Test fun noDiffWithoutKnownBalance() =
        assertNull(Ledger.EMPTY.apply(Parsed.Card(bd("880"), bd("100")), 1).history.first().diff)

    private fun millis(y: Int, m: Int, d: Int) =
        LocalDate.of(y, m, d).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 3_600_000

    @Test fun monthlyTotalsAndUndo() {
        val dec = millis(2026, 12, 10)
        val nov = millis(2026, 11, 30)
        var t = emptyMap<String, MonthTotals>()
        val card = Ledger.entryFor(Parsed.Card(bd("500"), bd("100")), dec, null)
        val out = Ledger.entryFor(Parsed.TransferOut(bd("300")), dec, bd("1000"))
        val refund = Ledger.entryFor(Parsed.Refund(bd("40")), dec, bd("1000"))
        val inNov = Ledger.entryFor(Parsed.TransferIn(bd("800")), nov, bd("1000"))
        t = Totals.add(t, card); t = Totals.add(t, out); t = Totals.add(t, refund); t = Totals.add(t, inNov)

        val d = t.getValue("2026-12")
        same("100", d.card); same("300", d.out); same("0.50", d.fees); same("40", d.refunds)
        same("360.50", d.spent)
        same("800", t.getValue("2026-11").received)

        t = Totals.add(t, out, -1)
        same("60", t.getValue("2026-12").spent)
        assertEquals("ديسمبر 2026", Totals.monthName("2026-12"))
    }

    @Test fun totalsKeepThirteenMonths() {
        var t = emptyMap<String, MonthTotals>()
        for (m in 1..12) t = Totals.add(t, Ledger.entryFor(Parsed.TransferIn(bd("1")), millis(2025, m, 15), null))
        for (m in 1..3) t = Totals.add(t, Ledger.entryFor(Parsed.TransferIn(bd("1")), millis(2026, m, 15), null))
        assertEquals(13, t.size)
        assertEquals("2025-03", t.keys.first())
    }

    @Test fun allowance() {
        val a = Allowance.compute(bd("2000"), 25, LocalDate.of(2026, 12, 15))!!
        assertEquals(10, a.daysLeft); same("200", a.perDay)

        val b = Allowance.compute(bd("1700"), 1, LocalDate.of(2026, 12, 15))!!
        assertEquals(17, b.daysLeft); same("100", b.perDay)

        // Payday today: counts to next month.
        assertEquals(31, Allowance.compute(bd("100"), 15, LocalDate.of(2026, 12, 15))!!.daysLeft)
        // 31st in February -> 28th.
        assertEquals(18, Allowance.compute(bd("100"), 31, LocalDate.of(2027, 2, 10))!!.daysLeft)
        // Negative available -> 0 per day.
        same("0", Allowance.compute(bd("-50"), 25, LocalDate.of(2026, 12, 15))!!.perDay)
        assertNull(Allowance.compute(bd("100"), 0))
    }
}
