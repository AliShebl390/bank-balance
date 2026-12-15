package com.alish.bankbalance

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Money {
    private const val LTR = "‎" // keeps a minus sign on the left inside Arabic text

    private fun format(pattern: String, v: BigDecimal): String {
        val f = DecimalFormat(pattern, DecimalFormatSymbols(Locale.US))
        f.roundingMode = RoundingMode.HALF_UP
        return LTR + f.format(v)
    }

    /** 23339.37 -> "23,339.37" */
    fun full(v: BigDecimal): String = format("#,##0.00", v)

    /** 40000 -> "40,000", 40000.5 -> "40,000.5" */
    fun short(v: BigDecimal): String = format("#,##0.##", v)

    fun time(millis: Long): String = SimpleDateFormat("dd/MM  HH:mm", Locale.US).format(Date(millis))
}
