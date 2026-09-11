package dev.piyush.paisa.data

import android.content.Context
import android.net.Uri
import dev.piyush.paisa.parse.AcctType
import dev.piyush.paisa.parse.Kind
import dev.piyush.paisa.parse.Parsed
import dev.piyush.paisa.parse.Parser

const val KEY_CUTOFF = "cutoffTs"

/**
 * Accounts the user deleted on purpose.
 *
 * An account id is only "$bank:$last4", and both discovery and every incoming
 * message create one on sight. Without this list a deleted account would come
 * back, under its default name, on the next SMS from that bank. Kept in the
 * settings table rather than a column on `accounts`, because the database falls
 * back to a destructive migration and a schema bump would wipe real user data.
 */
const val KEY_DELETED = "deletedAccounts"

/**
 * The id an account gets, whether the parser found it in a message or the user
 * typed it in. Both paths must agree or a manual account and its first real SMS
 * become two accounts.
 */
fun accountId(bank: String, last4: String): String = "$bank:$last4"

/** Serialising the deleted-account list into the one settings row that holds it. */
object DeletedAccounts {
    fun parse(raw: String?): Set<String> =
        raw?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()

    fun encode(ids: Set<String>): String = ids.sorted().joinToString("\n")
}

/**
 * How long after asking a bank we still treat an incoming SMS as the answer.
 *
 * Ten minutes, not thirty: a bank replies to a balance enquiry within seconds,
 * and a wide window is time in which an unrelated message from anything whose
 * sender string carries the bank's tag could be mistaken for the reply and
 * written in as a balance.
 */
const val REPLY_WINDOW_MS = 10 * 60 * 1000L
private val LAST4 = Regex("""[*xX#]{2,}\s*(\d{4,})""")

/** The raw message log keeps this many rows; it is trimmed once it runs this far past. */
private const val LOG_KEEP = 200
private const val LOG_SLACK = 50

class Repo(private val ctx: Context, val dao: PaisaDao) {

    data class Discovery(val read: Int, val accounts: Int, val cutoff: Long)

