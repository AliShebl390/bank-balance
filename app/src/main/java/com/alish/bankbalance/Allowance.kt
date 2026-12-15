package com.alish.bankbalance

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How much can be spent per day until the next salary. */
object Allowance {
    data class Result(val daysLeft: Int, val perDay: BigDecimal)

    /** [salaryDay] 1-31 (0 = off). Salary on the 31st in a 30-day month counts as the 30th. */
    fun compute(available: BigDecimal, salaryDay: Int, today: LocalDate = LocalDate.now()): Result? {
        if (salaryDay !in 1..31) return null
        fun payday(month: LocalDate) = month.withDayOfMonth(minOf(salaryDay, month.lengthOfMonth()))
        var next = payday(today)
        if (!next.isAfter(today)) next = payday(today.plusMonths(1).withDayOfMonth(1))
        val days = ChronoUnit.DAYS.between(today, next).toInt().coerceAtLeast(1)
        val perDay = if (available.signum() <= 0) BigDecimal.ZERO
        else available.divide(BigDecimal(days), 2, RoundingMode.DOWN)
        return Result(days, perDay)
    }
}
