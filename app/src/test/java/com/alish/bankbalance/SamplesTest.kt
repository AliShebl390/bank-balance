package com.alish.bankbalance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplesTest {
    @Test fun masksTransferDetails() {
        val m = Samples.mask("تم إضافة تحويل لحظي لحسابكم رقم 1234 بمبلغ 800.00 جم من AHMED ALI رقم مرجعي 987654321012 يوم 14-12 الساعة 20:12")
        assertFalse(m.contains("AHMED"))
        assertFalse(m.contains("1234 "))
        assertFalse(m.contains("987654321012"))
        assertTrue(m.contains("800.00"))
        assertTrue(m.contains("رقم مرجعي XXXX"))
        assertTrue(m.contains("من NAME رقم"))
    }

    @Test fun keepsCardWording() {
        val m = Samples.mask("تم سحب EGP 2000 من بطاقة الخصم المباشر رقم XXXX5678 من ماكينة ATM يوم ١٤/١٢/٢٦ المتاح 100EGP")
        assertTrue(m.contains("من بطاقة الخصم المباشر رقم XXXX"))
        assertFalse(m.contains("5678"))
        assertTrue(m.contains("2000"))
        assertTrue(m.contains("14/12/26"))
    }

    @Test fun groupsSameKind() {
        val g = Samples.group(listOf(
            "تم سحب نقدي بمبلغ 500 جم من ماكينة",
            "تم سحب نقدي بمبلغ 1500 جم من ماكينة",
            "تم سداد فاتورة بمبلغ 120 جم",
        ))
        assertEquals(2, g.size)
        assertEquals(2, g[0].count)
        assertEquals("تم سحب نقدي بمبلغ 500 جم من ماكينة", g[0].text)
    }
}
