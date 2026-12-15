package com.alish.bankbalance

import com.alish.bankbalance.SmsParserTest.Companion.A
import com.alish.bankbalance.SmsParserTest.Companion.B
import com.alish.bankbalance.SmsParserTest.Companion.C
import com.alish.bankbalance.SmsParserTest.Companion.D
import com.alish.bankbalance.SmsParserTest.Companion.E
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class LedgerTest {
    private fun bd(s: String) = BigDecimal(s)

    private fun Ledger.feed(sms: String, t: Long): Ledger = SmsParser.parse(sms)?.let { apply(it, t) } ?: this

    private fun assertMoney(expected: String, actual: BigDecimal?) =
        org.junit.Assert.assertTrue("expected $expected but was $actual", actual != null && bd(expected).compareTo(actual) == 0)

    @Test fun fullSequence() {
        var l = Ledger(bd("63299.87"), emptyList())
        l = l.feed(A, 1); assertMoney("64099.87", l.balance)
        l = l.feed(B, 2); assertMoney("63799.37", l.balance)
        assertMoney("0.50", l.history.first().fee)
        l = l.feed(C, 3); assertMoney("63534.87", l.balance)
        l = l.feed(D, 4); assertMoney("63339.37", l.balance)
        l = l.feed(E, 5); assertMoney("63339.37", l.balance)
        org.junit.Assert.assertEquals(4, l.history.size)

        val available = l.balance!!.subtract(bd("40000"))
        org.junit.Assert.assertEquals("‎23,339.37", Money.full(available))
        org.junit.Assert.assertEquals("‎40,000", Money.short(bd("40000")))
    }

    @Test fun unknownBalanceWaitsForCard() {
        var l = Ledger.EMPTY.feed(A, 1).feed(B, 2)
        assertNull(l.balance)
        org.junit.Assert.assertEquals(2, l.history.size)
        assertNull(l.history.first().balanceAfter)
        l = l.feed(C, 3)
        assertMoney("63534.87", l.balance)
    }

    @Test fun undoRestoresBalance() {
        var l = Ledger(bd("1000"), emptyList()).feed(B, 1)
        assertMoney("699.50", l.balance)
        l = l.undo()
        assertMoney("1000", l.balance)
        org.junit.Assert.assertEquals(0, l.history.size)
        l = l.undo()
        assertMoney("1000", l.balance)
    }

    @Test fun manualThenUndo() {
        var l = Ledger(bd("500"), emptyList()).setManual(bd("750"), 1)
        assertMoney("750", l.balance)
        l = l.undo()
        assertMoney("500", l.balance)
    }

    @Test fun historyCapped() {
        var l = Ledger(bd("0"), emptyList())
        repeat(60) { l = l.feed(A, it.toLong()) }
        org.junit.Assert.assertEquals(50, l.history.size)
        assertMoney("48000", l.balance)
    }
}
