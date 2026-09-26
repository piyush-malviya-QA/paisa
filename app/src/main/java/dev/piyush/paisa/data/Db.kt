package dev.piyush.paisa.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import dev.piyush.paisa.security.DbKey
import dev.piyush.paisa.security.SecureStore
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

const val TYPE_BANK = "BANK"
const val TYPE_CARD = "CARD"
const val TYPE_FASTAG = "FASTAG"

/**
 * The [Learned.kind] reserved for "this shape of message is not a transaction".
 * Every other value there is a real transaction kind the user picked in review.
 */
const val IGNORE = "IGNORE"

/**
 * Where a transaction sits in the transfer lifecycle. Additive to [Txn.needsReview]
 * rather than a replacement for it, so every existing query keeps working while the
 * two states that used to be indistinguishable finally separate: "a human has to
 * decide this" versus "the bank has not confirmed it yet".
 *
 * Invariants, enforced centrally by TxnState.violations:
 *
 *   ORDINARY               anything - not in a transfer workflow
 *   AWAITING_CONFIRMATION  needsReview, has an account, no ref yet
 *   POSTED                 not needsReview, has an account, HAS a ref
 *   MANUALLY_POSTED        not needsReview, has an account, no ref, never reconciled again
 *   UNMATCHED_CONFIRMATION needsReview, no account
 */
const val STATUS_ORDINARY = "ORDINARY"
const val STATUS_AWAITING_CONFIRMATION = "AWAITING_CONFIRMATION"
const val STATUS_POSTED = "POSTED"
const val STATUS_MANUALLY_POSTED = "MANUALLY_POSTED"
const val STATUS_UNMATCHED_CONFIRMATION = "UNMATCHED_CONFIRMATION"

@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey val id: String,          // e.g. "HDFC:1111:BANK"
    val bank: String,
    val last4: String,
    val type: String,
    val name: String,                    // user friendly name
    val creditLimit: Double? = null,     // cards only
    val linkedTo: String? = null,        // debit card -> bank account id
    val fromCard: Boolean = false,       // discovered from a card number, not an account number
    val hidden: Boolean = false
)

@Entity(
    tableName = "txns",
    indices = [Index(value = ["smsKey"], unique = true), Index("accountId"), Index("ts"),
        Index("transferRef")]
)
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val smsKey: String,                  // sender|hash(body) -> makes re-scan idempotent
    val accountId: String?,
    val ts: Long,
    val kind: String,
    val amount: Double?,
    val party: String?,
    val ruleId: String?,
    val statedBalance: Double?,
    val availableLimit: Double?,
    val currency: String,
    val confidence: Double,
    val needsReview: Boolean,
    val excluded: Boolean = false,       // user marked "not a transaction"
    val sender: String,
    val body: String,
    /** One of the STATUS_* values. See their doc for the invariants. */
    val status: String = STATUS_ORDINARY,
    /**
     * The transfer's UTR, normalised. Both legs of one transfer print it, which is
     * what lets them be paired exactly instead of guessed at from amount and time.
     */
    val transferRef: String? = null,
    /**
     * The amount in [currency], exactly as the bank printed it. Null for INR.
     *
     * [amount] stays the rupee figure every balance, spend and budget sums, so a
     * foreign charge carries its printed number here instead of in [amount].
     */
    val originalAmount: Double? = null,
    /**
     * Rupees per one unit of [currency] that turned [originalAmount] into [amount].
     * Null on a foreign row means nobody has converted it yet, and [amount] is still
     * the printed foreign number - see Fx.isUnconverted.
     */
    val fxRate: Double? = null,
    /**
     * A category the user set on this one row. Null means "follow the payee's
     * rule, if there is one"; TxnFilter.UNCATEGORIZED means "none, even if the
     * payee has a rule". See [CategoryResolver]. Only spends carry one.
     */
    val categoryId: Long? = null
)

/** A balance the user typed in by hand. Acts as an anchor from that moment on. */
@Entity(tableName = "anchors")
data class ManualAnchor(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: String,
    val ts: Long,
    val balance: Double
)

