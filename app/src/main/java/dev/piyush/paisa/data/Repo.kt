package dev.piyush.paisa.data

import android.content.Context
import android.net.Uri
import dev.piyush.paisa.parse.AcctType
import dev.piyush.paisa.parse.BankParser
import dev.piyush.paisa.parse.BankSenders
import dev.piyush.paisa.parse.CardParser
import dev.piyush.paisa.parse.Kind
import dev.piyush.paisa.parse.Parsed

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

/** The raw message log keeps this many rows; it is trimmed once it runs this far past. */
private const val LOG_KEEP = 200
private const val LOG_SLACK = 50

class Repo(private val ctx: Context, val dao: PaisaDao) {

    data class Discovery(val read: Int, val accounts: Int, val cutoff: Long)

    fun accountIdOf(p: Parsed): String? {
        val l4 = p.last4 ?: return null
        return accountId(p.bank, l4)
    }

    /**
     * Runs a message through both parsers. CardParser goes first: it only
     * answers for a message it recognises as a credit card's own SMS and
     * returns null otherwise. BankParser is the catch-all - for any message
     * from a known bank that isn't noise it always returns something, so
     * this returns null only when neither parser wants the message at all.
     */
    private fun parseSms(sender: String, body: String): Parsed? =
        CardParser.parse(sender, body) ?: BankParser.parse(sender, body)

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
     * Hashed with SHA-256 rather than [String.hashCode], whose 32 bits collide
     * often enough that two genuinely different messages from the same sender
     * could land on one key. Forms the tail of a Txn's smsKey - "sender|hash" -
     * the identity used to make a re-scan idempotent. Deliberately excludes any
     * timestamp: the live receiver reads one from the SMS PDU while a backfill
     * re-scan reads a different one from content://sms/inbox's own "date"
     * column, and those two can differ by a second or more for the exact same
     * message, so a key built from either one dedupes a message against itself
     * inconsistently depending on how it was received.
     */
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
                val p = parseSms(sender, body) ?: continue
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

    data class Backfill(val read: Int, val stored: Int)

    /**
     * Re-reads every inbox message newer than the cutoff and runs each one through
     * [ingest], exactly as if it had just arrived live. A broadcast can be lost
     * silently - an OEM that freezes the app in the background never delivers
     * SMS_RECEIVED at all, and there is no way to detect that from inside the app.
     * ingest()'s smsKey dedup makes re-running this safe and cheap on every open.
     */
    suspend fun backfill(): Backfill {
        val since = cutoff()
        var read = 0
        var stored = 0
        val cursor = ctx.contentResolver.query(
            Uri.parse("content://sms/inbox"),
            arrayOf("address", "date", "body"), "date > ?", arrayOf(since.toString()), "date ASC"
        ) ?: return Backfill(0, 0)

        cursor.use { c ->
            val iAddr = c.getColumnIndexOrThrow("address")
            val iDate = c.getColumnIndexOrThrow("date")
            val iBody = c.getColumnIndexOrThrow("body")
            while (c.moveToNext()) {
                read++
                val sender = c.getString(iAddr) ?: continue
                val ts = c.getLong(iDate)
                val body = c.getString(iBody) ?: continue
                if (ingest(sender, ts, body) == 1) stored++
            }
        }
        return Backfill(read, stored)
    }

    // ------------------------------------------------------------------ live SMS
    /**
     * Handles one incoming message.
     * Returns 0 ignored, 1 stored, 2 stored but needs review.
     *
     * Every bank message is written to the log with what happened to it, so nothing
     * the app read from a bank is ever invisible — only guessed at.
     *
     * A message from a sender that isn't a recognised bank is dropped before the
     * log. Those are personal texts, OTPs and deliveries: they have no business in
     * a file that may be shared, and since backfill re-reads the whole inbox on
     * every open, logging them would push the bank rows out of the 200-row cap.
     */
    suspend fun ingest(sender: String, ts: Long, body: String): Int {
        val bank = BankSenders.bankOf(sender) ?: return 0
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
        // Only messages newer than the cutoff become transactions.
        if (ts < cutoff()) return 0 to "older than the cutoff, not counted"

        // A message the user has already told us is not a transaction. Checked
        // ahead of the parser, because the whole point is that this message
        // parses perfectly well - it just isn't money moving.
        if (dao.isIgnored(sender, Signature.of(body)))
            return 0 to "matches a message type you marked as not a transaction"

        val p = parseSms(sender, body)
            ?: return 0 to "not a transaction (promotion, OTP or notice)"

        val hash = sha256(body)
        // An older build kept the sender's timestamp in smsKey. Every format
        // ever used ends in this same hash, so this catches a message already
        // recorded under a smsKey shaped differently than today's - the exact
        // gap that let a backfill re-scan duplicate a whole account's history
        // when that format changed.
        if (dao.smsKeyPatternExists("$sender|%$hash")) return 0 to "already recorded"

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
            autoLinkCards()
        }

        val needsReview = p.kind == Kind.UNKNOWN || p.confidence < 0.6 || accId == null
        val stored = dao.addTxn(
            Txn(
                smsKey = "$sender|$hash", accountId = accId, ts = ts,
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
}
