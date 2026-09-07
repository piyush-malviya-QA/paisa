package dev.piyush.paisa.data

/** One visible account together with the balance computed for it. */
data class AccountRow(val account: Account, val snap: Snapshot)

/**
 * The account rollup: which accounts are visible, what each one holds, and the
 * totals across them.
 *
 * This lives in the data layer, not in the ViewModel, because the home screen
 * widget needs exactly the same numbers as the app and there must be only one
 * answer to "how much is in my bank accounts".
 */
data class Portfolio(
    val banks: List<AccountRow> = emptyList(),
    val cards: List<AccountRow> = emptyList(),
    val wallets: List<AccountRow> = emptyList(),
    val totalInBanks: Double = 0.0,
    val anyBankUnknown: Boolean = false,
    val totalCardOutstanding: Double = 0.0
) {
    companion object {

        /**
         * [txns] must be every non-excluded transaction, sorted by ts ascending.
         * A debit card folds into the bank account it belongs to, so its spending
         * counts against the parent balance and it never shows as its own row.
         */
        fun compute(
            accounts: List<Account>,
            txns: List<Txn>,
            anchors: List<ManualAnchor>
        ): Portfolio {
            val effective = accounts.associate { it.id to (it.linkedTo ?: it.id) }
            val grouped = HashMap<String, MutableList<Txn>>()
            for (t in txns) {
                if (t.needsReview) continue
                val id = t.accountId ?: continue
                val eff = effective[id] ?: id
                grouped.getOrPut(eff) { mutableListOf() }.add(t)
            }
            val lastAnchor = anchors.groupBy { it.accountId }
                .mapValues { e -> e.value.maxByOrNull { it.ts } }

            val visible = accounts.filter { !it.hidden && it.linkedTo == null }
            val rows = visible.map { a ->
                AccountRow(a, Balance.compute(a, grouped[a.id].orEmpty(), lastAnchor[a.id]))
            }

            val banks = rows.filter { it.account.type == TYPE_BANK }
            val cards = rows.filter { it.account.type == TYPE_CARD }

            return Portfolio(
                banks = banks,
                cards = cards,
                wallets = rows.filter { it.account.type == TYPE_FASTAG },
                totalInBanks = Balance.round2(banks.mapNotNull { it.snap.balance }.sum()),
                anyBankUnknown = banks.any { it.snap.balance == null },
                totalCardOutstanding = Balance.round2(cards.mapNotNull { it.snap.balance }.sum())
            )
        }
    }
}