/** Simple key/value store. Holds the cutoff timestamp for "new messages only". */
@Entity(tableName = "settings")
data class Setting(@PrimaryKey val key: String, val value: String)

/**
 * Every message the app received from a bank, with what it decided to do.
 * This is the only way to see why something did not parse, so it is kept small
 * and shown in Setup.
 */
@Entity(
    tableName = "raw_log",
    indices = [Index(value = ["sender", "body"], unique = true)]
)
data class RawLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ts: Long,
    val sender: String,
    val body: String,
    val outcome: String
)

/** A correction the user made in the review screen. Becomes a local learned rule. */
@Entity(tableName = "learned")
data class Learned(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val senderTag: String,
    val signature: String,               // digits masked, first 90 chars
    val kind: String,
    val accountId: String
)

/**
 * A transaction the user explicitly marked as a subscription. `payee` and
 * `amount` are a snapshot from the moment it was marked, so a later rename or
 * a differently priced renewal does not retitle history.
 */
@Entity(
    tableName = "subscriptions",
    indices = [Index(value = ["txnId"], unique = true)]
)
data class Subscription(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val txnId: Long,
    val payee: String,
    /**
     * What the user says this is for: "Netflix", "Jio". Null means they never
     * said, and the display name is derived from [payee] at read time instead.
     */
    val name: String? = null,
    val amount: Double,
    val intervalMonths: Int,             // 1 = monthly, 3 = quarterly, 12 = yearly, or any custom N
    val startTs: Long,
    val active: Boolean = true,
    val createdTs: Long
)

const val BUDGET_WEEKLY = "WEEKLY"
const val BUDGET_MONTHLY = "MONTHLY"

/**
 * One row per period type. [notifiedAt] is the last time an over-budget
 * notification fired for the *current* period, so a burst of transactions
 * triggers at most one notification instead of one per transaction.
 */
@Entity(tableName = "budgets")
data class Budget(
    @PrimaryKey val period: String,
    val amount: Double,
    val notifiedAt: Long? = null
)

/**
 * A spending category the user can put a transaction in. Seeded with defaults on
 * first start (see Repo.seedCategoriesOnce) and freely renamed, added or deleted
 * after that. Categories are only ever set by hand; the parser never guesses one.
 */
@Entity(
    tableName = "categories",
    indices = [Index(value = ["name"], unique = true)]
)
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** A key into the UI's icon table. Unknown keys fall back to a plain tag. */
    val icon: String,
    val sortOrder: Int
)

/**
 * "Everything from this payee goes in this category." Keyed by [Payee.key], so a
 * rule covers the payee's whole history and every future row without the rows
 * themselves being rewritten. A row's own [Txn.categoryId] still wins over it.
 */
@Entity(tableName = "payee_categories")
data class PayeeCategory(
    @PrimaryKey val payeeKey: String,
    val categoryId: Long
)

@Dao
interface PaisaDao {
    // accounts
    @Query("SELECT * FROM accounts ORDER BY type, bank, last4")
    fun accounts(): Flow<List<Account>>
    @Query("SELECT * FROM accounts")
    suspend fun accountsNow(): List<Account>
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addAccount(a: Account)
    @Update suspend fun updateAccount(a: Account)
    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteAccount(id: String)
    /** A debit card pointing at a deleted account would dangle. Cut it loose. */
    @Query("UPDATE accounts SET linkedTo = NULL WHERE linkedTo = :id")
    suspend fun clearLinksTo(id: String)

