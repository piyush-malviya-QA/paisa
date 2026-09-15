package dev.piyush.paisa

import dev.piyush.paisa.data.*
import org.junit.Assert.*
import org.junit.Test

/**
 * The registry that turns "what the bank called it" into a colour. These lock down
 * the two ways it can go wrong: missing a brand the parser really does produce, and
 * matching one it should not.
 */
class BrandsTest {

    private fun sub(payee: String, name: String? = null) = Subscription(
        id = 1, txnId = 1, payee = payee, name = name, amount = 499.0,
        intervalMonths = 1, startTs = 0, createdTs = 0
    )

    @Test
    fun aBrandIsFoundFromTheSlugTheParserActuallyProduces() {
        // PayeeTest already pins this slug from a real mandate message, so an
        // exact-only lookup would miss the most common case there is.
        assertEquals("netflix", Brands.of("netflixsubscription")?.id)
    }

    @Test
    fun aGatewayWrappedStringStillFindsItsBrand() {
        assertEquals("swiggy", Brands.match("PAYTM*SWIGGY 8842119")?.id)
    }

    @Test
    fun whatTheUserTypedBeatsWhatTheBankSaid() {
        val s = sub(payee = "RAZORPAY*ACME 9910", name = "Netflix")
        assertEquals("netflix", Brands.of(s)?.id)
    }

    @Test
    fun theBankWordingIsUsedWhenNothingWasTyped() {
        assertEquals("spotify", Brands.of(sub(payee = "SPOTIFY INDIA"))?.id)
    }

    @Test
    fun anUnknownPayeeHasNoBrand() {
        assertNull(Brands.match("Shyam General Store"))
        assertNull(Brands.of(sub(payee = "Shyam General Store")))
    }

    @Test
    fun aBlankOrNullLookupIsNotAMatch() {
        assertNull(Brands.of(null))
        assertNull(Brands.of(""))
        assertNull(Brands.match(null))
    }

    @Test
    fun everyBrandKeyIsUniqueAcrossTheRegistry() {
        val dupes = Brands.allKeys.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue("keys claimed by more than one brand: ${dupes.keys}", dupes.isEmpty())
    }

    @Test
    fun shortBrandKeysDoNotMatchBySubstring() {
        // "jio" is three letters. If it matched inside other words, every payee
        // containing those letters would come out blue.
        assertNull(Brands.of("rajiogarwal"))
        // But the exact slug still resolves.
        assertEquals("jio", Brands.of("jio")?.id)
    }

    @Test
    fun aLongerKeyWinsOverAShorterOneItContains() {
        // "jiohotstar" must not be decided by "jiocinema" or any other jio entry.
        assertEquals("hotstar", Brands.of("jiohotstar")?.id)
    }

    @Test
    fun everyBrandCarriesAnOpaqueColour() {
        val transparent = Brands.all.filter { (it.argb ushr 24) != 0xFFL }
        assertTrue("brands with a non-opaque colour: ${transparent.map { it.id }}", transparent.isEmpty())
    }
}
