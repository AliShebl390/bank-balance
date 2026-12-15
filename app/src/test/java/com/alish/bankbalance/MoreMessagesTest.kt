package com.alish.bankbalance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** Formats seen in the user's real inbox (personal details replaced). */
class MoreMessagesTest {
    private fun bd(s: String) = BigDecimal(s)

    @Test fun oldCardFormat() = assertEquals(
        Parsed.Card(bd("427.73"), bd("154.93"), "Uber Cai"),
        SmsParser.parse("تم خصم 154.93EGP من بطاقة الخصم المباشر رقم XXXX عند Uber Cai يوم 01/05 الساعه 04:00 المتاح 427.73 للمزيد إتصل ب 19623"),
    )

    @Test fun instantPaymentOut() = assertEquals(
        Parsed.PaymentOut(bd("14.29"), "Mobile Recharge"),
        SmsParser.parse("تم خصم مبلغ 14.29 جم لحظيا باستخدام (شبكة المدفوعات اللحظية) من حسابكم رقم XXXX عند Mobile Recharge يوم 04-29 الساعة12:22 مرجع التاجر XXXX للمزيد اتصل بـ 19623."),
    )

    @Test fun cardRefund() = assertEquals(
        Parsed.Refund(bd("399.00"), "FAWRY*SHOP CAIRO C"),
        SmsParser.parse("تم رد مبلغ 399.00EGP لبطاقه الخصم المباشر رقم XXXX الساعه 19:59 يوم 08/04 الذي تم خصمه من FAWRY*SHOP CAIRO C"),
    )

    @Test fun instantRefund() = assertEquals(
        Parsed.Refund(bd("21.43"), "InstaPay top-up"),
        SmsParser.parse("تم رد مبلغ 21.43 جم لحظيا باستخدام شبكة المدفوعات اللحظية لحسابكم رقم XXXX الذى تم خصمه عند InstaPay top-up يوم 09-21 الساعة 21:25 رقم مرجعي XXXX للمزيد اتصل بـ 19623."),
    )

    @Test fun transferInShortFormat() = assertEquals(
        Parsed.TransferIn(bd("3150")),
        SmsParser.parse("تم اضافه تحويل  3150 EGP   لحساب  1017  مرجع  599INTAXXXXLG"),
    )

    @Test fun remittanceWithoutAmountIgnored() = assertNull(SmsParser.parse("اضيف لحسابكم حوالة رقم 123456"))

    @Test fun remittanceWithAmountAdded() = assertEquals(
        Parsed.TransferIn(bd("2500.00")),
        SmsParser.parse("اضيف لحسابكم حوالة رقم 123456 بمبلغ 2,500.00 جم"),
    )

    @Test fun dollarsIgnored() {
        assertNull(SmsParser.parse("تم إضافة تحويل  USD287لحساب  0014مرجع  599FTIXXXX"))
        assertNull(SmsParser.parse("تم إضافة تحويل بمبلغ  USD425  على الحساب 0635###0014. من NAME برقم مرجعي XXXXFTIXXXX"))
    }

    @Test fun declinedIgnored() {
        val m = "ناسف لعدم إتمام المعاملة بمبلغ 94.99 التي تمت باستخدم البطاقة رقم XXXX By Mobile payment بسبب تجاوز حدود الاستخدام,المتاح 0.00 للمزيد اتصل بـ19623"
        assertNull(SmsParser.parse(m))
        assertTrue(SmsParser.isKnownIgnored(m))
    }

    @Test fun noiseNotShownAsUnknown() {
        assertFalse(SmsParser.looksLikeMoney("Your Al Ahly Net/NBE Mobile account was logged into on 02-11-2026 22:03:59"))
        assertFalse(SmsParser.looksLikeMoney("اضيف لحسابكم حوالة رقم 123456"))
        assertTrue(SmsParser.looksLikeMoney("تم سحب نقدي بمبلغ 500 جم"))
    }

    @Test fun ledgerWithNewTypes() {
        var l = Ledger(bd("1000"), emptyList())
        l = l.apply(Parsed.PaymentOut(bd("14.29"), "Mobile Recharge"), 1)
        l = l.apply(Parsed.Refund(bd("21.43"), "InstaPay top-up"), 2)
        assertEquals(0, bd("1007.14").compareTo(l.balance))
        assertEquals(EntryType.REFUND, l.history.first().type)
        l = l.undo()
        assertEquals(0, bd("985.71").compareTo(l.balance))
    }
}