    // transactions
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTxn(t: Txn): Long
    /**
     * Catches a duplicate across smsKey formats old code used before this one -
     * every format ends in the same hash of the body, so a LIKE match on that
     * suffix is format-proof in a way an exact-string unique index on smsKey
     * alone is not.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM txns WHERE smsKey LIKE :pattern)")
    suspend fun smsKeyPatternExists(pattern: String): Boolean
    @Update suspend fun updateTxn(t: Txn)

    // ------------------------------------------------------------ transfer reconciliation
    //
    // Money is matched on rounded paise, never a tolerance: 100000.00 must not match
    // 100000.50. LIMIT 2 throughout is deliberate - the caller needs to know whether
    // there is more than one candidate, never which one is newest. Picking "the latest"
    // out of several would eventually clear the wrong debit.

    @Query("""SELECT * FROM txns WHERE needsReview = 1 AND status = 'AWAITING_CONFIRMATION'
              AND ruleId = :ruleId AND CAST(ROUND(amount * 100) AS INTEGER) = :paise
              AND ts BETWEEN :fromTs AND :toTs ORDER BY ts DESC LIMIT 2""")
    suspend fun awaitingConfirmation(
        ruleId: String, paise: Long, fromTs: Long, toTs: Long
    ): List<Txn>

    @Query("""SELECT * FROM txns WHERE needsReview = 1 AND status = 'UNMATCHED_CONFIRMATION'
              AND ruleId = :confirmRuleId AND CAST(ROUND(amount * 100) AS INTEGER) = :paise
              AND ts BETWEEN :fromTs AND :toTs ORDER BY ts ASC LIMIT 2""")
    suspend fun unmatchedConfirmations(
        confirmRuleId: String, paise: Long, fromTs: Long, toTs: Long
    ): List<Txn>

    /**
     * "Has this UTR already produced a source debit?" - never "does this UTR exist".
     * Both legs of a transfer carry the same UTR, so a bare existence check would be
     * true for every successful transfer and the debit would never post. Scoping by
     * rule is what asks the real question; the destination credit sits in
     * transferInRuleIds and so can never satisfy it.
     *
     * Not scoped by account: one UTR has exactly one source debit, and the
     * confirmation path has to ask this when it has no account to scope by.
     */
    @Query("""SELECT EXISTS(SELECT 1 FROM txns WHERE transferRef = :ref
              AND ruleId IN (:outRuleIds) AND excluded = 0)""")
    suspend fun outLegExists(ref: String, outRuleIds: Collection<String>): Boolean

    /**
     * Posts a pending debit. One statement: the duplicate check lives in the WHERE
     * clause rather than in a separate read, because two SMS broadcasts are handled
     * on separate coroutines and a read-then-write would let both pass.
     *
     * Returns rows changed - 0 means someone else won, or the row moved on.
     */
    @Query("""UPDATE txns SET needsReview = 0, status = 'POSTED', transferRef = :ref, ts = :postedTs
              WHERE id = :id AND needsReview = 1 AND status = 'AWAITING_CONFIRMATION'
                AND NOT EXISTS (SELECT 1 FROM txns p WHERE p.transferRef = :ref
                                AND p.ruleId IN (:outRuleIds) AND p.excluded = 0 AND p.id != :id)""")
    suspend fun postPending(
        id: Long, ref: String, postedTs: Long, outRuleIds: Collection<String>
    ): Int

    /**
     * Claims an unmatched confirmation so only one worker can consume it. Hidden
     * rather than deleted: the row's smsKey is what stops a later inbox rescan
     * importing that message again.
     */
    @Query("""UPDATE txns SET excluded = 1, needsReview = 0
              WHERE id = :confirmationId AND status = 'UNMATCHED_CONFIRMATION' AND excluded = 0""")
    suspend fun claimUnmatchedConfirmation(confirmationId: Long): Int

    /**
     * The confirmation arrived before the initiation. Claim the stored confirmation
     * and post the debit, or do neither: each statement guards itself, and the
     * transaction is what stops a consumed confirmation being left with no debit
     * behind it.
     */
    @Transaction
    suspend fun reconcileReverse(
        confirmationId: Long, pendingId: Long, ref: String, postedTs: Long,
        outRuleIds: Collection<String>
    ): Boolean {
        if (claimUnmatchedConfirmation(confirmationId) != 1) return false
        check(postPending(pendingId, ref, postedTs, outRuleIds) == 1) {
            "pending row moved under a reverse reconcile; rolling back"
        }
        return true
    }

