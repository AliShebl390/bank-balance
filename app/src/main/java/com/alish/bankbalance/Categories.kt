package com.alish.bankbalance

import java.math.BigDecimal

enum class Category(val label: String, val pickable: Boolean = true) {
    TRANSPORT("مواصلات"),
    FOOD("أكل ومطاعم"),
    GROCERY("سوبرماركت"),
    BILLS("فواتير وشحن"),
    FUN("اشتراكات وترفيه"),
    SHOPPING("تسوق"),
    HEALTH("صحة"),
    TRANSFERS("تحويلات", pickable = false),
    FEES("رسوم", pickable = false),
    OTHER("تانية"),
}

/**
 * Sorts shop names into categories with simple keyword rules. The user can move any shop
 * to another category; that choice wins and also applies to past months.
 */
object Categories {
    /** Keys used in monthly totals for money that has no shop name. */
    const val TRANSFER_KEY = "__transfer"
    const val FEE_KEY = "__fee"

    // Checked in this order: the first match wins.
    private val RULES: List<Pair<Category, List<String>>> = listOf(
        Category.GROCERY to listOf(
            "CARREFOUR", "SPINNEYS", "SEOUDI", "HYPER", "MARKET", "KAZYON", "KHEIR ZAMAN", "OSCAR",
            "GOURMET", "BREADFAST", "INSTASHOP", "RABBIT", "FATHALLA", "LULU",
        ),
        Category.TRANSPORT to listOf(
            "UBER", "CAREEM", "INDRIVE", "SWVL", "DIDI", "BOLT", "HALAN", "TAXI", "PETROL", "FUEL",
            "TOTALENERGIES", "WATANIA", "CHILLOUT", "MOBIL ", "SHELL", "PARKING", "TOLL",
        ),
        Category.FOOD to listOf(
            "TALABAT", "ELMENUS", "MRSOOL", "MCDONALD", "KFC", "PIZZA", "BURGER", "HARDEE", "CAFE",
            "COFFEE", "STARBUCKS", "CILANTRO", "COSTA", "RESTAURANT", "KOSHARY", "BUFFALO", "DOMINO",
            "PAPA JOHN", "SHAWARMA", "BAKERY", "KITCHEN", "GRILL", "SUSHI", "CHICKEN", "مطعم", "كافيه",
        ),
        Category.BILLS to listOf(
            "FAWRY", "VODAFONE", "ORANGE", "ETISALAT", "E&", "TE DATA", "TELECOM", "RECHARGE",
            "ELECTRIC", "NATGAS", "WATER", "BILL", "TOP-UP", "TOPUP", "MASARY", "MOMKEN",
        ),
        Category.FUN to listOf(
            "NETFLIX", "SPOTIFY", "SHAHID", "OSN", "WATCH IT", "WATCHIT", "ANGHAMI", "YOUTUBE", "GOOGLE",
            "APPLE", "PLAYSTATION", "STEAM", "XBOX", "CINEMA", "VOX", "DISNEY", "CHATGPT", "OPENAI",
            "CLAUDE", "ANTHROPIC",
        ),
        Category.HEALTH to listOf(
            "PHARMA", "EZABY", "SEIF", "ROSHDY", "HOSPITAL", "CLINIC", "LAB", "AL BORG", "VEZEETA",
            "صيدلية", "مستشفى",
        ),
        Category.SHOPPING to listOf(
            "AMAZON", "NOON", "JUMIA", "SHEIN", "H&M", "ZARA", "WAIKIKI", "DEFACTO", "IKEA", "B.TECH",
            "BTECH", "RAYA", "TRADELINE", "MALL", "STORE", "SHOP",
        ),
    )

    fun key(merchant: String): String = merchant.trim().uppercase()

    fun of(merchant: String, overrides: Map<String, Category>): Category {
        if (merchant == TRANSFER_KEY) return Category.TRANSFERS
        if (merchant == FEE_KEY) return Category.FEES
        if (merchant.isBlank()) return Category.OTHER
        val k = key(merchant)
        overrides[k]?.let { return it }
        return RULES.firstOrNull { (_, words) -> words.any { k.contains(it) } }?.first ?: Category.OTHER
    }

    data class Group(val category: Category, val total: BigDecimal, val merchants: List<Pair<String, BigDecimal>>)

    /** Spending per category for one month, biggest first. Refunds are already subtracted. */
    fun breakdown(t: MonthTotals, overrides: Map<String, Category>): List<Group> =
        t.merchants.entries
            .groupBy { of(it.key, overrides) }
            .map { (cat, items) ->
                Group(
                    cat,
                    items.fold(BigDecimal.ZERO) { s, e -> s.add(e.value) },
                    items.map { it.key to it.value }.sortedByDescending { it.second },
                )
            }
            .filter { it.total.signum() > 0 }
            .sortedByDescending { it.total }
}
