@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import dev.piyush.paisa.data.*
import dev.piyush.paisa.security.AppLock
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun TxnScreen(vm: Vm, ui: UiState, onManageCategories: () -> Unit = {}) {
    val activity by vm.activity.collectAsState()
    val filter by vm.txnFilter.collectAsState()
    val subs by vm.subscriptions.collectAsState()
    val subscribedTxnIds = remember(subs) { subs.map { it.txnId }.toSet() }
    var menuTxn by remember { mutableStateOf<Txn?>(null) }
    var markDialogTxn by remember { mutableStateOf<Txn?>(null) }
    var confirmIgnoreTxn by remember { mutableStateOf<Txn?>(null) }
    var currencyTxn by remember { mutableStateOf<Txn?>(null) }
    var categoryTxn by remember { mutableStateOf<Txn?>(null) }
    var showFilters by remember { mutableStateOf(false) }
    var showJump by remember { mutableStateOf(false) }
    val names = ui.allAccounts.associate { it.id to it.name }
    val listState = rememberLazyListState()

    // A new filter is a new list. Staying scrolled halfway down the old one would
    // land the user somewhere meaningless in the new one.
    LaunchedEffect(filter) { listState.scrollToItem(0) }

    menuTxn?.let { t ->
        TxnOptionsSheet(
            t = t,
            isSubscription = subscribedTxnIds.contains(t.id),
            categoryName = ui.categoryName(ui.categoryOf(t)),
            onDismiss = { menuTxn = null },
            onSetCategory = { menuTxn = null; categoryTxn = t },
            onMarkSubscription = {
                menuTxn = null
                // Opening the mark dialog on an already-marked row led to an insert
                // against a unique txnId index, which threw and took the app down.
                if (subscribedTxnIds.contains(t.id)) vm.alreadyMarkedNote()
                else markDialogTxn = t
            },
            onChangeCurrency = { menuTxn = null; currencyTxn = t },
            onRemove = { menuTxn = null; vm.remove(t) },
            onNotATransaction = { menuTxn = null; confirmIgnoreTxn = t }
        )
    }

    categoryTxn?.let { t ->
        CategoryPickerDialog(
            t = t,
            ui = ui,
            payee = remember(t) { vm.payeeOf(t) },
            onDismiss = { categoryTxn = null },
            onPick = { id, forPayee -> categoryTxn = null; vm.setCategory(t, id, forPayee) },
            onManage = { categoryTxn = null; onManageCategories() }
        )
    }

    if (showFilters) {
        TxnFilterDialog(
            initial = filter,
            ui = ui,
            onDismiss = { showFilters = false },
            onApply = { showFilters = false; vm.setTxnFilter(it) }
        )
    }

    if (showJump) {
        JumpToMonthDialog(
            months = activity.months,
            onDismiss = { showJump = false },
            onPick = { m ->
                showJump = false
                vm.setTxnFilter(filter.copy(fromTs = m, toTs = Insights.addMonths(m, 1)))
            }
        )
    }

    confirmIgnoreTxn?.let { t ->
        ConfirmDialog(
            title = "Not a transaction?",
            body = "Paisa will hide this, hide anything it already recorded from the " +
                    "same kind of message, and skip the next one ${t.sender} sends.\n\n" +
                    "You can undo this, or change your mind later under " +
                    "Setup, Ignored message types.\n\n${t.body}",
            confirmText = "Not a transaction",
            onDismiss = { confirmIgnoreTxn = null },
            onConfirm = { confirmIgnoreTxn = null; vm.notATransaction(t) }
        )
    }

    currencyTxn?.let { t ->
        // What the card's own limit says this cost: the drop from the message just
        // before it on the same card.
        var billed by remember(t) { mutableStateOf<Double?>(null) }
        LaunchedEffect(t) {
            billed = if (t.accountId == null) null else {
                val previous = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    vm.dao.previousOnAccount(t.accountId, t.ts)
                }
                Fx.chargedFromLimit(previous?.availableLimit, t.availableLimit)
            }
        }
        CurrencyDialog(
            t = t,
            billedByCard = billed,
            fetchRate = vm::fetchRate,
            onDismiss = { currencyTxn = null },
            onConfirm = { code, rate -> currencyTxn = null; vm.changeCurrency(t, code, rate) }
        )
    }

    markDialogTxn?.let { t ->
        MarkSubscriptionDialog(
            t = t,
            onDismiss = { markDialogTxn = null },
            onConfirm = { months, name ->
                vm.markSubscription(t, months, name); markDialogTxn = null
            }
        )
    }

    Column(Modifier.fillMaxSize()) {
        SearchBarRow(
            query = filter.query,
            refinements = refinementCount(filter),
            onQuery = { vm.setTxnFilter(filter.copy(query = it)) },
            onOpenFilters = { showFilters = true }
        )
        AccountFilterRow(ui, filter.accountId) { vm.setTxnFilter(filter.copy(accountId = it)) }
        if (filter.hasRefinements) {
            ActiveFilterChips(filter, ui) { vm.setTxnFilter(it) }
        }
        SummaryRow(
            activity = activity,
            filtered = !filter.isEmpty,
            canJump = activity.months.size > 1,
            onJump = { showJump = true },
            onClear = { vm.setTxnFilter(TxnFilter()) }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (activity.loading) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        if (activity.days.isEmpty()) {
            EmptyState(
                if (filter.isEmpty) Icons.Default.ReceiptLong else Icons.Default.SearchOff,
                if (filter.isEmpty) "Nothing here yet" else "No matches",
                when {
                    filter.isEmpty -> "New bank messages will appear here as they arrive."
                    filter.copy(accountId = null).isEmpty -> "No transactions for this account yet."
                    else -> "Nothing in your history matches. Try fewer filters."
                }
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            activity.days.forEach { section ->
                stickyHeader(key = section.day) { DayHeader(section.day, section.spent) }
                items(section.rows, key = { it.id }) { t ->
                    TxnRow(
                        t, names[t.accountId],
                        categoryName = ui.categoryName(ui.categoryOf(t)),
                        isSubscription = t.id in subscribedTxnIds,
                        onLongPress = { menuTxn = t }
                    )
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

/** How many filters beyond the text and the account chip are on. */
private fun refinementCount(f: TxnFilter): Int = listOf(
    f.categoryId != null,
    f.kinds.isNotEmpty(),
    f.fromTs != null || f.toTs != null,
    f.minAmount != null || f.maxAmount != null
).count { it }

@Composable
private fun SearchBarRow(
    query: String,
    refinements: Int,
    onQuery: (String) -> Unit,
    onOpenFilters: () -> Unit
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        Modifier.fillMaxWidth().padding(start = gutter, end = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { onQuery(it.take(60)) },
            modifier = Modifier.weight(1f),
            // One short line. singleLine only governs the typed text, so a longer
            // hint wrapped to two lines on a phone and made the whole bar tall.
            placeholder = { Text("Search", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Default.Close, "Clear search") }
                }
            },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() })
        )
        IconButton(onClick = onOpenFilters, modifier = Modifier.size(48.dp)) {
            if (refinements > 0) {
                BadgedBox(badge = { Badge { Text(refinements.toString()) } }) {
                    Icon(Icons.Default.FilterList, "Filters, $refinements on")
                }
            } else {
                Icon(Icons.Default.FilterList, "Filters")
            }
        }
    }
}

/** The filters that are on, each one a chip that turns it off. */
@Composable
private fun ActiveFilterChips(f: TxnFilter, ui: UiState, onChange: (TxnFilter) -> Unit) {
    val chips = buildList<Pair<String, TxnFilter>> {
        f.categoryId?.let { id ->
            val label = if (id == TxnFilter.UNCATEGORIZED) "Uncategorised"
            else ui.categoryName(id) ?: "Category"
            add(label to f.copy(categoryId = null))
        }
        if (f.kinds.isNotEmpty()) {
            add(f.kinds.sortedBy { it.ordinal }.joinToString(", ") { it.label } to f.copy(kinds = emptySet()))
        }
        if (f.fromTs != null || f.toTs != null) {
            add(dateRangeLabel(f.fromTs, f.toTs) to f.copy(fromTs = null, toTs = null))
        }
        if (f.minAmount != null || f.maxAmount != null) {
            val label = when {
                f.minAmount != null && f.maxAmount != null -> "${money(f.minAmount)}–${money(f.maxAmount)}"
                f.minAmount != null -> "≥ ${money(f.minAmount)}"
                else -> "≤ ${money(f.maxAmount)}"
            }
            add(label to f.copy(minAmount = null, maxAmount = null))
        }
    }
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = gutter),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(chips, key = { it.first }) { (label, without) ->
            InputChip(
                selected = true,
                onClick = { onChange(without) },
                label = { Text(label) },
                trailingIcon = { Icon(Icons.Default.Close, "Remove filter $label", Modifier.size(16.dp)) }
            )
        }
    }
}

