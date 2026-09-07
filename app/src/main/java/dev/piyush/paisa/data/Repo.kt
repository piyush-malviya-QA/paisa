package dev.piyush.paisa.data

import android.content.Context
import android.net.Uri
import dev.piyush.paisa.parse.AcctType
import dev.piyush.paisa.parse.Kind
import dev.piyush.paisa.parse.Parsed
import dev.piyush.paisa.parse.Parser

const val KEY_CUTOFF = "cutoffTs"

/** How long after asking a bank we still treat an incoming SMS as the answer. */
const val REPLY_WINDOW_MS = 30 * 60 * 1000L
private val LAST4 = Regex("""[*xX#]{2,}\s*(\d{4,})""")

class Repo(private val ctx: Context, val dao: PaisaDao) {

    data class Discovery(val read: Int, val accounts: Int, val cutoff: Long)

    fun accountIdOf(p: Parsed): String? {
        val l4 = p.last4 ?: return null
        return "${p.bank}:$l4"
    }

    private fun typeOf(p: Parsed): String = when (p.acctType) {
        AcctType.CARD -> TYPE_CARD
        AcctType.FASTAG -> TYPE_FASTAG
        else -> TYPE_BANK
    }

    private fun defaultName(bank: String, last4: String, type: String) = when (type) {
        TYPE_CARD -> "$bank Card $last4"
        TYPE_FASTAG -> "$bank FASTag"
        else -> "$bank $last4"
    }

    fun smsKey(sender: String, ts: Long, body: String): String =
        "$sender|$ts|${body.hashCode()}"

    suspend fun cutoff(): Long = dao.setting(KEY_CUTOFF)?.toLongOrNull() ?: 0L

    // ------------------------------------------------------------------ discovery
    /**
     * Reads the whole inbox ONCE, but only to learn which accounts and cards exist.
     * No old transaction is stored. The newest message seen becomes the cutoff, so
     * tracking starts from now and old history never pollutes the balances.
     */
    suspend fun discoverAccounts(): Discovery {
        var read = 0
        var newest = 0L
        val known = dao.accountsNow().map { it.id }.toHashSet()
        val added = HashSet<String>()

        val cursor = ctx.contentResolver.query(
            Uri.parse("content://sms/inbox"),
            arrayOf("address", "date", "body"), null, null, "date ASC"
        ) ?: return Discovery(0, 0, 0L)

        cursor.use { c ->
            val iAddr = c.getColumnIndexOrThrow("address")
            val iDate = c.getColumnIndexOrThrow("date")
            val iBody = c.getColumnIndexOrThrow("body")
            while (c.moveToNext()) {
                read++
                val sender = c.getString(iAddr) ?: continue
                val ts = c.getLong(iDate)
                val body = c.getString(iBody) ?: continue
                if (ts > newest) newest = ts
                val p = Parser.parse(sender, body) ?: continue
                val accId = accountIdOf(p) ?: continue
                if (accId in known) continue
                val type = typeOf(p)
                dao.addAccount(
                    Account(
                        id = accId, bank = p.bank, last4 = p.last4!!, type = type,
                        name = defaultName(p.bank, p.last4, type), fromCard = p.viaCard
                    )
                )
                known.add(accId); added.add(accId)
                seedCommandsFor(p.bank)
            }
        }
        autoLinkCards()
        val cut = if (newest > 0) newest else System.currentTimeMillis()
        dao.putSetting(Setting(KEY_CUTOFF, cut.toString()))
        return Discovery(read, added.size, cut)
    }

    /**
     * A debit card has its own number, so it looks like a new account. The money
     * really leaves the bank account behind it. If the bank has exactly one real
     * account, link the card to it. The user can change this in Setup.
     */
    suspend fun autoLinkCards() {
        val all = dao.accountsNow()
        val counts = dao.txnCounts().associate { it.id to it.n }
        for (card in all.filter { it.fromCard && it.linkedTo == null && it.type == TYPE_BANK }) {
            val target = all
                .filter { it.bank == card.bank && !it.fromCard && it.type == TYPE_BANK && it.id != card.id }
                .maxByOrNull { counts[it.id] ?: 0 } ?: continue
            dao.updateAccount(card.copy(linkedTo = target.id))
        }
    }

    // ------------------------------------------------------------------ live SMS
    /**
     * Handles one incoming message.
     * Returns 0 ignored, 1 stored, 2 stored but needs review, 3 recorded as a balance.
     *
     * Every message from a bank is written to the log with what happened to it, so a
     * message that does not parse can be looked at instead of guessed at.
     */
    suspend fun ingest(sender: String, ts: Long, body: String): Int {
        val bank = Parser.bankOf(sender) ?: return 0
        var outcome: String
        var result = 0
        try {
            val r = classify(bank, sender, ts, body)
            result = r.first
            outcome = r.second
        } catch (e: Exception) {
            outcome = "error: ${e.message}"
        }
        dao.addLog(RawLog(ts = ts, sender = sender, body = body, outcome = outcome))
        dao.trimLog()
        return result
    }

