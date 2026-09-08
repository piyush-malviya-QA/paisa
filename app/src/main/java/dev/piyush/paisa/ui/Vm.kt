package dev.piyush.paisa.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.piyush.paisa.data.*
import dev.piyush.paisa.security.AppLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
    val reviewCount: Int = 0,
    val allAccounts: List<Account> = emptyList()
)

class Vm(private val app: Application) : AndroidViewModel(app) {

    val dao = PaisaDb.get(app).dao()
    val repo = Repo(app, dao)

    private val _scanMsg = MutableStateFlow<String?>(null)
    val scanMsg: StateFlow<String?> = _scanMsg
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    val reviewList = dao.review().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val commands = dao.bankCommands().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val logs = dao.logs().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recent = dao.recent(400).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val ui: StateFlow<UiState> =
        combine(dao.accounts(), dao.allAsc(), dao.anchors()) { accs, txns, anchors ->
            build(accs, txns, anchors)
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, UiState())

    init {
        // Any change the app makes to accounts, balances or transactions lands in
        // [ui]. Mirroring that into the widget keeps the two from disagreeing.
        viewModelScope.launch {
            ui.drop(1).collect { dev.piyush.paisa.widget.refreshBalanceWidget(app) }
        }
        // A diagnostics file has done its job the moment it is shared. Clearing
        // the folder on every start stops old copies sitting in the cache.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { diagnosticsDir().listFiles()?.forEach { it.delete() } }
        }
    }

    private fun monthStart(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun build(accs: List<Account>, txns: List<Txn>, anchors: List<ManualAnchor>): UiState {
        // The account rollup is shared with the home screen widget, so there is
        // exactly one answer to "how much is in my bank accounts".
        val p = Portfolio.compute(accs, txns, anchors)

        val ms = monthStart()
        val monthTxns = txns.filter { !it.needsReview && it.ts >= ms && it.amount != null }
        val spent = monthTxns.filter { it.kind == "DEBIT" || it.kind == "CARD_SPEND" }
            .sumOf { it.amount ?: 0.0 }

        return UiState(
            loading = false,
            banks = p.banks, cards = p.cards, wallets = p.wallets,
            totalInBanks = p.totalInBanks,
            anyBankUnknown = p.anyBankUnknown,
            totalCardOutstanding = p.totalCardOutstanding,
            txnCountThisMonth = monthTxns.count { it.kind != "CARD_STATEMENT" && it.kind != "BALANCE" },
            spentThisMonth = Balance.round2(spent),
            reviewCount = txns.count { it.needsReview },
            allAccounts = accs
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
            repo.seedAllCommands()
            _scanMsg.value = "Read ${r.read} messages. Found ${r.accounts} new accounts. " +
                    "Tracking starts now."
        } catch (e: Exception) {
            _scanMsg.value = "Could not read messages: ${e.message}"
        }
        _scanning.value = false
    }

    fun clearMsg() { _scanMsg.value = null }

    /** Clears every transaction recorded so far. Accounts, names and limits stay. */
    fun clearTransactions() = viewModelScope.launch(Dispatchers.IO) {
        dao.wipeTxns()
        _scanMsg.value = "All recorded transactions cleared."
    }

    // ---------------------------------------------------------------- balance enquiry
    /** Asks one bank for the balance of one account. Only ever from a user tap. */
    fun askBalance(a: Account, byCall: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        repo.seedCommandsFor(a.bank)
        val cmd = dao.bankCommand(a.bank)
        if (cmd == null) {
            _scanMsg.value = "No balance command saved for ${a.bank}. Add one in Setup."
            return@launch
        }
        repo.openBalanceRequest(a)
        val r = if (byCall) BalanceAsk.missedCall(app, cmd)
        else BalanceAsk.sendSms(app, cmd, a)
        _scanMsg.value = when (r) {
            is BalanceAsk.Result.Sent ->
                if (byCall) "Calling ${cmd.callNumber}. The bank will cut the call and text the balance."
                else "Sent \"${BalanceAsk.buildBody(cmd, a)}\" to ${cmd.smsTo}. The reply becomes the balance."
            is BalanceAsk.Result.Failed -> r.why
        }
    }

    /** Asks every bank that has at least one visible account. */
    fun askAllBalances(byCall: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        val accs = dao.accountsNow()
            .filter { !it.hidden && it.linkedTo == null && it.type == TYPE_BANK }
            .distinctBy { it.bank }
        if (accs.isEmpty()) { _scanMsg.value = "No bank accounts yet."; return@launch }
        for (a in accs) askBalance(a, byCall).join()
    }

    fun saveCommand(c: BankCommand) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateCommand(c)
    }

    /** Puts the shipped codes back, after I update them. */
    fun resetCodes() = viewModelScope.launch(Dispatchers.IO) {
        repo.resetCommands()
        _scanMsg.value = "Balance codes reset to the latest known values."
    }

    fun clearLog() = viewModelScope.launch(Dispatchers.IO) {
        dao.wipeLog()
        _scanMsg.value = "Message log cleared."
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
            val rows = dao.logsNow()
            val accs = dao.accountsNow()
            val cmds = dao.bankCommands().first()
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
            // Bank shortcodes and missed call numbers are published by the banks
            // themselves and ship with the app, so they say nothing about the user.
            sb.appendLine("codes:")
            cmds.forEach { sb.appendLine("  ${it.bank} sms='${it.smsBody}' to=${it.smsTo} call=${it.callNumber}") }
            sb.appendLine("messages (newest first):")
            val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ENGLISH)
            rows.forEach {
                sb.appendLine("---")
                sb.appendLine("${f.format(Date(it.ts))}  ${it.sender}")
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
            _scanMsg.value = "Could not share: ${e.message}"
        }
    }

    fun setHidden(a: Account, hidden: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(hidden = hidden))
    }

    fun rename(a: Account, name: String) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(name = name.trim().ifBlank { a.name }))
    }
    fun setLimit(a: Account, limit: Double?) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(creditLimit = limit))
    }
    fun setLink(a: Account, target: String?) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(linkedTo = target))
    }
    fun setType(a: Account, type: String) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(type = type))
    }

    /**
     * Changes what an account is: a bank account, a credit card, a debit card of
     * another account, or a wallet.
     *
     * A debit card is a bank account with a parent, which is how the balance
     * engine folds its spending into the account the money really leaves. The
     * stored transaction kinds have to move with the type, because CARD_SPEND and
     * friends only count against a credit card and DEBIT/CREDIT only count against
     * everything else. Without the remap the account keeps its history but stops
     * counting it, and the balance goes quietly wrong.
     */
    fun setAccountShape(a: Account, type: String, linkedTo: String?) =
        viewModelScope.launch(Dispatchers.IO) {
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
            dao.updateAccount(
                a.copy(
                    type = type,
                    linkedTo = if (type == TYPE_BANK) linkedTo else null,
                    creditLimit = if (isCard) a.creditLimit else null
                )
            )
        }

    /** Adds an account the user typed in rather than one found in a message. */
    fun addAccount(
        bank: String, last4: String, type: String,
        name: String, creditLimit: Double?, linkedTo: String?
    ) = viewModelScope.launch(Dispatchers.IO) {
        val a = repo.addAccountManually(bank, last4, type, name, creditLimit, linkedTo)
        _scanMsg.value = "Added ${a.name}."
    }

    /**
     * Removes an account with everything recorded against it, and remembers the
     * deletion so the next message from that bank does not bring it back.
     */
    fun deleteAccount(a: Account) = viewModelScope.launch(Dispatchers.IO) {
        repo.deleteAccount(a)
        _scanMsg.value = "Deleted ${a.name} and its recorded activity."
    }
    fun setBalance(a: Account, value: Double) = viewModelScope.launch(Dispatchers.IO) {
        dao.addAnchor(ManualAnchor(accountId = a.id, ts = System.currentTimeMillis(), balance = value))
    }

    fun resolve(t: Txn, accountId: String, kind: String, amount: Double) =
        viewModelScope.launch(Dispatchers.IO) {
            dao.updateTxn(t.copy(
                accountId = accountId, kind = kind, amount = amount,
                needsReview = false, confidence = 1.0, ruleId = t.ruleId ?: "USER"
            ))
            dao.addLearned(Learned(
                senderTag = t.sender, signature = signature(t.body),
                kind = kind, accountId = accountId
            ))
        }

    fun ignore(t: Txn) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateTxn(t.copy(excluded = true, needsReview = false))
    }

    private fun signature(body: String): String =
        body.replace(Regex("""\s+"""), " ")
            .replace(Regex("""(?<![A-Za-z])[\d][\d,.]*"""), "#")
            .take(90)
}
