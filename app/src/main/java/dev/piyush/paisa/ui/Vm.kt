package dev.piyush.paisa.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.piyush.paisa.data.*
import dev.piyush.paisa.net.FxRates
import dev.piyush.paisa.parse.BankSenders
import dev.piyush.paisa.security.AppLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How long widget refreshes wait for a burst of database writes to settle. */
private const val WIDGET_REFRESH_SETTLE_MS = 700L

data class UiState(
    val loading: Boolean = true,
    val banks: List<AccountRow> = emptyList(),
    val cards: List<AccountRow> = emptyList(),
    val wallets: List<AccountRow> = emptyList(),
    val totalInBanks: Double = 0.0,
    val anyBankUnknown: Boolean = false,
    val totalCardOutstanding: Double = 0.0,
    val txnCountThisMonth: Int = 0,
    val spentThisMonth: Double = 0.0,
    val spentThisWeek: Double = 0.0,
    val monthlyBudget: Double? = null,
    val reviewCount: Int = 0,
    val allAccounts: List<Account> = emptyList(),
    val insights: InsightData = InsightData.EMPTY,
    val categories: List<Category> = emptyList(),
    /** Which category a row is in. Rebuilt with the payee rules. */
    val categoryOf: (Txn) -> Long? = { null },
    /** Payee rules, keyed by [Payee.key]. */
    val payeeRules: Map<String, Long> = emptyMap()
) {
    fun categoryName(id: Long?): String? = id?.let { i -> categories.firstOrNull { it.id == i }?.name }
}

class Vm(private val app: Application) : AndroidViewModel(app) {

    val dao = PaisaDb.get(app).dao()
    val repo = Repo(app, dao)

    // A payee never changes once a message is stored, so it is worked out
    // once and kept, rather than on every database change.
    private val payeeCache = PayeeCache()

    /**
     * A message for the snackbar, tagged so the host can style success apart from
     * failure. [onAction] turns it into an offer rather than a notice - an Undo
     * behind a change that touched more rows than the one the user tapped.
     */
    data class SnackbarEvent(
        val message: String,
        val isError: Boolean = false,
        val actionLabel: String? = null,
        val onAction: (() -> Unit)? = null
    )

    private val _snackbarEvent = MutableStateFlow<SnackbarEvent?>(null)
    val snackbarEvent: StateFlow<SnackbarEvent?> = _snackbarEvent
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    val reviewList = dao.review().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val logs = dao.logs().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val subscriptions = dao.subscriptions().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val inactiveSubscriptions = dao.inactiveSubscriptions().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val budgets = dao.budgets().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val ignoreRules = dao.ignoreRules().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // The last successfully built screen state. Falling back to it (rather than
    // propagating) on a build failure below is what keeps one bad row from
    // taking down the whole app - this flow re-runs on every account, balance
    // and transaction change, more often than anything else in the process.
    private var lastGoodUi = UiState()

    private val categoryData: Flow<Pair<List<Category>, List<PayeeCategory>>> =
        combine(dao.categories(), dao.payeeCategories()) { c, r -> c to r }

    val ui: StateFlow<UiState> =
        combine(dao.accounts(), dao.allAsc(), dao.anchors(), dao.budgets(), categoryData) { accs, txns, anchors, budgets, cats ->
            try {
                build(accs, txns, anchors, budgets, cats.first, cats.second).also { lastGoodUi = it }
            } catch (e: Exception) {
                android.util.Log.w("PaisaVm", "build failed, keeping last known state", e)
                lastGoodUi
            }
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, UiState())

    // ---------------------------------------------------------------- activity list
    /**
     * What the Activity screen is narrowed to. Held here, not in the screen, so the
     * category drill-down on Home can open Activity with a filter already set.
     */
    private val _txnFilter = MutableStateFlow(TxnFilter())
    val txnFilter: StateFlow<TxnFilter> = _txnFilter

    fun setTxnFilter(f: TxnFilter) { _txnFilter.value = f }