    private suspend fun classify(bank: String, sender: String, ts: Long, body: String): Pair<Int, String> {
        // 1. Is this the answer to a balance enquiry we sent?
        val req = dao.openRequest(bank, ts - REPLY_WINDOW_MS)
        if (req != null) {
            val bal = Parser.balanceFromReply(body)
            if (bal != null) {
                // If the reply names an account, trust that over the one we asked for.
                val named = LAST4.find(body)?.groupValues?.get(1)?.takeLast(4)
                val target = named
                    ?.let { n -> dao.accountsNow().firstOrNull { it.bank == bank && it.last4 == n } }
                    ?.id ?: req.accountId
                dao.addAnchor(ManualAnchor(accountId = target, ts = ts, balance = bal))
                dao.markAnswered(req.id)
                return 3 to "balance $bal saved to $target"
            }
            return 0 to "waiting for a balance from $bank, but this message has none"
        }

        // 2. Only messages newer than the cutoff become transactions.
        if (ts < cutoff()) return 0 to "older than the cutoff, not counted"

        val p = Parser.parse(sender, body)
            ?: return 0 to "not a transaction (promotion, OTP or notice)"
        val accId = accountIdOf(p)
        val known = HashSet(dao.accountsNow().map { it.id })

        if (accId != null && accId !in known) {
            val type = typeOf(p)
            dao.addAccount(
                Account(
                    id = accId, bank = p.bank, last4 = p.last4!!, type = type,
                    name = defaultName(p.bank, p.last4, type), fromCard = p.viaCard
                )
            )
            seedCommandsFor(p.bank)
            autoLinkCards()
        }

        val needsReview = p.kind == Kind.UNKNOWN || p.confidence < 0.6 || accId == null
        val stored = dao.addTxn(
            Txn(
                smsKey = smsKey(sender, ts, body), accountId = accId, ts = ts,
                kind = p.kind.name, amount = p.amount, party = p.party, ruleId = p.ruleId,
                statedBalance = p.statedBalance, availableLimit = p.availableLimit,
                currency = p.currency, confidence = p.confidence, needsReview = needsReview,
                sender = sender, body = body
            )
        )
        if (stored == -1L) return 0 to "already recorded"
        val what = "${p.kind} ${p.amount ?: ""} ${accId ?: "no account"} by ${p.ruleId ?: "no rule"}"
        return if (needsReview) 2 to "needs review: $what" else 1 to "saved: $what"
    }

    // ------------------------------------------------------------------ balance enquiry
    /**
     * Default balance enquiry codes. Public sources disagree on some of these and
     * banks change them, so every field is editable in Setup. Nothing is sent
     * without the user tapping a button.
     */
    private fun defaultsFor(bank: String): BankCommand? = when (bank) {
        // HDFC moved SMS banking to 7308080808. The old 5676712 now replies
        // "This transaction is currently unavailable".
        "HDFC" -> BankCommand("HDFC", "7308080808", "bal", "18002703333")
        "KOTAK" -> BankCommand("KOTAK", "9971056767", "BAL", "18002740110")
        "SBI" -> BankCommand("SBI", "09223766666", "BAL", "09223766666")
        "ICICI" -> BankCommand("ICICI", "9215676766", "IBAL", "9594612612")
        "UCO" -> BankCommand("UCO", "56161", "UCOBAL", "09278792787")
        "AXIS" -> BankCommand("AXIS", "56161600", "BAL", "18004195959")
        else -> null
    }

    /** Overwrites saved codes with the current defaults. Used by "Reset codes". */
    suspend fun resetCommands() {
        for (b in dao.accountsNow().map { it.bank }.distinct()) {
            val d = defaultsFor(b) ?: continue
            if (dao.bankCommand(b) == null) dao.seedCommand(d) else dao.updateCommand(d)
        }
    }

    suspend fun seedCommandsFor(bank: String) {
        defaultsFor(bank)?.let { dao.seedCommand(it) }
    }

    suspend fun seedAllCommands() {
        for (b in dao.accountsNow().map { it.bank }.distinct()) seedCommandsFor(b)
    }

    /** Opens a request row so the bank's reply can be matched back to this account. */
    suspend fun openBalanceRequest(account: Account): Long =
        dao.addRequest(BalanceRequest(bank = account.bank, accountId = account.id,
            ts = System.currentTimeMillis()))
}
