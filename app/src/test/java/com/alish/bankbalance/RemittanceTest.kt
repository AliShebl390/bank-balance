package com.alish.bankbalance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class RemittanceTest {
    private fun bd(s: String) = BigDecimal(s)

    @Test fun remittanceWithoutAmountDetected() {
        assertTrue(SmsParser.isRemittanceWithoutAmount("اضيف لحسابكم حوالة رقم 07263689689467723034"))
        assertFalse(SmsParser.isRemittanceWithoutAmount("اضيف لحسابكم حوالة رقم 123 بمبلغ 2,500.00 جم"))
        assertFalse(SmsParser.isRemittanceWithoutAmount("تم إضافة تحويل لحظي لحسابكم رقم XXXX بمبلغ 800.00 جم"))
        assertFalse(SmsParser.isRemittanceWithoutAmount("هذا الكود سرى 123456"))
    }

    @Test fun taptapDelivered() = assertEquals(
        bd("7350.00"),
        SmsParser.taptapAmount("Transfer delivered Aly Mohamed has received your transfer of EGP 7,350.00."),
    )

    @Test fun taptapOtherNotificationsIgnored() {
        assertNull(SmsParser.taptapAmount("Send money home today! Rates up to EGP 50.25"))
        assertNull(SmsParser.taptapAmount("Transfer delivered"))
    }

    @Test fun taptapArabic() = assertEquals(bd("1200"), SmsParser.taptapAmount("تم تسليم تحويلك ١٬٢٠٠ جنيه"))

    @Test fun closestWithinWindow() {
        val sms = 1_000_000_000L
        val taps = listOf(sms - 40 * 60_000L, sms - 3 * 60_000L, sms + 5 * 60_000L)
        assertEquals(sms - 3 * 60_000L, Remittances.closest(sms, taps) { it })
        assertNull(Remittances.closest(sms, listOf(sms - 31 * 60_000L)) { it })
    }

    @Test fun remittanceAddsToBalanceAndTotals() {
        val l = Ledger(bd("63339.37"), emptyList()).apply(Parsed.Remittance(bd("7350.00")), 0)
        assertEquals(bd("70689.37"), l.balance)
        assertEquals(EntryType.REMIT, l.history.first().type)
        val t = Totals.add(emptyMap(), l.history.first())
        assertEquals(bd("7350.00"), t.values.first().received)
    }

    @Test fun recordOnlyKeepsBalance() {
        val l = Ledger(bd("70689.37"), emptyList()).recordOnly(bd("7350.00"), 0)
        assertEquals(bd("70689.37"), l.balance)
        assertEquals(bd("70689.37"), l.undo().balance)
    }
}