    /**
     * An ordinary debit that carries a UTR. Guarded in the same statement that
     * writes, so two workers cannot both find no leg and both insert one.
     *
     * Returns the new rowid, or -1 when the guard held and nothing was inserted
     * because this UTR already has a source debit.
     */
    @Query("""INSERT INTO txns (smsKey, accountId, ts, kind, amount, party, ruleId,
                                statedBalance, availableLimit, currency, confidence,
                                needsReview, excluded, sender, body, status, transferRef)
              SELECT :smsKey, :accountId, :ts, :kind, :amount, :party, :ruleId,
                     :statedBalance, :availableLimit, :currency, :confidence,
                     :needsReview, 0, :sender, :body, :status, :ref
              WHERE NOT EXISTS (SELECT 1 FROM txns p WHERE p.transferRef = :ref
                                AND p.ruleId IN (:outRuleIds) AND p.excluded = 0)""")
    suspend fun insertDebitIfNoOutLeg(
        smsKey: String, accountId: String?, ts: Long, kind: String, amount: Double?,
        party: String?, ruleId: String?, statedBalance: Double?, availableLimit: Double?,
        currency: String, confidence: Double, needsReview: Boolean, sender: String,
        body: String, status: String, ref: String, outRuleIds: Collection<String>
    ): Long
    // ------------------------------------------------------------ currency conversion
    /** Foreign charges still counted at their printed number. See Repo.convertForeign. */
    @Query("""SELECT * FROM txns WHERE currency != 'INR' AND fxRate IS NULL
              AND excluded = 0 AND amount IS NOT NULL ORDER BY ts ASC""")
    suspend fun unconvertedForeign(): List<Txn>

    /** The message just before [ts] on one account - where a card's last stated limit lives. */
    @Query("""SELECT * FROM txns WHERE accountId = :acc AND ts < :ts AND excluded = 0
              ORDER BY ts DESC LIMIT 1""")
    suspend fun previousOnAccount(acc: String, ts: Long): Txn?

    /**
     * Writes an automatic conversion, only onto a row nobody has converted yet. One
     * statement, so a conversion the user made by hand - or a second pass racing
     * this one - is never overwritten. The printed figure is kept from the old
     * amount when an older row never stored it. Returns rows changed.
     */
    @Query("""UPDATE txns SET originalAmount = COALESCE(originalAmount, amount),
                              amount = :amount, fxRate = :rate
              WHERE id = :id AND currency = :currency AND fxRate IS NULL""")
    suspend fun applyAutoRate(id: Long, currency: String, amount: Double, rate: Double): Int

    @Query("SELECT * FROM txns WHERE excluded = 0 ORDER BY ts ASC")
    fun allAsc(): Flow<List<Txn>>
    @Query("SELECT * FROM txns WHERE excluded = 0 ORDER BY ts ASC")
    suspend fun allAscNow(): List<Txn>
    @Query("SELECT * FROM txns WHERE needsReview = 1 AND excluded = 0 ORDER BY ts DESC")
    fun review(): Flow<List<Txn>>
    @Query("DELETE FROM txns") suspend fun wipeTxns()
    @Query("DELETE FROM txns WHERE accountId = :acc") suspend fun deleteTxnsFor(acc: String)
    /**
     * The balance engine counts CARD_* kinds only for a credit card, and
     * DEBIT/CREDIT only for everything else. Retyping an account therefore has to
     * rewrite the kinds it already stored, or its money silently stops counting.
     */
    @Query("UPDATE txns SET kind = :to WHERE accountId = :acc AND kind = :from")
    suspend fun remapKind(acc: String, from: String, to: String)
    /**
     * A message's signature is worked out in Kotlin and never stored, so matching
     * one against history means reading the candidates back and comparing there.
     * Scoping to a single sender keeps that set to one bank's messages.
     */
    @Query("SELECT * FROM txns WHERE sender = :sender")
    suspend fun txnsBySender(sender: String): List<Txn>

