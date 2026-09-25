package dev.piyush.paisa.data

import java.util.Locale

/**
 * The colour a known service is recognised by.
 *
 * Paisa ships no logo images and fetches none. The app's only network access is
 * UpdateChecker.kt's version check and FxRates.kt's on-request exchange rate —
 * nothing else, including this brand list, ever calls out. Fetching logos from a CDN would hand whoever served them
 * the list of services this user pays for — the opposite of what an app that
 * reads bank messages should do. A brand-coloured tile with the first letter of
 * the name carries almost all of the same recognition at a glance, costs nothing
 * to ship, and borrows no one's trademark.
 *
 * Nothing here touches Android or Compose, so it can be tested on a plain JVM.
 * [argb] is read by the UI layer and turned into a Color there.
 */
data class Brand(val id: String, val label: String, val argb: Long, val keys: Set<String>)

object Brands {

    /**
     * Below this length a key is too short to match inside another word: "vi"
     * would hit "Vodafone" and "Service" alike, and "act" hits "Contact".
     * Short keys must match exactly.
     */
    private const val MIN_CONTAINS = 4

    private val ALL: List<Brand> = listOf(
        // Streaming
        Brand("netflix", "Netflix", 0xFFE50914, setOf("netflix")),
        Brand("prime", "Prime Video", 0xFF00A8E1, setOf("amazonprime", "primevideo")),
        Brand("hotstar", "Hotstar", 0xFF1F80E0, setOf("hotstar", "disneyhotstar", "jiohotstar")),
        Brand("sonyliv", "SonyLIV", 0xFF0B1F3A, setOf("sonyliv")),
        Brand("zee5", "ZEE5", 0xFF8230C6, setOf("zee5")),
        Brand("jiocinema", "JioCinema", 0xFFE4002B, setOf("jiocinema")),

        // Music and audio
        Brand("spotify", "Spotify", 0xFF1DB954, setOf("spotify")),
        Brand("youtube", "YouTube", 0xFFFF0000, setOf("youtube", "youtubepremium", "googleyoutube")),
        Brand("apple", "Apple", 0xFF555555, setOf("apple", "applemusic", "itunes", "icloud")),
        Brand("jiosaavn", "JioSaavn", 0xFF2BC5B4, setOf("jiosaavn", "saavn")),
        Brand("wynk", "Wynk", 0xFFE4002B, setOf("wynk", "wynkmusic")),
        Brand("audible", "Audible", 0xFFF8991C, setOf("audible")),

        // Food and grocery
        Brand("swiggy", "Swiggy", 0xFFFC8019, setOf("swiggy", "swiggyone", "swiggyinstamart")),
        Brand("zomato", "Zomato", 0xFFE23744, setOf("zomato", "zomatogold", "district")),
        Brand("blinkit", "Blinkit", 0xFFF8CB46, setOf("blinkit", "grofers")),
        Brand("zepto", "Zepto", 0xFF5B1DB0, setOf("zepto")),
        Brand("bigbasket", "BigBasket", 0xFF84C225, setOf("bigbasket", "bbdaily")),

        // Telecom and internet
        Brand("jio", "Jio", 0xFF0A2885, setOf("jio", "reliancejio")),
        Brand("airtel", "Airtel", 0xFFE40000, setOf("airtel", "bhartiairtel")),
        Brand("vi", "Vi", 0xFFE60000, setOf("vodafone", "vodafoneidea")),
        Brand("bsnl", "BSNL", 0xFF004A8F, setOf("bsnl")),
        Brand("tataplay", "Tata Play", 0xFF00539F, setOf("tataplay", "tatasky")),

        // Cloud and tools
        Brand("googleone", "Google One", 0xFF4285F4, setOf("googleone", "google", "googlestorage")),
        Brand("microsoft", "Microsoft", 0xFF0078D4, setOf("microsoft", "microsoft365", "office365")),
        Brand("adobe", "Adobe", 0xFFFF0000, setOf("adobe", "adobecreativecloud")),
        Brand("canva", "Canva", 0xFF00C4CC, setOf("canva")),
        Brand("notion", "Notion", 0xFF000000, setOf("notion")),
        Brand("openai", "OpenAI", 0xFF10A37F, setOf("openai", "chatgpt")),
        Brand("linkedin", "LinkedIn", 0xFF0A66C2, setOf("linkedin")),

        // Fitness and learning
        Brand("cultfit", "Cult.fit", 0xFFFF3278, setOf("cultfit", "curefit", "cure")),
        Brand("unacademy", "Unacademy", 0xFF08BD80, setOf("unacademy")),
        Brand("coursera", "Coursera", 0xFF0056D2, setOf("coursera")),

        // Money and mandates. Indian recurring debits are mostly NACH mandates —
        // insurance premiums and SIPs, not streaming.
        Brand("lic", "LIC", 0xFF00539F, setOf("licofindia", "lifeinsurancecorp")),
        Brand("sbilife", "SBI Life", 0xFF5C2D91, setOf("sbilife")),
        Brand("hdfclife", "HDFC Life", 0xFF004C8F, setOf("hdfclife")),
        Brand("groww", "Groww", 0xFF00D09C, setOf("groww")),
        Brand("zerodha", "Zerodha", 0xFF387ED1, setOf("zerodha", "zerodhabroking")),
        Brand("cred", "CRED", 0xFF1A1A1A, setOf("cred", "credclub"))
    )

    private val byKey: Map<String, Brand> =
        ALL.flatMap { b -> b.keys.map { it to b } }.toMap()

    /**
     * Longest key first, so "jiohotstar" is decided before "jio" gets a chance at
     * it. Without the ordering the answer would depend on map iteration order.
     */
    private val containable: List<Pair<String, Brand>> =
        byKey.entries
            .filter { it.key.length >= MIN_CONTAINS }
            .sortedByDescending { it.key.length }
            .map { it.key to it.value }

    /** Every key in the registry, for the test that guards against duplicates. */
    internal val allKeys: List<String> = ALL.flatMap { it.keys }

    internal val all: List<Brand> = ALL

    /**
     * The brand for a [Payees] slug.
     *
     * Exact match first, then containment — the parser really does produce slugs
     * like "netflixsubscription" from a mandate message, so an exact-only lookup
     * would miss the most common real case.
     */
    fun of(key: String?): Brand? {
        val k = key?.lowercase(Locale.ENGLISH)?.ifBlank { null } ?: return null
        byKey[k]?.let { return it }
        return containable.firstOrNull { (needle, _) -> k.contains(needle) }?.second
    }

    /** The brand for anything a bank or a person wrote, cleaned through [Payees] first. */
    fun match(raw: String?): Brand? {
        val cleaned = Payees.canonical(raw)?.key
        return of(cleaned) ?: of(raw?.lowercase(Locale.ENGLISH)?.filter { it.isLetterOrDigit() })
    }

    /** What the user typed wins; the bank's snapshot is the fallback. */
    fun of(s: Subscription): Brand? =
        match(s.name?.trim()?.ifBlank { null }) ?: match(s.payee)
}