    /**
     * The Activity list: the whole history, not a recent slice, narrowed by
     * [txnFilter]. Every row is already in memory for [ui], so this costs no extra
     * query; the grouping into days runs here, off the main thread, rather than in
     * the composable. mapLatest drops a stale pass when the next keystroke lands.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activity: StateFlow<ActivityState> =
        combine(dao.allAsc(), _txnFilter, dao.accounts(), categoryData) { txns, f, accs, cats ->
            ActivityInputs(txns, f, accs, cats.first, cats.second)
        }.mapLatest { a ->
            try {
                val resolver = CategoryResolver.from(a.rules, payeeCache)
                val rows = TxnSearch.apply(
                    a.txns, a.filter, a.accounts, resolver, payeeCache,
                    a.categories.associate { it.id to it.name }
                )
                // Jump-to-month offers every month in the history, not only the
                // ones the current filter left behind.
                val months = a.txns.asSequence().filter { !it.needsReview }
                    .map { Insights.monthStart(it.ts) }.distinct().sortedDescending().toList()
                TxnSearch.sections(rows).copy(months = months)
            } catch (e: Exception) {
                android.util.Log.w("PaisaVm", "activity build failed", e)
                ActivityState(loading = false)
            }
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, ActivityState())

    private data class ActivityInputs(
        val txns: List<Txn>,
        val filter: TxnFilter,
        val accounts: List<Account>,
        val categories: List<Category>,
        val rules: List<PayeeCategory>
    )

    init {
        // Any change the app makes to accounts, balances or transactions lands in
        // [ui]. Mirroring that into both widgets keeps them from disagreeing.
        //
        // collectLatest with a short settle delay coalesces a burst of writes
        // (importing a scan, resolving several review rows, one SMS that writes a
        // log row and trims it) into a single widget refresh once the dust
        // settles, instead of rebuilding both widgets once per write.
        viewModelScope.launch {
            ui.drop(1).collectLatest {
                kotlinx.coroutines.delay(WIDGET_REFRESH_SETTLE_MS)
                dev.piyush.paisa.widget.refreshBalanceWidget(app)
                dev.piyush.paisa.widget.AccountsWidgetProvider.notifyDataChanged(app)
            }
        }
        // A diagnostics file has done its job the moment it is shared. Clearing
        // the folder on every start stops old copies sitting in the cache.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { diagnosticsDir().listFiles()?.forEach { it.delete() } }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { repo.seedCategoriesOnce() }
                .onFailure { android.util.Log.w("PaisaVm", "category seed failed", it) }
        }
        // If the database had to be rebuilt from scratch because the phone's
        // Keystore could no longer open it, say so once. Discovered accounts and
        // transactions come back on the rescan; typed balances and review
        // corrections do not.
        if (PaisaDb.consumeRecoveryNotice(app)) {
            _snackbarEvent.value = SnackbarEvent(
                "This phone's secure storage was reset, so Paisa had to " +
                        "rebuild its database. Your accounts and recent transactions will " +
                        "come back from your SMS inbox, but balances you typed and review " +
                        "fixes you made were lost."
            )
        }
    }

    private fun build(
        accs: List<Account>,
        txns: List<Txn>,
        anchors: List<ManualAnchor>,
        budgets: List<Budget>,
        categories: List<Category>,
        rules: List<PayeeCategory>
    ): UiState {
        val resolver = CategoryResolver.from(rules, payeeCache)
        // The account rollup is shared with the home screen widget, so there is
        // exactly one answer to "how much is in my bank accounts".
        val p = Portfolio.compute(accs, txns, anchors)

        val now = System.currentTimeMillis()
        val ms = Insights.monthStart(now)
        val real = txns.filter { !it.needsReview }

        // Paying a credit card bill sends two messages: a DEBIT from the bank
        // and a CARD_PAYMENT on the card. The purchases that bill settles were
        // already counted as CARD_SPEND, so counting the bank debit as well
        // counted the same money twice and overstated the month. Those debits
        // only move money between the user's own accounts, so they are dropped.
        val monthTxns = real.filter { it.ts >= ms && it.amount != null }
        val spent = Insights.spendInPeriod(txns, accs, ms)
        val spentWeek = Insights.spendInPeriod(txns, accs, Insights.weekStart(now))

        return UiState(
            loading = false,
            banks = p.banks, cards = p.cards, wallets = p.wallets,
            totalInBanks = p.totalInBanks,
            anyBankUnknown = p.anyBankUnknown,
            totalCardOutstanding = p.totalCardOutstanding,
            txnCountThisMonth = monthTxns.count { it.kind != "CARD_STATEMENT" && it.kind != "BALANCE" },
            spentThisMonth = spent,
            spentThisWeek = spentWeek,
            monthlyBudget = budgets.firstOrNull { it.period == BUDGET_MONTHLY }
                ?.amount?.takeIf { it > 0 },
            reviewCount = txns.count { it.needsReview },
            allAccounts = accs,
            insights = Insights.compute(accs, txns, now, payeeCache, resolver),
            categories = categories,
            categoryOf = resolver::of,
            payeeRules = rules.associate { it.payeeKey to it.categoryId }
        )
    }

    /**
     * Reads the inbox once to learn which accounts and cards exist. It stores no old
     * transaction. Tracking starts from the newest message it saw.
     */
    fun discover() = viewModelScope.launch(Dispatchers.IO) {
        _scanning.value = true
        try {
            val r = repo.discoverAccounts()
            _snackbarEvent.value = SnackbarEvent(
                "Read ${r.read} messages. Found ${r.accounts} new accounts. Tracking starts now."
            )
        } catch (e: Exception) {
            _snackbarEvent.value = SnackbarEvent("Could not read messages: ${e.message}", isError = true)
        }
        _scanning.value = false
    }

