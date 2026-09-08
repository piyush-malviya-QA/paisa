package dev.piyush.paisa.data

/**
 * Prepares text for a file that is about to leave the app.
 *
 * The diagnostics file exists so a parsing mistake can be looked at instead of
 * guessed at. The parser only ever cares about the shape of a message: where the
 * amount sits, how the account is written, which words surround them. It never
 * cares about the values themselves.
 *
 * So the values go. Every digit becomes a 9, which keeps the shape intact while
 * removing the balance, the amount and the card number. Account ids become short
 * labels that mean something inside one file and nothing outside it.
 *
 * A redacted line still reproduces the bug. It just no longer says whose money
 * it was.
 */
class Redact(accountIds: List<String> = emptyList()) {

    private val labels = LinkedHashMap<String, String>()

    init {
        // Longest first, so "HDFC:1111:BANK" is replaced before a shorter id that
        // happens to be a prefix of it.
        accountIds.distinct().sortedByDescending { it.length }.forEach { label(it) }
    }

    /** A name for an account that is stable in this file and useless outside it. */
    fun label(id: String): String = labels.getOrPut(id) {
        val parts = id.split(":")
        val bank = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: "bank"
        val type = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: "acct"
        // The suffix is letters, not a number, because digits get masked below.
        "$bank-$type-${letters(labels.size)}"
    }

    /** Swaps known account ids for their labels, then takes out every digit. */
    fun clean(text: String): String {
        var out = text
        for ((id, name) in labels) out = out.replace(id, name)
        return maskDigits(out)
    }

    companion object {

        /** Replaces every digit with a 9, leaving the length and the punctuation. */
        fun maskDigits(text: String): String {
            val out = StringBuilder(text.length)
            for (c in text) out.append(if (c in '0'..'9') '9' else c)
            return out.toString()
        }

        /** 0 becomes "a", 25 becomes "z", 26 becomes "aa". */
        internal fun letters(index: Int): String {
            var n = index
            val out = StringBuilder()
            do {
                out.append('a' + (n % 26))
                n = n / 26 - 1
            } while (n >= 0)
            return out.reverse().toString()
        }
    }
}
