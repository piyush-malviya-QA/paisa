package dev.piyush.paisa.data

import java.util.Locale

/**
 * Foreign-currency transactions.
 *
 * [Txn.amount] is always the rupee figure: it is what every balance, spend total,
 * budget and insight sums. A charge made in another currency keeps the number the
 * bank printed in [Txn.originalAmount], and the rate that turned it into rupees in
 * [Txn.fxRate]. Repo.convertForeign does that on its own as each one arrives; until
 * it can (offline), [Txn.amount] still holds the printed foreign number -
 * [isUnconverted] is how the screen tells.
 *
 * Pure on purpose: no Android, no Room, so every case is cheap to test.
 */
object Fx {

    const val INR = "INR"

    data class Currency(val code: String, val symbol: String, val name: String)

    /**
     * What the picker offers. Every foreign code here is one the rate source
     * publishes a rupee rate for; AED is left out because it does not.
     */
    val supported: List<Currency> = listOf(
        Currency(INR, "₹", "Indian rupee"),
        Currency("USD", "$", "US dollar"),
        Currency("EUR", "€", "Euro"),
        Currency("GBP", "£", "British pound"),
        Currency("SGD", "S$", "Singapore dollar"),
        Currency("AUD", "A$", "Australian dollar"),
        Currency("CAD", "C$", "Canadian dollar"),
        Currency("CHF", "CHF ", "Swiss franc"),
        Currency("JPY", "¥", "Japanese yen"),
        Currency("HKD", "HK$", "Hong Kong dollar"),
        Currency("THB", "฿", "Thai baht"),
        Currency("MYR", "RM", "Malaysian ringgit"),
        Currency("NZD", "NZ$", "New Zealand dollar"),
    )

    /** The mark to print before an amount. An unknown code prints as itself. */
    fun symbol(code: String): String =
        supported.firstOrNull { it.code == code }?.symbol ?: "$code "

    /** An amount with its currency mark, the way [dev.piyush.paisa.ui.money] prints rupees. */
    fun format(code: String, v: Double?): String {
        if (v == null) return "--"
        val s = String.format(Locale.ENGLISH, "%,.2f", kotlin.math.abs(v))
        return (if (v < 0) "-" else "") + symbol(code) + s
    }

    /** A foreign charge still being counted at its printed number, as if it were rupees. */
    fun isUnconverted(t: Txn): Boolean = t.currency != INR && t.fxRate == null

    /** The number the bank printed, in [Txn.currency]. */
    fun printed(t: Txn): Double? = t.originalAmount ?: t.amount

    /**
     * Restates [t] in [code] at [rate] rupees per unit.
     *
     * Always starts from the printed figure, never from the current rupee value, so
     * switching USD to EUR and back cannot compound one conversion on another.
     * Back to INR puts the printed figure back and forgets the conversion.
     */
    fun convert(t: Txn, code: String, rate: Double?): Txn {
        val printed = printed(t)
        if (code == INR) {
            return t.copy(currency = INR, amount = printed, originalAmount = null, fxRate = null)
        }
        require(rate != null && rate > 0) { "a foreign currency needs a positive rate" }
        return t.copy(
            currency = code,
            amount = printed?.let { Balance.round2(it * rate) },
            originalAmount = printed,
            fxRate = rate
        )
    }

    /**
     * How far a card's own figure may sit from the market rate and still be trusted.
     * A bank bills a little above the reference rate - a forex markup of a few
     * percent plus tax on it - so the band leans high. Outside it, something else
     * moved the limit between the two messages (a payment, a missed SMS), and the
     * drop is not this charge.
     */
    private const val CARD_BAND_LOW = 0.95
    private const val CARD_BAND_HIGH = 1.12

    /**
     * The rate an automatic conversion uses, or null to leave the row for later.
     *
     * The card's own limit drop wins when there is one and it agrees with the
     * market: it is what the bank actually billed. Otherwise the market rate. With
     * no market rate there is nothing to check the card's figure against, so the
     * row waits for the next pass rather than trusting an unverified difference.
     */
    fun autoRate(printed: Double, billedByCard: Double?, market: Double?): Double? {
        if (market == null || market <= 0 || printed <= 0) return null
        if (billedByCard != null) {
            val implied = billedByCard / printed
            if (implied / market in CARD_BAND_LOW..CARD_BAND_HIGH) return implied
        }
        return market
    }

    /**
     * What a card charge cost in rupees, read off the card's own messages.
     *
     * A card SMS states the available limit in rupees even when the purchase was in
     * dollars. If the card's previous message stated one too, the drop between the
     * two is exactly what the bank billed - its forex markup included. Null when
     * either side is missing or the limit did not drop, since then something else
     * moved it and the difference means nothing.
     */
    fun chargedFromLimit(previousAvailable: Double?, availableNow: Double?): Double? {
        if (previousAvailable == null || availableNow == null) return null
        val drop = Balance.round2(previousAvailable - availableNow)
        return drop.takeIf { it > 0 }
    }
}