    /**
     * Re-checks the inbox for anything a lost broadcast might have missed. Safe
     * to call on every app open - ingest()'s smsKey dedup makes it a no-op for
     * anything already recorded. Silent unless it finds something.
     */
    fun backfill() = viewModelScope.launch(Dispatchers.IO) {
        try {
            val r = repo.backfill()
            if (r.stored > 0) _snackbarEvent.value =
                SnackbarEvent("Found ${r.stored} transaction(s) the app missed earlier.")
        } catch (e: Exception) {
            android.util.Log.w("PaisaVm", "backfill failed", e)
        }
        // Foreign charges saved while the phone was offline, or before this version
        // could convert them, are priced here - every open, until each has a rate.
        try {
            repo.convertForeign()
        } catch (e: Exception) {
            android.util.Log.w("PaisaVm", "currency conversion failed", e)
        }
    }

    fun clearMsg() { _snackbarEvent.value = null }

    /**
     * Parses and stores one message typed or pasted in by hand, exactly like a
     * message that just arrived by SMS. For a bank message the app missed —
     * the phone was off, the app wasn't the default SMS app in time, and so on.
     */
    fun ingestManual(sender: String, body: String) = viewModelScope.launch(Dispatchers.IO) {
        // ingest() leaves no log row for a non-bank sender, so say why here.
        if (BankSenders.bankOf(sender) == null) {
            _snackbarEvent.value = SnackbarEvent("Sender not recognised as a bank.", isError = true)
            return@launch
        }
        val result = repo.ingest(sender, System.currentTimeMillis(), body)
        _snackbarEvent.value = when (result) {
            1 -> SnackbarEvent("Saved as a transaction.")
            2 -> SnackbarEvent("Saved, but needs review.")
            3 -> SnackbarEvent("Saved as a balance update.")
            else -> SnackbarEvent("Could not parse this message. See the log below for why.", isError = true)
        }
    }

    /** Clears every transaction recorded so far. Accounts, names and limits stay. */
    fun clearTransactions() = viewModelScope.launch(Dispatchers.IO) {
        dao.wipeTxns()
        _snackbarEvent.value = SnackbarEvent("All recorded transactions cleared.")
    }

    // ---------------------------------------------------------------- subscriptions
    /**
     * Marks one transaction as a recurring subscription, at the given interval.
     *
     * [name] is what the user says it is for. `payee` keeps the bank's own wording
     * regardless, so the record of what arrived is never overwritten by a label.
     *
     * The insert is guarded: `txnId` is uniquely indexed and Room's default
     * conflict strategy is ABORT, so marking the same transaction twice used to
     * throw on the IO dispatcher and take the app down.
     */
    fun markSubscription(t: Txn, intervalMonths: Int, name: String? = null) =
        viewModelScope.launch(Dispatchers.IO) {
            try {
                dao.addSubscription(
                    Subscription(
                        txnId = t.id,
                        payee = t.party ?: t.kind,
                        name = name?.trim()?.ifBlank { null },
                        amount = t.amount ?: 0.0,
                        intervalMonths = intervalMonths.coerceAtLeast(1),
                        startTs = t.ts,
                        createdTs = System.currentTimeMillis()
                    )
                )
                _snackbarEvent.value = SnackbarEvent("Marked as a subscription.")
            } catch (e: Exception) {
                _snackbarEvent.value =
                    SnackbarEvent("Could not mark this as a subscription: ${e.message}", isError = true)
            }
        }

