package com.alish.bankbalance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CategoriesTest {
    private fun bd(s: String) = BigDecimal(s)
    private val none = emptyMap<String, Category>()

    @Test fun rules() {
        assertEquals(Category.TRANSPORT, Categories.of("Uber Cai", none))
        assertEquals(Category.BILLS, Categories.of("Mobile Recharge", none))
        assertEquals(Category.BILLS, Categories.of("FAWRY*SHOP CAIRO C", none))
        assertEquals(Category.BILLS, Categories.of("InstaPay top-up", none))
        assertEquals(Category.FOOD, Categories.of("TALABAT EG", none))
        assertEquals(Category.GROCERY, Categories.of("Carrefour Maadi", none))
        assertEquals(Category.FUN, Categories.of("NETFLIX.COM", none))
        assertEquals(Category.HEALTH, Categories.of("EL EZABY PHARMACY", none))
        assertEquals(Category.OTHER, Categories.of("MERCHANT", none))
        assertEquals(Category.OTHER, Categories.of("", none))
        assertEquals(Category.TRANSFERS, Categories.of(Categories.TRANSFER_KEY, none))
    }

    @Test fun userChoiceWins() {
        val o = mapOf(Categories.key("merchant ") to Category.FOOD)
        assertEquals(Category.FOOD, Categories.of("MERCHANT", o))
        assertEquals(Category.FOOD, Categories.of("Merchant", o))
    }

    @Test fun breakdownPerCategory() {
        val dec = 1_797_000_000_000L
        var t = emptyMap<String, MonthTotals>()
        fun add(p: Parsed) { t = Totals.add(t, Ledger.entryFor(p, dec, null)) }
        add(Parsed.Card(bd("1000"), bd("150"), "Uber Cai"))
        add(Parsed.Card(bd("1000"), bd("50"), "CAREEM"))
        add(Parsed.PaymentOut(bd("14.29"), "Mobile Recharge"))
        add(Parsed.Card(bd("1000"), bd("399"), "FAWRY*SHOP"))
        add(Parsed.Refund(bd("399"), "FAWRY*SHOP"))
        add(Parsed.TransferOut(bd("300")))
        add(Parsed.TransferIn(bd("800")))

        val m = t.values.single()
        val groups = Categories.breakdown(m, emptyMap())
        val byCat = groups.associate { it.category to it.total }
        assertEquals(0, bd("300").compareTo(byCat[Category.TRANSFERS]))
        assertEquals(0, bd("200").compareTo(byCat[Category.TRANSPORT]))
        assertEquals(0, bd("14.29").compareTo(byCat[Category.BILLS]))
        assertEquals(0, bd("0.50").compareTo(byCat[Category.FEES]))
        assertEquals(Category.TRANSFERS, groups.first().category) // biggest first
        assertTrue(m.merchants["FAWRY*SHOP"] == null) // refund cancelled the purchase
        // Category totals add up to what was spent.
        assertEquals(0, m.spent.compareTo(groups.fold(BigDecimal.ZERO) { s, g -> s.add(g.total) }))

        // Moving a shop moves its money.
        val moved = Categories.breakdown(m, mapOf(Categories.key("Uber Cai") to Category.FUN)).associate { it.category to it.total }
        assertEquals(0, bd("150").compareTo(moved[Category.FUN]))
        assertEquals(0, bd("50").compareTo(moved[Category.TRANSPORT]))
    }
}