    // anchors
    @Insert suspend fun addAnchor(a: ManualAnchor)
    @Query("SELECT * FROM anchors") fun anchors(): Flow<List<ManualAnchor>>
    @Query("SELECT * FROM anchors") suspend fun anchorsNow(): List<ManualAnchor>
    @Query("DELETE FROM anchors WHERE accountId = :acc") suspend fun deleteAnchorsFor(acc: String)

    // raw message log
    // IGNORE, not the default ABORT: a repeat ingest() of a message already
    // logged (every ON_START backfill re-scans since discoverAccounts() never
    // advances the cutoff) must silently no-op here, or the same message piles
    // up in the log once per app foreground. The first occurrence's ts/outcome
    // - typically the live "saved" from SmsReceiver, ahead of any backfill
    // re-scan - is the one worth keeping.
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addLog(l: RawLog)
    @Query("SELECT * FROM raw_log ORDER BY ts DESC LIMIT 200")
    fun logs(): Flow<List<RawLog>>
    @Query("SELECT * FROM raw_log ORDER BY ts DESC LIMIT 200")
    suspend fun logsNow(): List<RawLog>
    @Query("SELECT COUNT(*) FROM raw_log")
    suspend fun logCount(): Int
    @Query("DELETE FROM raw_log WHERE id NOT IN (SELECT id FROM raw_log ORDER BY ts DESC LIMIT 200)")
    suspend fun trimLog()
    @Query("DELETE FROM raw_log") suspend fun wipeLog()

    // settings
    @Query("SELECT value FROM settings WHERE key = :k")
    suspend fun setting(k: String): String?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSetting(s: Setting)

    // learned rules
    @Insert suspend fun addLearned(l: Learned)
    /**
     * Ignore rules ride in this same table under a reserved [kind], rather than
     * in one of their own — a second table would have cost a schema version and
     * a migration for what is the same thing: a correction the user made.
     */
    @Query("SELECT EXISTS(SELECT 1 FROM learned WHERE kind = 'IGNORE' AND senderTag = :sender AND signature = :sig)")
    suspend fun isIgnored(sender: String, sig: String): Boolean
    @Query("SELECT * FROM learned WHERE kind = 'IGNORE' ORDER BY id DESC")
    fun ignoreRules(): Flow<List<Learned>>
    @Query("SELECT * FROM learned WHERE kind = 'IGNORE'")
    suspend fun ignoreRulesNow(): List<Learned>
    @Query("DELETE FROM learned WHERE id = :id")
    suspend fun deleteLearned(id: Long)

    // how many transactions each account has, used to pick a bank's main account
    @Query("SELECT accountId AS id, COUNT(*) AS n FROM txns WHERE accountId IS NOT NULL AND excluded = 0 GROUP BY accountId")
    suspend fun txnCounts(): List<AccountCount>

    // subscriptions
    @Insert suspend fun addSubscription(s: Subscription): Long
    @Update suspend fun updateSubscription(s: Subscription)
    @Query("SELECT * FROM subscriptions WHERE active = 1 ORDER BY amount DESC")
    fun subscriptions(): Flow<List<Subscription>>
    @Query("SELECT * FROM subscriptions WHERE active = 0 ORDER BY amount DESC")
    fun inactiveSubscriptions(): Flow<List<Subscription>>
    @Query("SELECT * FROM subscriptions WHERE txnId = :txnId LIMIT 1")
    suspend fun subscriptionForTxn(txnId: Long): Subscription?
    @Query("UPDATE subscriptions SET active = 0 WHERE id = :id")
    suspend fun cancelSubscription(id: Long)
    @Query("UPDATE subscriptions SET active = 1 WHERE id = :id")
    suspend fun reactivateSubscription(id: Long)

    // budgets
    @Query("SELECT * FROM budgets") fun budgets(): Flow<List<Budget>>
    @Query("SELECT * FROM budgets WHERE period = :p") suspend fun budget(p: String): Budget?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putBudget(b: Budget)