    fun accountIdOf(p: Parsed): String? {
        val l4 = p.last4 ?: return null
        return accountId(p.bank, l4)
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

    /**
     * The identity of one received message, used to make a re-scan idempotent.
     *
     * The body is hashed with SHA-256 rather than [String.hashCode], whose 32
     * bits collide often enough that two genuinely different messages from the
     * same sender in the same second could land on one key. The unique index on
     * this column drops the second one on conflict, so a collision there is a
     * transaction silently lost from the ledger.
     */
    fun smsKey(sender: String, ts: Long, body: String): String =
        "$sender|$ts|${sha256(body)}"

    private fun sha256(text: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
        return buildString(bytes.size * 2) {
            for (b in bytes) append("%02x".format(b))
        }
    }

    suspend fun cutoff(): Long = dao.setting(KEY_CUTOFF)?.toLongOrNull() ?: 0L

    // ------------------------------------------------------------------ add and delete
    suspend fun deletedIds(): Set<String> = DeletedAccounts.parse(dao.setting(KEY_DELETED))

    private suspend fun setDeletedIds(ids: Set<String>) =
        dao.putSetting(Setting(KEY_DELETED, DeletedAccounts.encode(ids)))

    /**
     * Adds an account the user typed in. It uses the same id as a discovered one,
     * so when a message from this account finally arrives it attaches here instead
     * of creating a duplicate. That is the point of adding one by hand: a card can
     * carry its credit limit before the first SMS ever lands.
     */
    suspend fun addAccountManually(
        bank: String, last4: String, type: String,
        name: String, creditLimit: Double? = null, linkedTo: String? = null
    ): Account {
        val b = bank.trim().uppercase()
        val l4 = if (type == TYPE_FASTAG) "FASTAG" else last4.trim().takeLast(4)
        val acc = Account(
            id = accountId(b, l4), bank = b, last4 = l4, type = type,
            name = name.trim().ifBlank { defaultName(b, l4, type) },
            creditLimit = if (type == TYPE_CARD) creditLimit else null,
            linkedTo = if (type == TYPE_BANK) linkedTo else null
        )
        dao.addAccount(acc)
        // Adding it back is how a delete is undone.
        setDeletedIds(deletedIds() - acc.id)
        seedCommandsFor(b)
        return acc
    }

    /**
     * Removes an account and everything recorded against it, then remembers the id
     * so no later message quietly recreates it.
     */
    suspend fun deleteAccount(a: Account) {
        dao.clearLinksTo(a.id)
        dao.deleteTxnsFor(a.id)
        dao.deleteAnchorsFor(a.id)
        dao.deleteAccount(a.id)
        setDeletedIds(deletedIds() + a.id)
    }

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
        val deleted = deletedIds()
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
                if (accId in known || accId in deleted) continue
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
     * Every message is written to the log with what happened to it, even one from a
     * sender we don't recognise as a bank, so nothing the app received is ever
     * invisible — only guessed at.
     */
    suspend fun ingest(sender: String, ts: Long, body: String): Int {
        val bank = Parser.bankOf(sender)
        var outcome: String
        var result = 0
        if (bank == null) {
            outcome = "unknown sender, not from a recognised bank"
        } else {
            try {
                val r = classify(bank, sender, ts, body)
                result = r.first
                outcome = r.second
            } catch (e: Exception) {
                outcome = "error: ${e.message}"
            }
        }
        dao.addLog(RawLog(ts = ts, sender = sender, body = body, outcome = outcome))
        // The log keeps the last 200 rows. Trimming is a NOT IN subquery over the
        // whole table, so it runs only once the log has grown a slack of 50 past
        // the cap rather than on every single message.
        if (dao.logCount() > LOG_KEEP + LOG_SLACK) dao.trimLog()
        // A stored transaction may have just pushed spend over a budget the
        // user set. Both the SMS receiver and manual entry land here, so this
        // is the one place that needs to check, rather than each caller. The
        // transaction itself is already safely stored at this point, so a
        // failure here (e.g. the notification manager) must never propagate
        // out and take down the caller's coroutine along with it.
        if (result == 1) {
            try {
                dev.piyush.paisa.notify.BudgetChecker.checkAndNotify(ctx, dao)
            } catch (e: Exception) {
                android.util.Log.w("PaisaRepo", "budget check failed", e)
            }
        }
        return result
    }

    private suspend fun classify(bank: String, sender: String, ts: Long, body: String): Pair<Int, String> {
        // 1. Is this the answer to a balance enquiry we sent?
        val req = dao.openRequest(bank, ts - REPLY_WINDOW_MS)
        if (req != null) {
            val bal = Parser.balanceFromReply(body)
            if (bal != null) {
                // If the reply names an account, it has to be one of ours at this
                // bank. A last4 that matches nothing we hold means this is not the
                // reply we are waiting for, however much else looks right, so it
                // is not written in as a balance.
                val named = LAST4.find(body)?.groupValues?.get(1)?.takeLast(4)
                val namedAccount = named?.let { n ->
                    dao.accountsNow().firstOrNull { it.bank == bank && it.last4 == n }
                }
                if (named != null && namedAccount == null) {
                    return 0 to "reply from $bank names account ****$named, which is not one of yours"
                }
                val target = namedAccount?.id ?: req.accountId
                dao.addAnchor(ManualAnchor(accountId = target, ts = ts, balance = bal))
                dao.markAnswered(req.id)
                return 3 to "balance $bal saved to $target"
            }
            // Not a balance reply after all. Leave the request open in case the
            // real reply is still coming, and fall through so this message gets
            // a normal chance to be parsed as a transaction instead of being
            // dropped just because a balance check happens to be pending.
        }

        // 2. Only messages newer than the cutoff become transactions.
        if (ts < cutoff()) return 0 to "older than the cutoff, not counted"

        val p = Parser.parse(sender, body)
            ?: return 0 to "not a transaction (promotion, OTP or notice)"
        val accId = accountIdOf(p)
        val known = HashSet(dao.accountsNow().map { it.id })

        if (accId != null && accId !in known && accId in deletedIds())
            return 0 to "account $accId was deleted, not counted"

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