    /** Says so, rather than failing an insert, when a transaction is already marked. */
    fun alreadyMarkedNote() {
        _snackbarEvent.value =
            SnackbarEvent("Already a subscription. Rename it under Setup, Subscriptions.")
    }

    /** Renames one subscription, leaving the bank's own wording in `payee` alone. */
    fun renameSubscription(s: Subscription, name: String?) = viewModelScope.launch(Dispatchers.IO) {
        try {
            dao.updateSubscription(s.copy(name = name?.trim()?.ifBlank { null }))
        } catch (e: Exception) {
            _snackbarEvent.value =
                SnackbarEvent("Could not rename this subscription: ${e.message}", isError = true)
        }
    }

    fun cancelSubscription(id: Long) = viewModelScope.launch(Dispatchers.IO) {
        dao.cancelSubscription(id)
    }

    /** Moves a cancelled subscription back into the active list, unchanged otherwise. */
    fun reactivateSubscription(id: Long) = viewModelScope.launch(Dispatchers.IO) {
        dao.reactivateSubscription(id)
    }

    // ---------------------------------------------------------------- currency
    /** That day's rate into rupees, or null when it could not be fetched. */
    suspend fun fetchRate(code: String, ts: Long): FxRates.RateQuote? = FxRates.fetch(code, ts)

    /**
     * Restates one transaction in [code] at [rate] rupees per unit, and rewrites its
     * rupee amount. Nothing else has to be told: balances, spend, budgets and the
     * widgets all read [Txn.amount] through [ui], which rebuilds on this write.
     *
     * A subscription marked on this payment snapshotted the old amount - the
     * printed dollars, counted as rupees - so it moves with the conversion.
     */
    fun changeCurrency(t: Txn, code: String, rate: Double?) = viewModelScope.launch(Dispatchers.IO) {
        try {
            val converted = Fx.convert(t, code, rate)
            dao.updateTxn(converted)
            val sub = dao.subscriptionForTxn(t.id)
            if (sub != null && converted.amount != null) {
                dao.updateSubscription(sub.copy(amount = converted.amount))
            }
            _snackbarEvent.value = SnackbarEvent(
                if (code == Fx.INR) "Set back to ${money(converted.amount)}."
                else "${Fx.format(code, converted.originalAmount)} is ${money(converted.amount)}.",
                actionLabel = "Undo",
                onAction = {
                    restore(listOf(t))
                    if (sub != null) viewModelScope.launch(Dispatchers.IO) { dao.updateSubscription(sub) }
                }
            )
        } catch (e: Exception) {
            _snackbarEvent.value =
                SnackbarEvent("Could not change the currency: ${e.message}", isError = true)
        }
    }

    // ---------------------------------------------------------------- budgets
    fun setBudget(period: String, amount: Double) = viewModelScope.launch(Dispatchers.IO) {
        try {
            dao.putBudget(Budget(period = period, amount = amount))
            _snackbarEvent.value =
                SnackbarEvent(if (amount > 0) "Budget saved." else "Budget turned off.")
        } catch (e: Exception) {
            _snackbarEvent.value = SnackbarEvent("Could not save the budget: ${e.message}", isError = true)
        }
    }

    fun clearLog() = viewModelScope.launch(Dispatchers.IO) {
        dao.wipeLog()
        _snackbarEvent.value = SnackbarEvent("Message log cleared.")
    }

    /** The one folder the FileProvider is allowed to hand out. */
    private fun diagnosticsDir(): java.io.File =
        java.io.File(app.cacheDir, "diagnostics").apply { mkdirs() }

