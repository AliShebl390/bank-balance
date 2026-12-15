package com.alish.bankbalance

/**
 * Builds shareable samples of bank messages the app doesn't understand yet, with account,
 * card and reference numbers and people's names hidden. Amounts, dates and wording stay,
 * since those are what's needed to teach the parser a new message type.
 */
object Samples {
    data class Sample(val text: String, val count: Int)

    private val NUMBER_AFTER_RAQM = Regex("""رقم(\s*(مرجعي|الحساب|البطاقة|الكارت))?\s*[X*xX\d]+""")
    private val MASKED_DIGITS = Regex("""[X*x]+\d+""")
    private val LONG_DIGITS = Regex("""(?<![\d.])\d{6,}(?![\d.])""")
    private val NAME = Regex("""(من|إلى|الى|لـ)\s+([^\d\n]+?)\s+(?=رقم)""")
    private val ANY_NUMBER = Regex("""\d+([.,/:-]\d+)*""")

    fun mask(raw: String): String {
        var t = SmsParser.normalize(raw)
        t = NAME.replace(t) { m ->
            val who = m.groupValues[2]
            if ("بطاقة" in who || "حساب" in who) m.value else "${m.groupValues[1]} NAME "
        }
        t = NUMBER_AFTER_RAQM.replace(t) { m ->
            val label = m.groupValues[1]
            "رقم$label XXXX"
        }
        t = MASKED_DIGITS.replace(t, "XXXX")
        t = LONG_DIGITS.replace(t, "XXXX")
        return t.trim()
    }

    /** Groups masked messages by their wording (numbers ignored), newest sample of each kind. */
    fun group(maskedNewestFirst: List<String>, limit: Int = 20): List<Sample> {
        val groups = LinkedHashMap<String, MutableList<String>>()
        for (m in maskedNewestFirst) {
            val key = ANY_NUMBER.replace(m, "#").split(Regex("\\s+")).take(6).joinToString(" ")
            groups.getOrPut(key) { mutableListOf() } += m
        }
        return groups.values.map { Sample(it.first(), it.size) }.take(limit)
    }
}