    // categories
    @Query("SELECT * FROM categories ORDER BY sortOrder, id")
    fun categories(): Flow<List<Category>>
    @Query("SELECT COUNT(*) FROM categories")
    suspend fun categoryCount(): Int
    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM categories")
    suspend fun maxCategoryOrder(): Int
    /** -1 when the name is already taken; names are unique. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addCategory(c: Category): Long
    @Query("UPDATE categories SET name = :name WHERE id = :id")
    suspend fun renameCategory(id: Long, name: String)
    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteCategoryRow(id: Long)

    @Query("SELECT * FROM payee_categories")
    fun payeeCategories(): Flow<List<PayeeCategory>>
    @Query("SELECT * FROM payee_categories WHERE payeeKey = :key")
    suspend fun payeeCategory(key: String): PayeeCategory?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putPayeeCategory(p: PayeeCategory)
    @Query("DELETE FROM payee_categories WHERE payeeKey = :key")
    suspend fun deletePayeeCategory(key: String)
    @Query("DELETE FROM payee_categories WHERE categoryId = :id")
    suspend fun deletePayeeCategoriesFor(id: Long)

    @Query("UPDATE txns SET categoryId = :categoryId WHERE id = :id")
    suspend fun setTxnCategory(id: Long, categoryId: Long?)
    @Query("UPDATE txns SET categoryId = NULL WHERE categoryId = :id")
    suspend fun clearTxnCategory(id: Long)
    @Query("SELECT COUNT(*) FROM payee_categories WHERE categoryId = :id")
    suspend fun payeeRuleCount(id: Long): Int
    @Query("SELECT COUNT(*) FROM txns WHERE categoryId = :id AND excluded = 0")
    suspend fun txnCategoryCount(id: Long): Int

    /**
     * Removes a category and everything pointing at it, so no rule or row is left
     * naming a category that no longer exists. Those rows fall back to uncategorised.
     */
    @Transaction
    suspend fun deleteCategory(id: Long) {
        deletePayeeCategoriesFor(id)
        clearTxnCategory(id)
        deleteCategoryRow(id)
    }
}

data class AccountCount(val id: String, val n: Int)

@Database(
    entities = [Account::class, Txn::class, ManualAnchor::class, Learned::class,
        Setting::class, RawLog::class, Subscription::class, Budget::class,
        Category::class, PayeeCategory::class],
    version = 13, exportSchema = true
)
abstract class PaisaDb : RoomDatabase() {
    abstract fun dao(): PaisaDao

    companion object {
        const val NAME = "paisa.db"

        private const val RECOVERY_PREFS = "paisa_db_state"
        private const val KEY_WIPED_AT = "keystoreRecoveryWipeAt"

        /**
         * True once, the first time it is asked after the database had to be
         * rebuilt from scratch because the Keystore could no longer unwrap its
         * passphrase (see [open]). The caller shows the user a notice; reading
         * it clears it.
         */
        fun consumeRecoveryNotice(ctx: Context): Boolean {
            val prefs = ctx.applicationContext
                .getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE)
            if (!prefs.contains(KEY_WIPED_AT)) return false
            prefs.edit().remove(KEY_WIPED_AT).apply()
            return true
        }