    /**
     * Writes the log to a file and opens the share sheet, so it can be sent for
     * a fix.
     *
     * The file goes out redacted. [Redact] swaps every digit for a 9 and renames
     * the accounts, so the file still shows why a message did not parse without
     * showing anyone the balances, the card numbers or the amounts.
     */
    fun shareLog() = viewModelScope.launch(Dispatchers.IO) {
        try {
            // Older versions logged every SMS. Only bank messages leave the phone.
            val rows = dao.logsNow().filter { BankSenders.bankOf(it.sender) != null }
            val accs = dao.accountsNow()
            val redact = Redact(accs.map { it.id })
            val sb = StringBuilder()
            sb.appendLine("Paisa diagnostics")
            sb.appendLine("Digits are replaced with 9 and accounts are renamed on purpose.")
            sb.appendLine("accounts:")
            accs.forEach {
                val linked = it.linkedTo?.let { id -> redact.label(id) } ?: "none"
                sb.appendLine(
                    "  ${redact.label(it.id)} type=${it.type} card=${it.fromCard} " +
                            "linked=$linked hidden=${it.hidden}"
                )
            }
            sb.appendLine("messages (newest first):")
            val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ENGLISH)
            rows.forEach {
                sb.appendLine("---")
                sb.appendLine("${f.format(Date(it.ts))}  ${redact.clean(it.sender)}")
                sb.appendLine("OUTCOME: ${redact.clean(it.outcome)}")
                sb.appendLine(redact.clean(it.body))
            }
            val file = java.io.File(diagnosticsDir(), "paisa-diagnostics.txt")
            file.writeText(sb.toString())
            val uri = androidx.core.content.FileProvider.getUriForFile(
                app, "${app.packageName}.files", file
            )
            val i = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            // The share sheet covers the screen. Without this the app would read
            // that as the user leaving and lock itself behind them.
            AppLock.expectHandoff()
            app.startActivity(android.content.Intent.createChooser(i, "Share diagnostics")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            _snackbarEvent.value = SnackbarEvent("Could not share: ${e.message}", isError = true)
        }
    }

    /**
     * Writes every edit made to one account in Setup, as a single row write.
     *
     * Each field used to have a function of its own, and the screen called
     * several of them one after another. Every one copied the same Account it
     * was handed and wrote the whole row back, so whichever landed last erased
     * the others: renaming a credit card and changing its limit together kept
     * only one of the two changes, and the other silently vanished. One write
     * cannot lose half of itself.
     *
     * A debit card is a bank account with a parent, which is how the balance
     * engine folds its spending into the account the money really leaves. The
     * stored transaction kinds have to move with the type, because CARD_SPEND
     * and friends only count against a credit card and DEBIT/CREDIT only count
     * against everything else. Without the remap the account keeps its history
     * but stops counting it, and the balance goes quietly wrong.
     */
    fun saveAccount(
        a: Account,
        name: String,
        type: String,
        linkedTo: String?,
        creditLimit: Double?,
        hidden: Boolean
    ) = viewModelScope.launch(Dispatchers.IO) {
        val wasCard = a.type == TYPE_CARD
        val isCard = type == TYPE_CARD
        if (wasCard && !isCard) {
            dao.remapKind(a.id, "CARD_SPEND", "DEBIT")
            dao.remapKind(a.id, "CARD_PAYMENT", "CREDIT")
            dao.remapKind(a.id, "CARD_REFUND", "CREDIT")
        } else if (!wasCard && isCard) {
            dao.remapKind(a.id, "DEBIT", "CARD_SPEND")
            dao.remapKind(a.id, "CREDIT", "CARD_PAYMENT")
        }
        val saved = a.copy(
            name = name.trim().ifBlank { a.name },
            type = type,
            linkedTo = if (type == TYPE_BANK) linkedTo else null,
            creditLimit = if (isCard) creditLimit else null,
            hidden = hidden
        )
        dao.updateAccount(saved)
        _snackbarEvent.value = SnackbarEvent("Saved ${saved.name}.")
    }

    /** Adds an account the user typed in rather than one found in a message. */
    fun addAccount(
        bank: String, last4: String, type: String,
        name: String, creditLimit: Double?, linkedTo: String?
    ) = viewModelScope.launch(Dispatchers.IO) {
        val a = repo.addAccountManually(bank, last4, type, name, creditLimit, linkedTo)
        _snackbarEvent.value = SnackbarEvent("Added ${a.name}.")
    }

    /**
     * Removes an account with everything recorded against it, and remembers the
     * deletion so the next message from that bank does not bring it back.
     */
    fun deleteAccount(a: Account) = viewModelScope.launch(Dispatchers.IO) {
        repo.deleteAccount(a)
        _snackbarEvent.value = SnackbarEvent("Deleted ${a.name} and its recorded activity.")
    }
    fun setBalance(a: Account, value: Double) = viewModelScope.launch(Dispatchers.IO) {
        dao.addAnchor(ManualAnchor(accountId = a.id, ts = System.currentTimeMillis(), balance = value))
    }

