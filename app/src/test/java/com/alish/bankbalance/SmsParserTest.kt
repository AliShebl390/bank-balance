package com.alish.bankbalance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class SmsParserTest {
    companion object {
        const val A = "تم إضافة تحويل لحظي لحسابكم رقم XXXX بمبلغ 800.00 جم من NAME رقم مرجعي 000000000000 يوم 14-12 الساعة 20:12 للمزيد اتصل بـ 19623"
        const val B = "تم تنفيذ تحويل لحظي من حسابكم رقم XXXX بمبلغ 300.00 جم إلى NAME رقم مرجعي 000000000000 يوم 14-12 الساعة 22:56 للمزيد اتصل بـ 19623"
        const val C = "تم خصم EGP 264.5 من بطاقة الخصم المباشر رقم XXXX عند MERCHANT يوم 14/12/26 الساعه 23:24 المتاح 63534.87EGP للمزيد إتصل ب ١٩٦٢٣"
        const val D = "تم خصم EGP 195.5 من بطاقة الخصم المباشر رقم XXXX عند MERCHANT يوم 15/12/26 الساعه 00:07 المتاح 63339.37EGP للمزيد إتصل ب ١٩٦٢٣"
        const val E = "هذا الكود سرى 123456. لا تشاركه مع احد"
    }

    private fun bd(s: String) = BigDecimal(s)

    @Test fun transferIn() = assertEquals(Parsed.TransferIn(bd("800.00")), SmsParser.parse(A))

    @Test fun transferOut() = assertEquals(Parsed.TransferOut(bd("300.00")), SmsParser.parse(B))

    @Test fun cardPurchase() {
        assertEquals(Parsed.Card(bd("63534.87"), bd("264.5"), "MERCHANT"), SmsParser.parse(C))
        assertEquals(Parsed.Card(bd("63339.37"), bd("195.5"), "MERCHANT"), SmsParser.parse(D))
    }

    @Test fun otpIgnored() {
        assertNull(SmsParser.parse(E))
        assertNull(SmsParser.parse("Your OTP is 1234 بمبلغ 500 تم إضافة"))
        assertNull(SmsParser.parse("كود التفعيل 5555"))
    }

    @Test fun otherIgnored() = assertNull(SmsParser.parse("عميلنا العزيز استمتع بعروض البنك"))

    @Test fun arabicDigitsAndCommas() {
        assertEquals(
            Parsed.Card(bd("63534.87"), bd("1264.5")),
            SmsParser.parse("تم خصم EGP ١,٢٦٤.٥ من بطاقة الخصم المباشر المتاح ٦٣,٥٣٤.٨٧ EGP"),
        )
        assertEquals(Parsed.TransferIn(bd("12500.00")), SmsParser.parse("تم إضافة تحويل لحظي لحسابكم بمبلغ 12,500.00 جم"))
    }

    @Test fun sender() {
        assertTrue(SmsParser.isBankSender("BanK-AlAhly"))
        assertTrue(SmsParser.isBankSender("alahly"))
        assertFalse(SmsParser.isBankSender("CIB"))
        assertFalse(SmsParser.isBankSender(null))
    }

    @Test fun fees() {
        assertEquals(bd("0.50"), SmsParser.instaPayFee(bd("300")))
        assertEquals(bd("5.00"), SmsParser.instaPayFee(bd("5000")))
        assertEquals(bd("20.00"), SmsParser.instaPayFee(bd("30000")))
        assertEquals(bd("1.23"), SmsParser.instaPayFee(bd("1234")))
    }
}
