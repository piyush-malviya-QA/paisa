package dev.piyush.paisa.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.piyush.paisa.data.*
import dev.piyush.paisa.widget.AccountsWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class AccountRow(val account: Account, val snap: Snapshot)

/**
 * Folds each linked debit card's transactions into its bank account, then computes a
 * snapshot per visible account. Shared by the app screens and the home screen widget,
 * so both always agree on a balance.
 */
fun buildAccountRows(accs: List<Account>, txns: List<Txn>, anchors: List<ManualAnchor>): List<AccountRow> {
    val effective = accs.associate { it.id to (it.linkedTo ?: it.id) }
    val grouped = HashMap<String, MutableList<Txn>>()
    for (t in txns) {
        if (t.needsReview) continue
        val id = t.accountId ?: continue
        val eff = effective[id] ?: id
        grouped.getOrPut(eff) { mutableListOf() }.add(t)
    }
    val lastAnchor = anchors.groupBy { it.accountId }
        .mapValues { e -> e.value.maxByOrNull { it.ts } }

    val visible = accs.filter { !it.hidden && it.linkedTo == null }
    return visible.map { a ->
        AccountRow(a, Balance.compute(a, grouped[a.id].orEmpty(), lastAnchor[a.id]))
    }
}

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

    private fun monthStart(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun build(accs: List<Account>, txns: List<Txn>, anchors: List<ManualAnchor>): UiState {
        val rows = buildAccountRows(accs, txns, anchors)

        val banks = rows.filter { it.account.type == TYPE_BANK }
        val cards = rows.filter { it.account.type == TYPE_CARD }
        val wallets = rows.filter { it.account.type == TYPE_FASTAG }

        val ms = monthStart()
        val monthTxns = txns.filter { !it.needsReview && it.ts >= ms && it.amount != null }
        val spent = monthTxns.filter { it.kind == "DEBIT" || it.kind == "CARD_SPEND" }
            .sumOf { it.amount ?: 0.0 }

        return UiState(
            loading = false,
            banks = banks, cards = cards, wallets = wallets,
            totalInBanks = banks.mapNotNull { it.snap.balance }.sum(),
            anyBankUnknown = banks.any { it.snap.balance == null },
            totalCardOutstanding = cards.mapNotNull { it.snap.balance }.sum(),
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
            AccountsWidgetProvider.notifyDataChanged(app)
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
        AccountsWidgetProvider.notifyDataChanged(app)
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

    /** Writes the log to a file and opens the share sheet, so it can be sent for a fix. */
    fun shareLog() = viewModelScope.launch(Dispatchers.IO) {
        try {
            val rows = dao.logsNow()
            val accs = dao.accountsNow()
            val cmds = dao.bankCommands().first()
            val sb = StringBuilder()
            sb.appendLine("Paisa diagnostics")
            sb.appendLine("accounts:")
            accs.forEach { sb.appendLine("  ${it.id} type=${it.type} card=${it.fromCard} linked=${it.linkedTo} hidden=${it.hidden}") }
            sb.appendLine("codes:")
            cmds.forEach { sb.appendLine("  ${it.bank} sms='${it.smsBody}' to=${it.smsTo} call=${it.callNumber}") }
            sb.appendLine("messages (newest first):")
            val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ENGLISH)
            rows.forEach {
                sb.appendLine("---")
                sb.appendLine("${f.format(Date(it.ts))}  ${it.sender}")
                sb.appendLine("OUTCOME: ${it.outcome}")
                sb.appendLine(it.body)
            }
            val file = java.io.File(app.cacheDir, "paisa-diagnostics.txt")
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
            app.startActivity(android.content.Intent.createChooser(i, "Share diagnostics")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            _scanMsg.value = "Could not share: ${e.message}"
        }
    }

    fun setHidden(a: Account, hidden: Boolean) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(hidden = hidden))
        AccountsWidgetProvider.notifyDataChanged(app)
    }

    fun rename(a: Account, name: String) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(name = name.trim().ifBlank { a.name }))
        AccountsWidgetProvider.notifyDataChanged(app)
    }
    fun setLimit(a: Account, limit: Double?) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(creditLimit = limit))
        AccountsWidgetProvider.notifyDataChanged(app)
    }
    fun setLink(a: Account, target: String?) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(linkedTo = target))
        AccountsWidgetProvider.notifyDataChanged(app)
    }
    fun setType(a: Account, type: String) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateAccount(a.copy(type = type))
        AccountsWidgetProvider.notifyDataChanged(app)
    }
    fun setBalance(a: Account, value: Double) = viewModelScope.launch(Dispatchers.IO) {
        dao.addAnchor(ManualAnchor(accountId = a.id, ts = System.currentTimeMillis(), balance = value))
        AccountsWidgetProvider.notifyDataChanged(app)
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
            AccountsWidgetProvider.notifyDataChanged(app)
        }

    fun ignore(t: Txn) = viewModelScope.launch(Dispatchers.IO) {
        dao.updateTxn(t.copy(excluded = true, needsReview = false))
        AccountsWidgetProvider.notifyDataChanged(app)
    }

    private fun signature(body: String): String =
        body.replace(Regex("""\s+"""), " ")
            .replace(Regex("""(?<![A-Za-z])[\d][\d,.]*"""), "#")
            .take(90)
}