    /**
     * The user settling a review row themselves.
     *
     * A transfer still waiting on its bank becomes MANUALLY_POSTED, not POSTED:
     * POSTED promises the UTR it was confirmed by, and an initiation message has
     * none. Leaving it ORDINARY would be worse - a completion notice arriving later
     * would find nothing pending and could record the debit a second time.
     */
    fun resolve(t: Txn, accountId: String, kind: String, amount: Double) =
        viewModelScope.launch(Dispatchers.IO) {
            val status =
                if (t.status == STATUS_AWAITING_CONFIRMATION) STATUS_MANUALLY_POSTED
                else if (t.status == STATUS_UNMATCHED_CONFIRMATION) STATUS_ORDINARY
                else t.status
            dao.updateTxn(t.copy(
                accountId = accountId, kind = kind, amount = amount,
                needsReview = false, confidence = 1.0, ruleId = t.ruleId ?: "USER",
                status = status, transferRef = if (status == STATUS_MANUALLY_POSTED) null else t.transferRef
            ))
            dao.addLearned(Learned(
                senderTag = t.sender, signature = Signature.of(t.body),
                kind = kind, accountId = accountId
            ))
        }

    /**
     * Drops one transaction out of every list and balance without teaching the
     * app anything. For a one-off the parser got wrong, where the next message
     * of the same shape is perfectly likely to be real.
     *
     * A hide rather than a delete, here and everywhere below: the row carries the
     * `smsKey` fingerprint that stops [Repo.backfill] importing that message a
     * second time, so deleting it would hand the next inbox rescan a clean slate
     * and bring the transaction straight back.
     */
    fun remove(t: Txn) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateTxn(t.copy(excluded = true, needsReview = false))
        _snackbarEvent.value = SnackbarEvent(
            "Removed.",
            actionLabel = "Undo",
            onAction = { restore(listOf(t)) }
        )
    }

    /**
     * Marks a message as one that is not money moving, and remembers the shape of
     * it. Everything already recorded from the same template goes with it, and
     * the next one to arrive is skipped at ingest - see [PaisaDao.isIgnored].
     *
     * The rows are snapshotted whole rather than by id so an undo puts back
     * exactly what was there, `needsReview` included, instead of quietly
     * resolving a row that was still waiting in the review queue.
     */
    fun notATransaction(t: Txn) = viewModelScope.launch(Dispatchers.IO) {
        val sig = Signature.of(t.body)
        val ruleIsNew = !dao.isIgnored(t.sender, sig)
        if (ruleIsNew) {
            dao.addLearned(
                Learned(senderTag = t.sender, signature = sig, kind = IGNORE, accountId = "")
            )
        }
        val hidden = dao.txnsBySender(t.sender)
            .filter { !it.excluded && Signature.of(it.body) == sig }
        hidden.forEach { dao.updateTxn(it.copy(excluded = true, needsReview = false)) }

        val others = hidden.size - 1
        _snackbarEvent.value = SnackbarEvent(
            if (others > 0)
                "Removed, along with $others similar ${if (others == 1) "message" else "messages"}. " +
                        "New ones will be skipped."
            else "Removed. Messages like this one will be skipped from now on.",
            actionLabel = "Undo",
            onAction = { restore(hidden, if (ruleIsNew) t.sender to sig else null) }
        )
    }

    /**
     * Forgets a rule and brings back what it hid, so the ignored-messages list is
     * a real way out and not just a record of what was done.
     */
    fun deleteIgnoreRule(rule: Learned) = viewModelScope.launch(Dispatchers.IO) {
        dao.deleteLearned(rule.id)
        dao.txnsBySender(rule.senderTag)
            .filter { it.excluded && Signature.of(it.body) == rule.signature }
            .forEach { dao.updateTxn(it.copy(excluded = false)) }
        _snackbarEvent.value = SnackbarEvent("Rule removed. Messages like it count again.")
    }

    // ---------------------------------------------------------------- categories
    /** The payee [t] would share a rule with, or null when none could be read. */
    fun payeeOf(t: Txn): Payee? = payeeCache.of(t)

    /**
     * Puts [t] in [categoryId] (null = no category).
     *
     * With [forPayee], the choice becomes the payee's rule and this row follows it,
     * so every past and future payment to them moves together. Without it only
     * this row changes; taking one row out of a payee's rule stores
     * [TxnFilter.UNCATEGORIZED] on it, because a plain null would fall straight
     * back to the rule.
     */
    fun setCategory(t: Txn, categoryId: Long?, forPayee: Boolean) =
        viewModelScope.launch(Dispatchers.IO) {
            val key = if (forPayee) payeeCache.of(t)?.key else null
            val prevRow = t.categoryId
            val prevRule = key?.let { dao.payeeCategory(it) }
            try {
                if (key != null) {
                    if (categoryId == null) dao.deletePayeeCategory(key)
                    else dao.putPayeeCategory(PayeeCategory(key, categoryId))
                    dao.setTxnCategory(t.id, null)
                } else {
                    val ruled = payeeCache.of(t)?.key?.let { dao.payeeCategory(it) } != null
                    dao.setTxnCategory(
                        t.id,
                        categoryId ?: if (ruled) TxnFilter.UNCATEGORIZED else null
                    )
                }
            } catch (e: Exception) {
                _snackbarEvent.value =
                    SnackbarEvent("Could not set the category: ${e.message}", isError = true)
                return@launch
            }

            val name = categoryId?.let { id -> ui.value.categoryName(id) }
            val who = payeeCache.of(t)?.name
            val msg = when {
                key != null && categoryId != null -> "Everything from $who is now in $name."
                key != null -> "Everything from $who is uncategorised now."
                categoryId != null -> "Moved to $name."
                else -> "Category removed."
            }
            _snackbarEvent.value = SnackbarEvent(msg, actionLabel = "Undo", onAction = {
                viewModelScope.launch(Dispatchers.IO) {
                    if (key != null) {
                        if (prevRule == null) dao.deletePayeeCategory(key) else dao.putPayeeCategory(prevRule)
                    }
                    dao.setTxnCategory(t.id, prevRow)
                }
            })
        }

    /** Adds a category at the end of the list. Names are unique, ignoring case. */
    fun addCategory(name: String) = viewModelScope.launch(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isEmpty()) return@launch
        if (ui.value.categories.any { it.name.equals(clean, ignoreCase = true) }) {
            _snackbarEvent.value = SnackbarEvent("\"$clean\" already exists.", isError = true)
            return@launch
        }
        val id = dao.addCategory(Category(name = clean, icon = "tag", sortOrder = dao.maxCategoryOrder() + 1))
        if (id == -1L) _snackbarEvent.value = SnackbarEvent("\"$clean\" already exists.", isError = true)
    }

    fun renameCategory(c: Category, name: String) = viewModelScope.launch(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isEmpty() || clean == c.name) return@launch
        if (ui.value.categories.any { it.id != c.id && it.name.equals(clean, ignoreCase = true) }) {
            _snackbarEvent.value = SnackbarEvent("\"$clean\" already exists.", isError = true)
            return@launch
        }
        try {
            dao.renameCategory(c.id, clean)
        } catch (e: Exception) {
            _snackbarEvent.value = SnackbarEvent("Could not rename: ${e.message}", isError = true)
        }
    }

    /** How many payee rules and single rows a delete would leave uncategorised. */
    suspend fun categoryUsage(id: Long): Pair<Int, Int> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        dao.payeeRuleCount(id) to dao.txnCategoryCount(id)
    }

    fun deleteCategory(c: Category) = viewModelScope.launch(Dispatchers.IO) {
        dao.deleteCategory(c.id)
        // A filter pointing at a category that is gone would show an empty list.
        if (_txnFilter.value.categoryId == c.id) _txnFilter.value = _txnFilter.value.copy(categoryId = null)
        _snackbarEvent.value = SnackbarEvent("Deleted \"${c.name}\".")
    }

    /** The drill-down for one category (null = uncategorised), kept current. */
    fun categoryDetail(categoryId: Long?): Flow<CategoryDetail> =
        combine(dao.allAsc(), dao.accounts(), dao.payeeCategories()) { txns, accs, rules ->
            Categories.detail(
                categoryId, accs, txns, System.currentTimeMillis(),
                CategoryResolver.from(rules, payeeCache), payeeCache
            )
        }.flowOn(Dispatchers.Default)

    /** Puts hidden rows back as they were, and drops the rule that hid them. */
    private fun restore(rows: List<Txn>, rule: Pair<String, String>? = null) =
        viewModelScope.launch(Dispatchers.IO) {
            rows.forEach { dao.updateTxn(it) }
            rule?.let { (sender, sig) ->
                dao.ignoreRulesNow().filter { it.senderTag == sender && it.signature == sig }
                    .forEach { dao.deleteLearned(it.id) }
            }
        }
}