private val fmtMonthYear = SimpleDateFormat("MMMM yyyy", Locale.getDefault())

/** "March 2026" for a whole calendar month, otherwise the two days. [to] is exclusive. */
internal fun dateRangeLabel(from: Long?, to: Long?): String {
    if (from != null && to != null && Insights.monthStart(from) == from && Insights.addMonths(from, 1) == to) {
        return fmtMonthYear.format(Date(from))
    }
    val end = to?.let { fmtDay.format(Date(it - 1)) }
    return when {
        from != null && end != null -> "${fmtDay.format(Date(from))} – $end"
        from != null -> "From ${fmtDay.format(Date(from))}"
        end != null -> "Until $end"
        else -> "Any time"
    }
}

@Composable
private fun SummaryRow(
    activity: ActivityState,
    filtered: Boolean,
    canJump: Boolean,
    onJump: () -> Unit,
    onClear: () -> Unit
) {
    if (activity.loading) return
    val visible = LocalAmountsVisible.current
    Row(
        Modifier.fillMaxWidth().padding(start = gutter, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val n = activity.count
        val what = if (n == 1) "1 transaction" else "$n transactions"
        Text(
            if (filtered && activity.spent > 0) "$what · ${money(activity.spent, visible)} spent" else what,
            Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (filtered) TextButton(onClick = onClear) { Text("Clear") }
        if (canJump) {
            TextButton(onClick = onJump) {
                Icon(Icons.Default.CalendarMonth, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Jump to month")
            }
        }
    }
}

/** Every month the history has anything in, newest first. Picking one filters to it. */
@Composable
private fun JumpToMonthDialog(months: List<Long>, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to month") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(months, key = { it }) { m ->
                    Text(
                        fmtMonthYear.format(Date(m)),
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.Button) { onPick(m) }
                            .heightIn(min = 48.dp)
                            .padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DayHeader(day: Long, out: Double) {
    val today = Insights.startOfDay(System.currentTimeMillis())
    val label = when (day) {
        today -> "Today"
        today - 86_400_000L -> "Yesterday"
        else -> fmtHeader.format(Date(day))
    }
    Row(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (out > 0) {
            Text(
                "-${money(out)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TxnRow(
    t: Txn,
    accountName: String?,
    categoryName: String? = null,
    isSubscription: Boolean = false,
    onLongPress: () -> Unit = {}
) {
    val m = moneyColors
    val minus = t.kind == "DEBIT" || t.kind == "CARD_SPEND"
    val tint = if (minus) m.negative else m.positive
    val container = if (minus) m.negativeContainer else m.positiveContainer
    val title = t.party ?: t.kind.lowercase().replace('_', ' ')
        .replaceFirstChar { it.uppercase() }

    Row(
        // Long-press is a sighted shortcut; the overflow button at the end of the row is
        // the real affordance. It used to be a combinedClickable with an empty onClick,
        // which told a screen reader every row was activatable and then did nothing on
        // activation — a raw long-press detector claims nothing it cannot honour.
        Modifier.fillMaxWidth()
            .pointerInput(onLongPress) {
                detectTapGestures(onLongPress = { onLongPress() })
            }
            .padding(horizontal = gutter, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(container),
            Alignment.Center
        ) {
            Icon(
                if (minus) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                null, Modifier.size(18.dp), tint = tint
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isSubscription) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Default.Autorenew, "Subscription",
                        Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                listOfNotNull(categoryName, accountName ?: "Unknown account", fmtTime.format(Date(t.ts)))
                    .joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        val sign = if (minus) "-" else "+"
        val figures = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum")
        val small = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
        when {
            t.currency == Fx.INR -> Text(sign + "₹" + amount(t.amount), style = figures, color = tint)
            // Still the printed foreign number, and still being counted as rupees.
            // Says so, rather than passing $23.60 off as ₹23.60.
            Fx.isUnconverted(t) -> Column(horizontalAlignment = Alignment.End) {
                Text(sign + Fx.format(t.currency, Fx.printed(t)), style = figures, color = tint)
                // Only while no rate could be fetched - the next SMS or app open retries.
                Text("not in ₹ yet", style = small, color = MaterialTheme.colorScheme.error)
            }
            else -> Column(horizontalAlignment = Alignment.End) {
                Text(sign + "₹" + amount(t.amount), style = figures, color = tint)
                Text(
                    Fx.format(t.currency, t.originalAmount), style = small,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // A visible equivalent to the long-press above — nothing else on this row hints
        // that holding it down does something.
        // 48dp, the minimum touch target — it was forced down to 32dp.
        IconButton(onClick = onLongPress, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Default.MoreVert, "More options",
                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** A rate as people write one: up to four decimals, no trailing zeros. */
private fun rateText(r: Double): String =
    String.format(Locale.ENGLISH, "%.4f", r).trimEnd('0').trimEnd('.')

/** A number typed into a money field, commas allowed. Null unless it is above zero. */
private fun positive(s: String): Double? =
    s.replace(",", "").trim().toDoubleOrNull()?.takeIf { it > 0 && !it.isInfinite() }

/**
 * Says which currency a transaction was really charged in, and what that came to in
 * rupees.
 *
 * The rate and the rupee total are two views of one number: typing either one
 * rewrites the other, so a user holding their card statement can type the ₹ figure
 * the bank actually billed and get its rate - forex markup and all - for free.
 * The live rate only ever pre-fills; it never overwrites what the user typed.
 */
@Composable
private fun CurrencyDialog(
    t: Txn,
    billedByCard: Double?,
    fetchRate: suspend (code: String, ts: Long) -> dev.piyush.paisa.net.FxRates.RateQuote?,
    onDismiss: () -> Unit,
    onConfirm: (code: String, rate: Double?) -> Unit
) {
    val printed = Fx.printed(t) ?: 0.0
    var code by remember {
        mutableStateOf(if (Fx.supported.any { it.code == t.currency }) t.currency else "USD")
    }
    var rateField by remember { mutableStateOf(t.fxRate?.let(::rateText).orEmpty()) }
    var inrField by remember {
        mutableStateOf(if (t.fxRate != null) String.format(Locale.ENGLISH, "%.2f", t.amount ?: 0.0) else "")
    }
    var fetching by remember { mutableStateOf(false) }
    var quote by remember { mutableStateOf<dev.piyush.paisa.net.FxRates.RateQuote?>(null) }
    var fetchFailed by remember { mutableStateOf(false) }

    fun setRate(r: String) {
        rateField = r
        inrField = positive(r)?.let { String.format(Locale.ENGLISH, "%.2f", printed * it) }.orEmpty()
    }
    fun setInr(v: String) {
        inrField = v
        rateField = positive(v)?.takeIf { printed > 0 }?.let { rateText(it / printed) }.orEmpty()
    }

    LaunchedEffect(code) {
        quote = null
        fetchFailed = false
        if (code == Fx.INR) return@LaunchedEffect
        // Picking a different currency makes whatever rate was there meaningless.
        if (code != t.currency || t.fxRate == null) setRate("")
        fetching = true
        val q = fetchRate(code, t.ts)
        fetching = false
        quote = q
        fetchFailed = q == null
        // Fills an empty field only. A rate the user already typed, or the one this
        // row was saved with, is theirs.
        if (q != null && rateField.isBlank()) setRate(rateText(q.rate))
    }

    // Taken from the rupee field when it holds a figure, at full precision, so a
    // total typed off a statement is saved to the paisa rather than re-derived
    // from a rate rounded to four places.
    val rate = positive(inrField)?.takeIf { printed > 0 }?.let { it / printed }
        ?: positive(rateField)
    val canSave = code == Fx.INR || (rate != null && printed > 0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change currency") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).animateContentSize()) {
                Text(t.party ?: "This transaction", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(14.dp))
                Text("Charged in", style = MaterialTheme.typography.labelLarge)
                LazyRow(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(Fx.supported, key = { it.code }) { c ->
                        FilterChip(
                            selected = code == c.code,
                            onClick = { code = c.code },
                            label = { Text(c.code) }
                        )
                    }
                }
                if (code == Fx.INR) {
                    Text(
                        "Counted as ${money(printed)}, the amount in the message.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    return@Column
                }
                Text(
                    "Amount charged: ${Fx.format(code, printed)}",
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = rateField,
                    onValueChange = { setRate(it.filter { ch -> ch.isDigit() || ch == '.' }.take(12)) },
                    label = { Text("Rate, ₹ per 1 $code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = inrField,
                    onValueChange = { setInr(it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(15)) },
                    label = { Text("In rupees") },
                    prefix = { Text("₹") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (canSave) onConfirm(code, rate) }),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                when {
                    fetching -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    quote != null -> Text(
                        "Market rate for ${quote!!.date}: ${rateText(quote!!.rate)} " +
                                "(European Central Bank). Your bank may have charged a " +
                                "little more - edit either field to match your statement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    fetchFailed -> Text(
                        "Couldn't fetch a rate. Type the rate, or the rupee amount from " +
                                "your statement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (billedByCard != null) {
                    Spacer(Modifier.height(8.dp))
                    AssistChip(
                        onClick = { setInr(String.format(Locale.ENGLISH, "%.2f", billedByCard)) },
                        label = { Text("Card limit dropped ${money(billedByCard)}, use this") },
                        leadingIcon = { Icon(Icons.Default.CreditCard, null, Modifier.size(18.dp)) }
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(code, if (code == Fx.INR) null else rate) }, enabled = canSave) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** The widest interval worth offering: ten years. Past that it is a typo, not a subscription. */
private const val MAX_INTERVAL_MONTHS = 120

/** Payee/amount snapshot plus a frequency pick — a preset, or every N months typed in directly. */
@Composable
private fun MarkSubscriptionDialog(
    t: Txn,
    onDismiss: () -> Unit,
    onConfirm: (months: Int, name: String) -> Unit
) {
    val presets = listOf(1 to "Monthly", 3 to "Quarterly", 12 to "Yearly")
    var customOpen by remember { mutableStateOf(false) }
    var preset by remember { mutableIntStateOf(1) }
    var customText by remember { mutableStateOf("") }

    // The interval is derived from what is on screen, never stored alongside it. It used to
    // be a separate `months` that only moved in the field's onValueChange, so picking a
    // preset and then reopening the custom field left the two disagreeing — the field read
    // 7 while a confirm still sent 1.
    val typed = customText.toIntOrNull()
    val customMonths = typed?.takeIf { it in 1..MAX_INTERVAL_MONTHS }
    val months = if (customOpen) customMonths else preset
    val customError = customOpen && customText.isNotBlank() && customMonths == null

    // Prefilled with the cleaned-up payee when the parser found one, and left blank
    // when it did not — never the raw "PAYTM*SWIGGY 8842119", which the user would
    // have to delete before typing.
    var nameText by remember { mutableStateOf(Payees.of(t)?.name.orEmpty()) }

    val keyboard = LocalSoftwareKeyboardController.current
    val customFocus = remember { FocusRequester() }
    val confirm = { months?.let { m -> onConfirm(m, nameText) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mark as a subscription") },
        text = {
            Column(
                // One animation for the whole panel, so opening the custom field grows the
                // dialog smoothly. An AnimatedVisibility around the field animated the child
                // while the dialog window resized in one step underneath it, which is what
                // made this jump.
                Modifier
                    .verticalScroll(rememberScrollState())
                    .animateContentSize()
            ) {
                Text(
                    "${t.party ?: "This payment"} · ${money(t.amount)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(14.dp))
                Text("What is this for?", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Updates as the name is typed, so a recognised service confirms
                    // itself with its own colour before the dialog is even confirmed.
                    BrandTile(nameText, Brands.match(nameText), size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = nameText,
                        onValueChange = { nameText = it.take(40) },
                        label = { Text("Name") },
                        placeholder = { Text("Netflix, Zomato…") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text("How often does it repeat?", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                Column(Modifier.selectableGroup()) {
                    presets.forEach { (n, label) ->
                        FrequencyChoice(
                            selected = !customOpen && preset == n,
                            label = label,
                            onSelect = { preset = n; customOpen = false; keyboard?.hide() }
                        )
                    }
                    FrequencyChoice(
                        selected = customOpen,
                        // Says what it is actually set to rather than a blank "Every _ months".
                        label = customMonths?.let { "Every $it months" } ?: "Every few months",
                        onSelect = { customOpen = true }
                    )
                }
                if (customOpen) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { v ->
                            // Whole numbers only: strip anything else as it is typed, and
                            // cap the length so the field cannot hold a nonsense interval.
                            customText = v.filter { it.isDigit() }.take(3)
                        },
                        label = { Text("Every how many months") },
                        isError = customError,
                        supportingText = {
                            Text(
                                if (customError) "Between 1 and $MAX_INTERVAL_MONTHS months."
                                else "For an interval the three choices above do not cover."
                            )
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { confirm() }),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(customFocus)
                    )
                    // Picking the custom option puts the cursor in the field it just
                    // revealed, instead of making the user tap a second time. The frame
                    // wait lets the field attach first; requesting focus before that throws.
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        runCatching { customFocus.requestFocus() }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { confirm() }, enabled = months != null) {
                Text("Mark as subscription")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/** One row of the frequency picker: a single choice, so a radio button and not a chip. */
@Composable
private fun FrequencyChoice(selected: Boolean, label: String, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun AccountFilterRow(ui: UiState, sel: String?, onSel: (String?) -> Unit) {
    val visible = ui.allAccounts.filter { it.linkedTo == null && !it.hidden }
    val rowScroll = rememberLazyListState()
    LazyRow(
        Modifier.fillMaxWidth().fadingEdges(rowScroll, horizontal = true),
        state = rowScroll,
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { FilterChip(sel == null, { onSel(null) }, { Text("All") }) }
        items(visible, key = { it.id }) { a ->
            FilterChip(sel == a.id, { onSel(a.id) }, { Text(a.name) })
        }
    }
}

/**
 * What can be done to one transaction. A dialog rather than a bottom sheet, to
 * match every other choice the app puts in front of the user.
 *
 * "Remove" and "Not a transaction" look alike and are not: the first drops this
 * row, the second teaches the app the shape of the message so the next one like
 * it never arrives as money. The subtitles carry that difference, because the
 * labels alone cannot.
 */
@Composable
private fun TxnOptionsSheet(
    t: Txn,
    isSubscription: Boolean,
    categoryName: String?,
    onDismiss: () -> Unit,
    onSetCategory: () -> Unit,
    onMarkSubscription: () -> Unit,
    onChangeCurrency: () -> Unit,
    onRemove: () -> Unit,
    onNotATransaction: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.party ?: "This transaction") },
        text = {
            Column {
                // Only spending has a "where it went".
                if (Insights.isSpend(t.kind)) {
                    OptionRow(
                        Icons.Default.Label,
                        if (categoryName == null) "Set category" else "Change category",
                        categoryName?.let { "In $it." } ?: "Group it with similar spending.",
                        onSetCategory
                    )
                }
                if (t.amount != null) {
                    OptionRow(
                        Icons.Default.CurrencyExchange,
                        "Change currency",
                        when {
                            t.currency == Fx.INR ->
                                "Charged in another currency? Convert it to rupees."
                            Fx.isUnconverted(t) ->
                                "${Fx.format(t.currency, Fx.printed(t))} is counted as rupees. Convert it."
                            else ->
                                "${Fx.format(t.currency, t.originalAmount)} → ${money(t.amount)} at ${rateText(t.fxRate!!)}."
                        },
                        onChangeCurrency
                    )
                }
                OptionRow(
                    Icons.Default.Autorenew,
                    if (isSubscription) "Already a subscription" else "Mark as a subscription",
                    "Track it as a recurring payment.",
                    onMarkSubscription
                )
                OptionRow(
                    Icons.Default.VisibilityOff,
                    "Remove this one",
                    "Takes it out of your lists and balances. Similar messages still count.",
                    onRemove
                )
                OptionRow(
                    Icons.Default.Block,
                    "Not a transaction",
                    "Also stops messages like this one being counted in future.",
                    onNotATransaction
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun OptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = title, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
