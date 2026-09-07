package dev.piyush.paisa.data

/**
 * Balance engine.
 *
 * One rule for every account:  balance = anchor + every transaction after the anchor.
 *
 * A bank anchor is a balance the bank stated in an SMS, or one the user typed.
 * A card anchor is (credit limit - available limit), which the card SMS states.
 * When no anchor exists the account reports NEEDS_BALANCE and the app asks the user.
 */

enum class BalStatus { CONFIRMED, ESTIMATED, NEEDS_BALANCE }

data class Drift(val ts: Long, val amount: Double)

data class Snapshot(
    val accountId: String,
    val balance: Double?,
    val status: BalStatus,
    val anchorTs: Long?,
    val txnCount: Int,
    val spentThisPeriod: Double,
    val drifts: List<Drift>,
    val availableLimit: Double?
)

object Balance {

    private fun sign(type: String, kind: String): Int = when (type) {
        TYPE_CARD -> when (kind) {
            "CARD_SPEND" -> +1
            "CARD_PAYMENT", "CARD_REFUND" -> -1
            else -> 0
        }
        else -> when (kind) {
            "DEBIT" -> -1
            "CREDIT" -> +1
            else -> 0
        }
    }

    /** [txns] must be sorted by ts ascending and already filtered to this account. */
    fun compute(acc: Account, txns: List<Txn>, manual: ManualAnchor?): Snapshot {
        var running: Double? = null
        var anchorTs: Long? = null
        val drifts = mutableListOf<Drift>()
        var spent = 0.0
        var counted = 0

        // A manual anchor set before any transaction seeds the running balance.
        if (manual != null) {
            running = manual.balance
            anchorTs = manual.ts
        }

        for (t in txns) {
            if (manual != null && t.ts < manual.ts) continue

            val s = sign(acc.type, t.kind)
            if (s != 0 && t.amount != null) {
                counted++
                if (running != null) running += s * t.amount
                if (s > 0 && acc.type == TYPE_CARD) spent += t.amount
                if (s < 0 && acc.type != TYPE_CARD) spent += t.amount
            }

            // Does this message state an authoritative balance?
            val stated: Double? = when (acc.type) {
                TYPE_CARD -> if (t.availableLimit != null && acc.creditLimit != null)
                    acc.creditLimit - t.availableLimit else null
                else -> t.statedBalance
            }
            if (stated != null) {
                if (running != null && kotlin.math.abs(running - stated) > 1.0) {
                    drifts.add(Drift(t.ts, round2(stated - running)))
                }
                running = stated
                anchorTs = t.ts
            }
        }

        val lastAvl = txns.lastOrNull { it.availableLimit != null }?.availableLimit
        val lastTs = txns.lastOrNull()?.ts

        val status = when {
            running == null -> BalStatus.NEEDS_BALANCE
            anchorTs != null && lastTs != null && anchorTs >= lastTs -> BalStatus.CONFIRMED
            else -> BalStatus.ESTIMATED
        }

        return Snapshot(
            accountId = acc.id,
            balance = running?.let { round2(it) },
            status = status,
            anchorTs = anchorTs,
            txnCount = counted,
            spentThisPeriod = round2(spent),
            drifts = drifts,
            availableLimit = lastAvl
        )
    }

    fun round2(v: Double): Double = kotlin.math.round(v * 100) / 100.0
}
