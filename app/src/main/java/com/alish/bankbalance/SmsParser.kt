package com.alish.bankbalance

import java.math.BigDecimal
import java.math.RoundingMode

/** What a bank SMS means. Only the parsed numbers are kept, never the message text. */
sealed class Parsed {
    /** Card purchase: the message carries the real balance after it. */
    data class Card(val balance: BigDecimal, val purchase: BigDecimal?, val merchant: String? = null) : Parsed()

    /** InstaPay transfer out: no balance in the message, a fee is charged. */
    data class TransferOut(val amount: BigDecimal) : Parsed() {
        val fee: BigDecimal get() = SmsParser.instaPayFee(amount)
    }

    /**
     * Instant payment from the account (mobile recharge, merchant). InstaPay has no single
     * fee for these (it depends on the service, many are free), so only the amount is taken.
     */
    data class PaymentOut(val amount: BigDecimal, val merchant: String? = null) : Parsed()

    /** Money received: no balance in the message, no fee. */
    data class TransferIn(val amount: BigDecimal) : Parsed()

    /** Remittance ("حوالة") into the account. The amount may come from the SMS, Taptap Send or the user. */
    data class Remittance(val amount: BigDecimal) : Parsed()

    /** Money returned (card refund or instant-payment refund). */
    data class Refund(val amount: BigDecimal, val merchant: String? = null) : Parsed()
}

object SmsParser {
    private val BALANCE = Regex("""المتاح\s*([\d.]+)""")
    private val PURCHASE = Regex("""تم خصم\s*(?:EGP\s*)?([\d.]+)""")
    private val BI_AMOUNT = Regex("""بمبلغ\s*([\d.]+)""")
    private val MABLAGH = Regex("""مبلغ\s*([\d.]+)""")
    private val EGP_AMOUNT = Regex("""([\d.]+)\s*(?:EGP|جم|جنيه)""")
    private val ADDED = Regex("""تم\s+[إا]ضاف[ةه]|[أا]ضيف\s+لحسابكم""")
    private val REMIT = Regex("""حوال[ةه]""")
    private val THOUSANDS = Regex("""(?<=\d)[,٬](?=\d)""")
    private val MONEY_HINT = Regex("""مبلغ|EGP|جم|USD|المتاح""")
    private val AT_MERCHANT = Regex("""عند\s+(.+?)\s+(?:يوم|الساعة|الساعه|مرجع|رقم)""")
    private val REFUND_FROM = Regex("""تم خصمه\s+(?:من|عند)\s+(.+?)(?:\s+يوم|\s+الساعة|\s+الساعه|\s+رقم|\s+للمزيد|$)""")

    private val FEE_RATE = BigDecimal("0.001")
    private val MIN_FEE = BigDecimal("0.50")
    private val MAX_FEE = BigDecimal("20.00")

    fun isBankSender(sender: String?): Boolean = sender?.contains("AlAhly", ignoreCase = true) == true

    /** "كود" also covers "الكود". */
    fun isOtp(text: String): Boolean = text.contains("كود") || text.contains("OTP", ignoreCase = true)

    /**
     * Messages ignored on purpose: OTP, declined transactions (their "المتاح" is a usage
     * limit, not the balance) and anything in US dollars (a different account).
     */
    fun isKnownIgnored(raw: String): Boolean =
        isOtp(raw) || raw.contains("لعدم إتمام") || raw.contains("لعدم اتمام") || raw.contains("USD")

    /** Ignored message that still mentions money: worth showing in "unknown messages". */
    fun looksLikeMoney(raw: String): Boolean = MONEY_HINT.containsMatchIn(normalize(raw))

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
        if (isKnownIgnored(raw)) return null
        val text = normalize(raw)
        if (text.contains("المتاح")) {
            val balance = number(BALANCE, text) ?: return null
            return Parsed.Card(balance, number(PURCHASE, text), merchant(AT_MERCHANT, text))
        }
        if (text.contains("تحويل لحظي من حسابكم")) {
            return number(BI_AMOUNT, text)?.let { Parsed.TransferOut(it) }
        }
        // Refund first: refund messages also say "الذي تم خصمه".
        if (text.contains("تم رد")) {
            return number(MABLAGH, text)?.let { Parsed.Refund(it, merchant(REFUND_FROM, text) ?: merchant(AT_MERCHANT, text)) }
        }
        if (text.contains("تم خصم") && text.contains("لحظي")) {
            return number(MABLAGH, text)?.let { Parsed.PaymentOut(it, merchant(AT_MERCHANT, text)) }
        }
        if (ADDED.containsMatchIn(text)) {
            // A remittance without an amount is handled apart: see [isRemittanceWithoutAmount].
            val amount = number(BI_AMOUNT, text) ?: number(EGP_AMOUNT, text) ?: return null
            return if (REMIT.containsMatchIn(text)) Parsed.Remittance(amount) else Parsed.TransferIn(amount)
        }
        return null
    }

    /** "اضيف لحسابكم حوالة رقم …" with no amount: the amount has to come from Taptap Send or the user. */
    fun isRemittanceWithoutAmount(raw: String): Boolean {
        if (isKnownIgnored(raw)) return false
        val text = normalize(raw)
        return ADDED.containsMatchIn(text) && REMIT.containsMatchIn(text) && !text.contains("المتاح") &&
            number(BI_AMOUNT, text) == null && number(EGP_AMOUNT, text) == null
    }

    private val TAPTAP_AMOUNT = Regex("""(?:EGP|E£)\s*([\d.]+)|([\d.]+)\s*(?:EGP|جنيه|ج\.م)""", RegexOption.IGNORE_CASE)
    private val TAPTAP_DONE = Regex("""deliver|receiv|وصل|استلم|تسليم|استلام|اتسلم""", RegexOption.IGNORE_CASE)

    /**
     * Amount in EGP from a Taptap Send "transfer delivered" notification
     * ("… has received your transfer of EGP 7,350.00."). Null for any other notification.
     */
    fun taptapAmount(raw: String): BigDecimal? {
        val text = normalize(raw)
        if (!TAPTAP_DONE.containsMatchIn(text)) return null
        val m = TAPTAP_AMOUNT.find(text) ?: return null
        val v = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim('.').toBigDecimalOrNull() ?: return null
        return v.takeIf { it.signum() > 0 }
    }

    /** 0.1% of the amount, at least 0.50 and at most 20.00, rounded to 2 decimals. */
    fun instaPayFee(amount: BigDecimal): BigDecimal =
        amount.multiply(FEE_RATE).max(MIN_FEE).min(MAX_FEE).setScale(2, RoundingMode.HALF_UP)

    /** Parses typed input the same way as SMS numbers (Arabic digits, commas). */
    fun parseNumber(input: String): BigDecimal? =
        normalize(input.trim()).replace(",", "").replace(" ", "").toBigDecimalOrNull()

    private fun number(regex: Regex, text: String): BigDecimal? =
        regex.find(text)?.groupValues?.get(1)?.trim('.')?.toBigDecimalOrNull()

    /** Shop or service name ("Uber Cai", "Mobile Recharge"), never a person or account. */
    private fun merchant(regex: Regex, text: String): String? =
        regex.find(text)?.groupValues?.get(1)?.trim()?.take(40)?.takeIf { it.isNotEmpty() }
}
