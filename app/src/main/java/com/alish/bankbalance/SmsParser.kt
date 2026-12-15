package com.alish.bankbalance

import java.math.BigDecimal
import java.math.RoundingMode

/** What a bank SMS means. Only the parsed numbers are kept, never the message text. */
sealed class Parsed {
    /** Card purchase: the message carries the real balance after it. */
    data class Card(val balance: BigDecimal, val purchase: BigDecimal?) : Parsed()

    /** InstaPay transfer out: no balance in the message, a fee is charged. */
    data class TransferOut(val amount: BigDecimal) : Parsed() {
        val fee: BigDecimal get() = SmsParser.instaPayFee(amount)
    }

    /** Money received: no balance in the message, no fee. */
    data class TransferIn(val amount: BigDecimal) : Parsed()
}

object SmsParser {
    private val BALANCE = Regex("""المتاح\s*([\d.]+)\s*EGP""")
    private val PURCHASE = Regex("""تم خصم\s*EGP\s*([\d.]+)""")
    private val AMOUNT = Regex("""بمبلغ\s*([\d.]+)""")
    private val ADDED = Regex("""تم\s+[إا]ضافة""")
    private val THOUSANDS = Regex("""(?<=\d)[,٬](?=\d)""")

    private val FEE_RATE = BigDecimal("0.001")
    private val MIN_FEE = BigDecimal("0.50")
    private val MAX_FEE = BigDecimal("20.00")

    fun isBankSender(sender: String?): Boolean = sender?.contains("AlAhly", ignoreCase = true) == true

    /** "كود" also covers "الكود". */
    fun isOtp(text: String): Boolean = text.contains("كود") || text.contains("OTP", ignoreCase = true)

    /** Arabic-Indic digits to 0-9, Arabic decimal mark to ".", thousands commas removed. */
    fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            sb.append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    '٫' -> '.'
                    else -> c
                }
            )
        }
        return THOUSANDS.replace(sb, "")
    }

    /** Null means: ignore this message. */
    fun parse(raw: String): Parsed? {
        if (isOtp(raw)) return null
        val text = normalize(raw)
        if (text.contains("المتاح")) {
            val balance = number(BALANCE, text) ?: return null
            return Parsed.Card(balance, number(PURCHASE, text))
        }
        if (text.contains("تحويل لحظي من حسابكم")) {
            return number(AMOUNT, text)?.let { Parsed.TransferOut(it) }
        }
        if (ADDED.containsMatchIn(text)) {
            return number(AMOUNT, text)?.let { Parsed.TransferIn(it) }
        }
        return null
    }

    /** 0.1% of the amount, at least 0.50 and at most 20.00, rounded to 2 decimals. */
    fun instaPayFee(amount: BigDecimal): BigDecimal =
        amount.multiply(FEE_RATE).max(MIN_FEE).min(MAX_FEE).setScale(2, RoundingMode.HALF_UP)

    /** Parses typed input the same way as SMS numbers (Arabic digits, commas). */
    fun parseNumber(input: String): BigDecimal? =
        normalize(input.trim()).replace(",", "").replace(" ", "").toBigDecimalOrNull()

    private fun number(regex: Regex, text: String): BigDecimal? =
        regex.find(text)?.groupValues?.get(1)?.trim('.')?.toBigDecimalOrNull()
}
