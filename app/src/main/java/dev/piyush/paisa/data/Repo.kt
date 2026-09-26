package dev.piyush.paisa.data

import android.content.Context
import android.net.Uri
import dev.piyush.paisa.net.FxRates
import dev.piyush.paisa.parse.AcctType
import dev.piyush.paisa.parse.BankParser
import dev.piyush.paisa.parse.BankSenders
import dev.piyush.paisa.parse.CardParser
import dev.piyush.paisa.parse.Kind
import dev.piyush.paisa.parse.Parsed

const val KEY_CUTOFF = "cutoffTs"

/** Set once the default categories have been offered, so deleting them all sticks. */
const val KEY_CATEGORIES_SEEDED = "categoriesSeeded"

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

/** Attempts before a write that keeps hitting a locked database is given up on. */
private const val BUSY_ATTEMPTS = 3

/** After a failed rate lookup, how long every pass skips the network. */
private const val FX_OFFLINE_BACKOFF_MS = 2 * 60_000L

/**
 * [rates] looks up a rupee rate for a currency on a day. Swappable so tests never
 * touch the network.
 */
class Repo(
    private val ctx: Context,
    val dao: PaisaDao,
    private val rates: suspend (code: String, ts: Long) -> FxRates.RateQuote? =
        { code, ts -> FxRates.fetch(code, ts) }
) {

    internal companion object {
        /**
         * Shared across Repo instances - the receiver makes a new one per message -
         * so a burst of messages while offline costs one timeout, not one each.
         */
        @Volatile @androidx.annotation.VisibleForTesting
        internal var fxOfflineUntil = 0L
    }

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

    /**
     * Puts the default categories in, once per install. Here rather than in the
     * 12 -> 13 migration because a fresh install never runs a migration, and this
     * one place is reached by both. A category the user deletes stays deleted.
     */
    suspend fun seedCategoriesOnce() {
        if (dao.setting(KEY_CATEGORIES_SEEDED) != null) return
        if (dao.categoryCount() == 0) {
            Categories.DEFAULTS.forEachIndexed { i, (name, icon) ->
                dao.addCategory(Category(name = name, icon = icon, sortOrder = i))
            }
        }
        dao.putSetting(Setting(KEY_CATEGORIES_SEEDED, "1"))
    }

    /**
     * SQLite takes one writer at a time, and each SMS broadcast is handled on its own
     * coroutine, so two messages arriving together can collide. Matched on the message
     * rather than an exception type because production opens the database through
     * SQLCipher and tests open it through the framework, and the two throw differently.
     */
    private fun isBusy(e: Throwable): Boolean {
        val m = (e.message ?: "").lowercase()
        return "database is locked" in m || "database is busy" in m ||
                "sqlite_busy" in m || "locked" in e::class.java.simpleName.lowercase()
    }

    private suspend fun <T> withBusyRetry(block: suspend () -> T): T {
        var wait = 50L
        repeat(BUSY_ATTEMPTS - 1) {
            try {
                return block()
            } catch (e: Exception) {
                if (!isBusy(e)) throw e
                kotlinx.coroutines.delay(wait + (0..40).random())
                wait *= 3
            }
        }
        return block()
    }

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
            val r = withBusyRetry { classify(bank, sender, ts, body) }
            result = r.first
            outcome = r.second
        } catch (e: Exception) {
            // Contention is not a parse failure. Nothing was written, so the next
            // backfill offers this message again - the smsKey dedup is keyed on a
            // stored row, and there is none. Saying so distinctly is what keeps a
            // lost write from looking like "read it, wasn't a transaction".
            outcome = if (isBusy(e)) "database was busy; will be retried on the next scan"
            else "error: ${e.message}"
        }
        // A charge in another currency is converted to rupees before anything reads
        // it - the budget check just below included. Never allowed to fail the
        // ingest: the row is safely stored, and the next pass picks it up.
        if (result != 0) {
            try {
                val n = convertForeign(checkBudget = false)
                if (n > 0) outcome += "; converted to rupees"
            } catch (e: Exception) {
                android.util.Log.w("PaisaRepo", "currency conversion failed", e)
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

        val smsKey = "$sender|$hash"
        val row = Txn(
            smsKey = smsKey, accountId = accId, ts = ts,
            kind = p.kind.name, amount = p.amount, party = p.party, ruleId = p.ruleId,
            statedBalance = p.statedBalance, availableLimit = p.availableLimit,
            currency = p.currency, confidence = p.confidence, needsReview = false,
            sender = sender, body = body,
            // Carried from the parse so the receiving leg keeps the key that pairs it
            // with the sending one, and so a parked confirmation still knows its UTR
            // when the initiation turns up later.
            transferRef = p.transferRef,
            // A foreign charge keeps its printed figure, so converting it later
            // always starts from what the bank said, not from a rupee guess.
            originalAmount = if (p.currency != "INR") p.amount else null
        )

        // ------------------------------------------------ transfer lifecycle
        // Handled before the ordinary store path, because each of these messages
        // describes a stage of a transfer rather than a transaction of its own.
        if (p.quarantine) return park(row, "wording we don't recognise; not counted as money in")
        if (p.confirms != null) return confirm(p, row)
        if (p.provisional) return hold(p, row)
        if (p.transferOut && p.transferRef != null) return outgoingLeg(p, row)

        val needsReview = p.kind == Kind.UNKNOWN || p.confidence < 0.6 || accId == null
        val stored = persist(row.copy(needsReview = needsReview))
        if (stored == -1L) return 0 to "already recorded"
        val what = "${p.kind} ${p.amount ?: ""} ${accId ?: "no account"} by ${p.ruleId ?: "no rule"}"
        return if (needsReview) 2 to "needs review: $what" else 1 to "saved: $what"
    }

    // ------------------------------------------------------------------ currency
    /**
     * Converts every foreign charge still counted at its printed number into
     * rupees, and returns how many it converted.
     *
     * The rupee figure comes from the card's own messages when they allow it - the
     * drop in available limit since the card's previous message is exactly what the
     * bank billed, markup included - checked against that day's market rate, which
     * is used on its own otherwise. See [Fx.autoRate]. A row that cannot be priced
     * (offline) is left as it is and flagged on screen; the next incoming SMS or app
     * open tries again. A row the user converted or set back to rupees by hand is
     * never touched: it has a rate, or it is INR.
     */
    suspend fun convertForeign(checkBudget: Boolean = true): Int {
        val rows = dao.unconvertedForeign()
        if (rows.isEmpty()) return 0
        val quotes = HashMap<String, FxRates.RateQuote?>()
        var converted = 0
        for (t in rows) {
            val printed = Fx.printed(t) ?: continue
            val key = FxRates.url(t.currency, t.ts)
            if (key !in quotes) {
                if (System.currentTimeMillis() < fxOfflineUntil) break
                val q = rates(t.currency, t.ts)
                if (q == null) fxOfflineUntil = System.currentTimeMillis() + FX_OFFLINE_BACKOFF_MS
                quotes[key] = q
            }
            val market = quotes[key]?.rate
            val billed = t.accountId?.let { acc ->
                Fx.chargedFromLimit(dao.previousOnAccount(acc, t.ts)?.availableLimit, t.availableLimit)
            }
            val rate = Fx.autoRate(printed, billed, market) ?: continue
            val amount = Balance.round2(printed * rate)
            if (dao.applyAutoRate(t.id, t.currency, amount, rate) != 1) continue
            converted++
            // A subscription marked on this payment snapshotted the printed number.
            dao.subscriptionForTxn(t.id)?.let { dao.updateSubscription(it.copy(amount = amount)) }
        }
        // Spend just went up by the difference, which may cross a budget.
        if (converted > 0 && checkBudget) {
            try {
                dev.piyush.paisa.notify.BudgetChecker.checkAndNotify(ctx, dao)
            } catch (e: Exception) {
                android.util.Log.w("PaisaRepo", "budget check failed", e)
            }
        }
        return converted
    }

    /** Every write goes through here, so no path can store a contradictory state. */
    private suspend fun persist(t: Txn): Long {
        TxnState.check(t)
        return dao.addTxn(t)
    }

    /** Files a message for the user to look at, naming no account and moving no money. */
    private suspend fun park(row: Txn, why: String): Pair<Int, String> {
        val stored = persist(
            row.copy(
                accountId = null, needsReview = true,
                status = STATUS_UNMATCHED_CONFIRMATION
            )
        )
        if (stored == -1L) return 0 to "already recorded"
        return 2 to "needs review: $why"
    }

    /**
     * The "initiated" half. It names the account but proves nothing - the transfer can
     * still fail - so it waits in review and moves no balance until the bank confirms.
     * needsReview is forced regardless of confidence: this is not the parser being
     * unsure, it is the transfer not having happened yet.
     */
    private suspend fun hold(p: Parsed, row: Txn): Pair<Int, String> {
        if (row.accountId == null) return park(row, "transfer initiated, but no account named")
        val stored = persist(
            row.copy(needsReview = true, status = STATUS_AWAITING_CONFIRMATION, transferRef = null)
        )
        if (stored == -1L) return 0 to "already recorded"
        // The completion notice may already be sitting in review, if the two messages
        // arrived out of order.
        val settled = settleStoredConfirmation(p, row)
        // 1 when it settled, because money actually moved - that is what makes the
        // caller re-check budgets.
        return if (settled) 1 to "transfer confirmed by a notice that arrived first"
        else 2 to "waiting for the bank to confirm this transfer"
    }

    /**
     * The completion notice. It carries the UTR but names no account, so it can only
     * act through a pending row - and only when exactly one matches. Zero or several,
     * and it goes to review rather than clearing a debit that might not be this one.
     */
    private suspend fun confirm(p: Parsed, row: Txn): Pair<Int, String> {
        val amount = p.amount ?: return park(row, "completion notice with no amount")
        val ref = p.transferRef
        val outIds = BankParser.transferOutRuleIds

        val candidates = dao.awaitingConfirmation(
            ruleId = p.confirms!!,
            paise = TransferReconciler.paise(amount),
            fromTs = row.ts - TransferReconciler.CONFIRM_WINDOW_MS,
            toTs = row.ts + TransferReconciler.CONFIRM_SKEW_MS
        )
        when (val d = TransferReconciler.decide(candidates, ref, row.ts)) {
            is TransferReconciler.Decision.Post -> {
                if (dao.postPending(d.pendingId, d.ref, d.postedTs, outIds) == 1)
                    return 1 to "transfer confirmed and posted, ref ${d.ref}"
                // Lost the row to someone else. Whether that someone posted it is the
                // only question, and only the database can answer it now.
                if (ref != null && dao.outLegExists(ref, outIds))
                    return 0 to "already posted by an earlier message"
                return park(row, "the transfer this confirms changed while posting")
            }
            TransferReconciler.Decision.Ambiguous ->
                return park(row, "several transfers of this amount are waiting; can't tell which")
            TransferReconciler.Decision.NoMatch, TransferReconciler.Decision.AlreadyApplied -> Unit
        }

        // Nothing pending. Either another message already posted this transfer - in
        // which case saying so again is noise - or we never saw the initiation.
        if (ref != null && dao.outLegExists(ref, outIds))
            return 0 to "already posted by an earlier message"
        return park(row, "completion notice we couldn't match to a transfer")
    }

    /**
     * An outgoing leg that is proof in itself - a bank's routine "your account was
     * debited" alert for a transfer it already told us about.
     *
     * It either settles the pending row or becomes the debit, never both. Letting it
     * post independently would leave the pending row waiting forever while an
     * unconfirmed debit sat in the balance.
     */
    private suspend fun outgoingLeg(p: Parsed, row: Txn): Pair<Int, String> {
        val ref = p.transferRef!!
        val outIds = BankParser.transferOutRuleIds
        val amount = p.amount

        if (amount != null) {
            // Every provisional rule, not just one: with two banks configured, taking
            // "the first" would look for a pending transfer at the wrong bank. Pooling
            // them and then insisting on a single candidate keeps the refusal to guess.
            val candidates = BankParser.provisionalRuleIds.flatMap { id ->
                dao.awaitingConfirmation(
                    ruleId = id,
                    paise = TransferReconciler.paise(amount),
                    fromTs = row.ts - TransferReconciler.CONFIRM_WINDOW_MS,
                    toTs = row.ts + TransferReconciler.CONFIRM_SKEW_MS
                )
            }.filter { it.accountId == row.accountId }
            val d = TransferReconciler.decide(candidates, ref, row.ts)
            if (d is TransferReconciler.Decision.Post &&
                dao.postPending(d.pendingId, d.ref, d.postedTs, outIds) == 1
            ) return 1 to "transfer posted from the bank's debit alert, ref $ref"
        }

        // Guarded inside the insert itself: two broadcasts are handled on separate
        // coroutines, and a check followed by a write would let both through.
        val inserted = dao.insertDebitIfNoOutLeg(
            smsKey = row.smsKey, accountId = row.accountId, ts = row.ts, kind = row.kind,
            amount = row.amount, party = row.party, ruleId = row.ruleId,
            statedBalance = row.statedBalance, availableLimit = row.availableLimit,
            currency = row.currency, confidence = row.confidence,
            needsReview = row.accountId == null, sender = row.sender, body = row.body,
            status = STATUS_ORDINARY, ref = ref, outRuleIds = outIds
        )
        if (inserted == -1L) return 0 to "this transfer is already recorded, ref $ref"
        return 1 to "saved: transfer out ${row.amount ?: ""} ref $ref"
    }

    /**
     * The out-of-order case: a completion notice was parked before its initiation
     * arrived. Claiming it and posting the debit happen together or not at all.
     */
    private suspend fun settleStoredConfirmation(p: Parsed, row: Txn): Boolean {
        val amount = p.amount ?: return false
        // Only the confirmation rules that complete THIS initiation rule. Another
        // bank's completion notice of the same amount must not settle this transfer.
        val confirmIds = BankParser.confirmsByRuleId
            .filterValues { it == p.ruleId }.keys
        for (confirmId in confirmIds) {
            val stored = dao.unmatchedConfirmations(
                confirmRuleId = confirmId,
                paise = TransferReconciler.paise(amount),
                fromTs = row.ts - TransferReconciler.CONFIRM_SKEW_MS,
                toTs = row.ts + TransferReconciler.CONFIRM_WINDOW_MS
            )
            // Same refusal to guess as the forward path: one candidate, or none.
            val one = stored.singleOrNull() ?: continue
            val ref = one.transferRef ?: continue
            val pending = dao.awaitingConfirmation(
                ruleId = p.ruleId ?: return false,
                paise = TransferReconciler.paise(amount),
                fromTs = row.ts - TransferReconciler.CONFIRM_SKEW_MS,
                toTs = row.ts + TransferReconciler.CONFIRM_SKEW_MS
            ).singleOrNull() ?: continue
            if (dao.reconcileReverse(
                    confirmationId = one.id, pendingId = pending.id, ref = ref,
                    postedTs = one.ts, outRuleIds = BankParser.transferOutRuleIds
                )
            ) return true
        }
        return false
    }
}