        private fun markRecoveryWipe(ctx: Context) {
            ctx.applicationContext
                .getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_WIPED_AT, System.currentTimeMillis()).apply()
        }

        /**
         * Real migrations, one per version step, oldest first. The builder below
         * no longer wipes the database on a missing step: an unmigrated upgrade
         * throws on open, in testing, instead of silently deleting every
         * transaction, anchor and user correction on a real phone.
         *
         * Schemas are exported to app/schemas so each version step can be
         * diffed in review.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS subscriptions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        txnId INTEGER NOT NULL,
                        payee TEXT NOT NULL,
                        amount REAL NOT NULL,
                        intervalMonths INTEGER NOT NULL,
                        startTs INTEGER NOT NULL,
                        active INTEGER NOT NULL DEFAULT 1,
                        createdTs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_subscriptions_txnId ON subscriptions(txnId)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS budgets (
                        period TEXT NOT NULL PRIMARY KEY,
                        amount REAL NOT NULL,
                        notifiedAt INTEGER
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * The "ask bank for balance" feature (missed call / SMS enquiry) is gone —
         * every balance the inbox never states is typed in by hand instead. These
         * two tables existed only to support it, so they are dropped rather than
         * left behind as dead weight in every existing install.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS bank_commands")
                db.execSQL("DROP TABLE IF EXISTS balance_requests")
            }
        }

        /**
         * A version of the app briefly computed smsKey without the sender's
         * original timestamp. On update, that meant every still-in-the-inbox
         * historical message no longer matched its own already-recorded row
         * and got inserted a second time. Since every smsKey - old format or
         * new - ends in the same hash of the message body, keeping only the
         * earliest row per (accountId, hash) undoes exactly that duplication
         * and nothing else. A fresh install has one row per group already, so
         * this is a no-op for anyone who never hit the bug.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    DELETE FROM txns
                    WHERE id NOT IN (
                        SELECT MIN(id) FROM txns GROUP BY accountId, substr(smsKey, -64)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * "PAYTM*SWIGGY 8842119" is a true record of what the bank said and a
         * poor label for a list. This adds the name the user types when they
         * mark a payment, and leaves the snapshot in `payee` untouched: a row
         * with no name still reads correctly, because the display form is
         * derived from `payee` at read time rather than written over it.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN name TEXT")
            }
        }

        /**
         * Transfer lifecycle: a status every row now carries, and the UTR that pairs
         * the two legs of one transfer.
         *
         * Existing rows default to ORDINARY, not POSTED. POSTED promises "not
         * needsReview, and has a ref", which no legacy row can honour - defaulting to
         * it would put every row already sitting in the review queue into a state the
         * invariants forbid, on the first launch after upgrade.
         */
        /** Exposed so a test runs the statements that actually ship, not a copy of them. */
        val MIGRATION_9_10_SQL = listOf(
            "ALTER TABLE txns ADD COLUMN status TEXT NOT NULL DEFAULT 'ORDINARY'",
            "ALTER TABLE txns ADD COLUMN transferRef TEXT",
            "CREATE INDEX IF NOT EXISTS index_txns_transferRef ON txns(transferRef)"
        )

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                MIGRATION_9_10_SQL.forEach(db::execSQL)
            }
        }

        /**
         * `raw_log` had no dedup key at all, so every foreground re-running
         * `backfill()` since app setup (the cutoff never advances) appended a
         * fresh "already recorded" row for every message already logged. This
         * collapses what already piled up, then the new unique index (declared
         * on the entity) stops it happening again - the same fix `txns.smsKey`
         * already applies to transactions.
         */
        /** Exposed so a test runs the statements that actually ship, not a copy of them. */
        val MIGRATION_10_11_SQL = listOf(
            "DELETE FROM raw_log WHERE id NOT IN (SELECT MIN(id) FROM raw_log GROUP BY sender, body)",
            "CREATE UNIQUE INDEX IF NOT EXISTS index_raw_log_sender_body ON raw_log(sender, body)"
        )

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                MIGRATION_10_11_SQL.forEach(db::execSQL)
            }
        }

        /**
         * A "USD 23.60 spent" card message was stored as amount 23.6 and counted as
         * ₹23.60. These columns let a row keep the printed foreign figure next to
         * the rupee one. Rows already stored in another currency get their printed
         * figure copied across, so they show up as "not converted yet" rather than
         * silently passing for rupees.
         */
        /** Exposed so a test runs the statements that actually ship, not a copy of them. */
        val MIGRATION_11_12_SQL = listOf(
            "ALTER TABLE txns ADD COLUMN originalAmount REAL",
            "ALTER TABLE txns ADD COLUMN fxRate REAL",
            "UPDATE txns SET originalAmount = amount WHERE currency != 'INR'"
        )

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                MIGRATION_11_12_SQL.forEach(db::execSQL)
            }
        }

        /**
         * Manual spending categories. Two new tables and one nullable column; no
         * existing row changes. The default categories are not inserted here: a
         * fresh install never runs a migration, so seeding lives in one place that
         * both paths reach (Repo.seedCategoriesOnce).
         */
        /** Exposed so a test runs the statements that actually ship, not a copy of them. */
        val MIGRATION_12_13_SQL = listOf(
            "ALTER TABLE txns ADD COLUMN categoryId INTEGER",
            "CREATE TABLE IF NOT EXISTS `categories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `icon` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL)",
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name` ON `categories` (`name`)",
            "CREATE TABLE IF NOT EXISTS `payee_categories` (`payeeKey` TEXT NOT NULL, " +
                "`categoryId` INTEGER NOT NULL, PRIMARY KEY(`payeeKey`))"
        )

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                MIGRATION_12_13_SQL.forEach(db::execSQL)
            }
        }

        val MIGRATIONS: Array<Migration> =
            arrayOf(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13)

        @Volatile private var instance: PaisaDb? = null

        /**
         * One database for the whole app.
         *
         * The screens and the SMS receiver used to build their own copies. Two Room
         * instances do not share change notifications, so a transaction saved by the
         * receiver never reached the screens. They also disagreed about migration,
         * which could stop the receiver from opening the database at all.
         */
        fun get(ctx: android.content.Context): PaisaDb =
            instance ?: synchronized(this) {
                instance ?: open(ctx.applicationContext).also { instance = it }
            }

        /**
         * An unencrypted, in-memory database, for tests only.
         *
         * [open] goes through SQLCipher, whose native library cannot load on a plain
         * JVM, so the reconciliation and balance logic would otherwise be untestable
         * without a device. Production still goes through [open]; nothing about the
         * on-disk encryption changes.
         */
        @androidx.annotation.VisibleForTesting
        fun buildInMemoryForTest(ctx: Context): PaisaDb =
            Room.inMemoryDatabaseBuilder(ctx, PaisaDb::class.java)
                .addMigrations(*MIGRATIONS)
                .build()

        /**
         * Opens the database through SQLCipher.
         *
         * Every page on disk is encrypted with a passphrase this phone made for
         * itself and keeps in the Android Keystore. The file holds raw bank
         * messages, so a copy taken off the device has to stay unreadable.
         */
        private fun open(app: Context): PaisaDb {
            DbCrypto.loadNative()
            val passphrase = try {
                DbKey.passphrase(app)
            } catch (e: SecureStore.Unreadable) {
                // The Keystore can no longer unwrap the passphrase, so the old
                // file can never be opened again. Start clean rather than leave a
                // dead app: the SMS inbox is the real source of truth, and the
                // first-run rescan rebuilds accounts and transactions from it.
                // Leave a marker so the app can tell the user their typed
                // balances and review corrections were lost, rather than having
                // them silently vanish.
                DbKey.forget(app)
                DbCrypto.delete(app.getDatabasePath(NAME))
                markRecoveryWipe(app)
                DbKey.passphrase(app)
            }
            DbCrypto.encryptIfPlaintext(app, NAME, passphrase)
            return Room.databaseBuilder(app, PaisaDb::class.java, NAME)
                .openHelperFactory(SupportOpenHelperFactory(passphrase.toByteArray(Charsets.UTF_8)))
                .addMigrations(*MIGRATIONS)
                // Destructive only for the pre-encryption databases (versions 1
                // to 3). Those were plaintext, DbCrypto already treats the SMS
                // inbox as their source of truth, and no real migration path to
                // the encrypted schema was ever written. Every version from 4
                // on must migrate properly or fail loudly.
                .fallbackToDestructiveMigrationFrom(true, 1, 2, 3)
                .build()
        }
    }
}
