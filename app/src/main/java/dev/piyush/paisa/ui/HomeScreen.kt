package dev.piyush.paisa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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

/**
 * Home used to repeat the Accounts tab: the same cards, over the same lists,
 * from the same state. It now answers what that tab cannot. Where the money
 * went, who received it, and whether this month is worse than the last one.
 *
 * Nothing here needs spending categories. The two axes are time and payee, and
 * the stored bank messages already carry both.
 *
 * Every section below hides itself until it has enough data to be honest. On a
 * fresh install only the payee and cash flow sections can say anything, so only
 * those appear; the rest fill in as more months of history arrive.
 */
@Composable
fun HomeScreen(ui: UiState, onGoReview: () -> Unit, onOpenCategory: (Long?) -> Unit = {}) {
    if (ui.allAccounts.isEmpty()) {
        EmptyState(
            Icons.Default.Insights,
            "Nothing to show yet",
            "Open Setup and tap “Find my accounts”. Paisa reads your inbox once to see what you have."
        )
        return
    }

    val ins = ui.insights
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { HeroBalance(ui) }
        if (ui.cards.isNotEmpty()) item { CardOutstandingCard(ui) }
        if (ui.reviewCount > 0) item { ReviewBanner(ui.reviewCount, onGoReview) }

        if (ins.hasData) {
            item { MonthPulse(ins, ui.monthlyBudget) }
            if (ins.hasLastMonth) item { TrendCard(ins) }
            if (ins.anyCategorised && ins.byCategory.isNotEmpty()) {
                item { WhereItWentCard(ins, ui, onOpenCategory) }
                if (ins.hasLastMonth && ins.categoryMovers.isNotEmpty()) {
                    item { CategoryMoversCard(ins, ui, onOpenCategory) }
                }
            } else if (!ins.anyCategorised && ins.spendThisMonth > 0 && ui.categories.isNotEmpty()) {
                item { CategoryHintCard() }
            }
            if (ins.topPayees.isNotEmpty()) item { TopPayeesCard(ins) }
            if (ins.hasLastMonth && ins.movers.isNotEmpty()) item { MoversCard(ins) }
            if (ins.repeats.isNotEmpty()) item { RepeatsCard(ins) }
            if (ins.topSources.isNotEmpty()) item { SourcesCard(ins) }
            if (ins.months.size >= 2) item { MonthsCard(ins) }
            if (ins.newPayees.isNotEmpty() && ins.monthsWithData >= 2) item { NewPayeesCard(ins) }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

/** The one number the app exists to show. */
@Composable
fun HeroBalance(ui: UiState) {
    val cs = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cs.primaryContainer
    ) {
        Box(
            Modifier.background(
                Brush.linearGradient(
                    listOf(
                        cs.primaryContainer,
                        cs.primaryContainer.copy(alpha = 0.55f).compositeOver(cs.surface)
                    )
                )
            )
        ) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    "In bank accounts",
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onPrimaryContainer.copy(alpha = 0.75f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    maskedMoney(ui.totalInBanks),
                    style = MaterialTheme.typography.displaySmall,
                    color = cs.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (ui.anyBankUnknown) Icons.Default.ErrorOutline
                        else Icons.Default.CheckCircleOutline,
                        null,
                        Modifier.size(15.dp),
                        tint = cs.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (ui.anyBankUnknown)
                            "Some accounts still need a balance"
                        else "Across ${ui.banks.size} " +
                                if (ui.banks.size == 1) "account" else "accounts",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                }

                if (ui.banks.isNotEmpty()) {
                    HorizontalDivider(
                        Modifier.padding(vertical = 14.dp),
                        color = cs.onPrimaryContainer.copy(alpha = 0.15f)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ui.banks.forEach { row ->
                            val a = row.account
                            val s = row.snap
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Monogram(
                                    name = a.bank,
                                    tint = cs.onPrimaryContainer,
                                    container = cs.onPrimaryContainer.copy(alpha = 0.12f),
                                    size = 32.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        a.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = cs.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "•••• ${a.last4}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        maskedMoney(s.balance),
                                        style = MaterialTheme.typography.titleSmall
                                            .copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.SemiBold,
                                        color = cs.onPrimaryContainer,
                                        maxLines = 1
                                    )
                                    if (s.status != BalStatus.CONFIRMED) {
                                        Text(
                                            if (s.status == BalStatus.ESTIMATED) "estimated" else "needs balance",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onPrimaryContainer.copy(alpha = 0.8f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * What's owed on credit cards, kept separate from the bank total above. Laid
 * out the same way [HeroBalance] lists bank accounts: a total up top, then
 * every card broken out below with its own outstanding and credit limit,
 * rather than one number hiding how it splits across cards.
 */
@Composable
fun CardOutstandingCard(ui: UiState) {
    val cs = MaterialTheme.colorScheme
    val m = moneyColors
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CreditCard, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Card outstanding",
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.onSurfaceVariant
                    )
                    Text(
                        "Across ${ui.cards.size} " + if (ui.cards.size == 1) "card" else "cards",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
                Text(
                    maskedMoney(ui.totalCardOutstanding),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface
                )
            }

            HorizontalDivider(
                Modifier.padding(vertical = 14.dp),
                color = cs.outlineVariant
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ui.cards.forEach { row ->
                    val a = row.account
                    val s = row.snap
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Monogram(
                            name = a.bank,
                            tint = m.negative,
                            container = m.negativeContainer,
                            size = 32.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                a.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "•••• ${a.last4}",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                maskedMoney(s.balance),
                                style = MaterialTheme.typography.titleSmall
                                    .copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                when {
                                    a.creditLimit != null -> "of ${maskedMoney(a.creditLimit)}"
                                    s.status == BalStatus.ESTIMATED -> "estimated"
                                    s.status == BalStatus.NEEDS_BALANCE -> "needs balance"
                                    else -> "limit unknown"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReviewBanner(count: Int, onGoReview: () -> Unit) {
    val m = moneyColors
    Surface(
        Modifier.fillMaxWidth().clickable { onGoReview() },
        shape = MaterialTheme.shapes.medium,
        color = m.cautionContainer
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.HelpOutline, null, tint = m.caution)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (count == 1) "1 message needs review"
                    else "$count messages need review",
                    style = MaterialTheme.typography.titleSmall,
                    color = m.caution
                )
                Text(
                    "Fix one and the app remembers it",
                    style = MaterialTheme.typography.bodySmall,
                    color = m.caution
                )
            }
            Icon(Icons.Default.ChevronRight, null, tint = m.caution)
        }
    }
}

// -------------------------------------------------------------- home sections

/** The frame every insight sits in, so the column reads as one thing. */
@Composable
private fun InsightCard(
    title: String,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title.uppercase(),
                    Modifier.weight(1f).heading(),
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 1.2.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (trailing != null) {
                    Text(
                        trailing,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun Footnote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun percent(v: Double): String = "${kotlin.math.round(v * 100).toInt()}%"

/** Out, in, net, and how that compares with the same days of last month. */
@Composable
private fun MonthPulse(ins: InsightData, monthlyBudget: Double?) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    val base = ins.spendSameDaysLastMonth
    val diff = ins.spendThisMonth - base
    val overBudget = monthlyBudget != null && ins.spendThisMonth > monthlyBudget

    InsightCard("This month", "day ${ins.dayOfMonth} of ${ins.daysThisMonth}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (monthlyBudget != null)
                    "${money(ins.spendThisMonth, show)} / ${money(monthlyBudget, show)}"
                else money(ins.spendThisMonth, show),
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineMedium,
                color = when {
                    monthlyBudget == null -> m.negative
                    overBudget -> m.negative
                    else -> m.positive
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (ins.hasLastMonth && base > 0) {
                val up = diff >= 0
                DeltaPill(
                    (if (up) "+" else "") + percent(diff / base),
                    if (up) m.negative else m.positive,
                    if (up) m.negativeContainer else m.positiveContainer
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Footnote(
            when {
                monthlyBudget != null && overBudget ->
                    "${money(ins.spendThisMonth - monthlyBudget, show)} over your monthly budget"
                monthlyBudget != null ->
                    "${money(monthlyBudget - ins.spendThisMonth, show)} left of your monthly budget"
                ins.hasLastMonth && base > 0 ->
                    "Against ${money(base, show)} by this day last month"
                else -> "Money out so far"
            }
        )

        Spacer(Modifier.height(14.dp))
        val out = ins.spendThisMonth
        val income = ins.incomeThisMonth
        val whole = out + income
        SplitBar(
            segments = listOf(
                SplitSegment(if (whole > 0) (out / whole).toFloat() else 0f, m.negative, hatched = true),
                SplitSegment(if (whole > 0) (income / whole).toFloat() else 0f, m.positive)
            ),
            track = MaterialTheme.colorScheme.surfaceContainerHigh,
            description = "Out ${money(out, show)}. In ${money(income, show)}."
        )
        Spacer(Modifier.height(10.dp))
        Row {
            Column(Modifier.weight(1f)) {
                LegendDot(m.negative, "Out")
                Text(money(out, show), style = numberStyle, color = m.negative)
            }
            Column(Modifier.weight(1f)) {
                LegendDot(m.positive, "In")
                Text(money(income, show), style = numberStyle, color = m.positive)
            }
            Column(Modifier.weight(1f)) {
                LegendDot(MaterialTheme.colorScheme.onSurfaceVariant, "Net")
                val net = income - out
                Text(
                    (if (net >= 0) "+" else "") + money(net, show),
                    style = numberStyle,
                    color = if (net >= 0) m.positive else m.negative
                )
            }
        }

        val extras = buildList {
            ins.projectedMonthEnd?.let { add("On this pace the month ends at ${money(it, show)}.") }
            if (ins.noSpendDays > 0) {
                add(
                    if (ins.noSpendDays == 1) "1 day with no spending."
                    else "${ins.noSpendDays} days with no spending."
                )
            }
            ins.biggest?.let { b ->
                add("Biggest single payment ${money(b.amount, show)} on ${fmtDay.format(Date(b.ts))}.")
            }
            // Card bill payments and transfers between the user's own accounts are
            // both money that never left, so the wording covers both rather than
            // naming card bills, which it no longer only counts.
            if (ins.internalTransfersExcluded > 0) {
                add(
                    if (ins.internalTransfersExcluded == 1)
                        "1 move between your own accounts left out, so it is not counted twice."
                    else "${ins.internalTransfersExcluded} moves between your own accounts left " +
                            "out, so they are not counted twice."
                )
            }
        }
        if (extras.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            extras.forEach { Footnote(it) }
        }
    }
}

/** This month's running spend over last month's, once there is a last month. */
@Composable
private fun TrendCard(ins: InsightData) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    val faded = MaterialTheme.colorScheme.onSurfaceVariant

    val ahead = ins.spendThisMonth - ins.spendSameDaysLastMonth
    InsightCard("Spending curve", "vs last month") {
        DualLine(
            current = ins.cumulativeThis,
            previous = ins.cumulativeLast,
            span = ins.daysThisMonth,
            currentColor = m.negative,
            previousColor = faded,
            description = "Running spend. This month ${money(ins.spendThisMonth, show)}. " +
                    "Last month ended at ${money(ins.spendLastMonthFull, show)}."
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            LegendDot(m.negative, "This month")
            LegendDot(faded, "Last month")
        }
        Spacer(Modifier.height(8.dp))
        Footnote(
            if (ahead >= 0) "${money(ahead, show)} ahead of last month at this point."
            else "${money(-ahead, show)} behind last month at this point."
        )
    }
}

@Composable
private fun PayeeRow(name: String, value: String, share: Float, sub: String?, color: Color) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(value, style = numberStyle, color = color)
        }
        Spacer(Modifier.height(6.dp))
        RankBar(share, color, MaterialTheme.colorScheme.surfaceContainerHigh)
        if (sub != null) {
            Spacer(Modifier.height(4.dp))
            Footnote(sub)
        }
    }
}

/** This month's spending by category. Uncategorised is shown, not hidden. */
@Composable
private fun WhereItWentCard(ins: InsightData, ui: UiState, onOpen: (Long?) -> Unit) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    val peak = ins.byCategory.maxOf { it.total }
    InsightCard("Where it went", "this month") {
        ins.byCategory.take(7).forEach { c ->
            val cat = ui.categories.firstOrNull { it.id == c.categoryId }
            val none = c.categoryId == null
            CategoryRow(
                icon = if (none) Icons.Default.HelpOutline else categoryIcon(cat?.icon),
                name = if (none) "Uncategorised" else cat?.name ?: "Category",
                value = money(c.total, show),
                share = if (peak > 0) (c.total / peak).toFloat() else 0f,
                sub = if (c.count == 1) "1 payment" else "${c.count} payments",
                color = if (none) MaterialTheme.colorScheme.outline else m.negative,
                onClick = { onOpen(c.categoryId) }
            )
        }
        if (ins.byCategory.size > 7) {
            Footnote("${ins.byCategory.size - 7} more categories with smaller amounts.")
        }
        Spacer(Modifier.height(6.dp))
        Footnote(
            if (ins.categoryCoverage >= 0.995) "Everything this month has a category."
            else "${percent(ins.categoryCoverage)} of this month's spending has a category. " +
                    "Long-press a transaction in Activity to set one."
        )
    }
}

@Composable
private fun CategoryRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    name: String,
    value: String,
    share: Float,
    sub: String,
    color: Color,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = "Open $name", role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name, Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Text(value, style = numberStyle, color = color)
            }
            Spacer(Modifier.height(6.dp))
            RankBar(share, color, MaterialTheme.colorScheme.surfaceContainerHigh)
            Spacer(Modifier.height(4.dp))
            Footnote(sub)
        }
    }
}

/** Categories that rose or fell against the same days of last month. */
@Composable
private fun CategoryMoversCard(ins: InsightData, ui: UiState, onOpen: (Long?) -> Unit) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    InsightCard("Category changes", "vs same days last month") {
        ins.categoryMovers.forEach { mv ->
            val up = mv.delta >= 0
            val tint = if (up) m.negative else m.positive
            val name = ui.categoryName(mv.categoryId) ?: "Category"
            Row(
                Modifier.fillMaxWidth()
                    .clickable(onClickLabel = "Open $name", role = Role.Button) { onOpen(mv.categoryId) }
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (up) Icons.AutoMirrored.Filled.TrendingUp
                    else Icons.AutoMirrored.Filled.TrendingDown,
                    if (up) "Spending up" else "Spending down",
                    Modifier.size(18.dp), tint = tint
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Footnote("${money(mv.before, show)} to ${money(mv.now, show)}")
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    (if (up) "+" else "-") + money(kotlin.math.abs(mv.delta), show),
                    style = numberStyle,
                    color = tint
                )
            }
        }
    }
}

/** Shown until the first category is set, so the feature can be found at all. */
@Composable
private fun CategoryHintCard() {
    InsightCard("Where it went") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Label, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(
                "Long-press a transaction in Activity and pick a category. " +
                        "Paisa remembers it for that payee.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

/** Who took the money this month. */
@Composable
private fun TopPayeesCard(ins: InsightData) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    val peak = ins.topPayees.maxOf { it.total }
    InsightCard("Top payees", "this month") {
        ins.topPayees.forEach { p ->
            PayeeRow(
                name = p.payee.name,
                value = money(p.total, show),
                share = if (peak > 0) (p.total / peak).toFloat() else 0f,
                sub = if (p.count > 1)
                    "${p.count} payments, last on ${fmtDay.format(Date(p.lastTs))}"
                else fmtDay.format(Date(p.lastTs)),
                color = m.negative
            )
        }
        Spacer(Modifier.height(6.dp))
        Footnote(
            "Top five took ${percent(ins.concentrationShare)} of what you spent."
        )
        if (ins.payeeCoverage < 0.95) {
            Footnote(
                "Names cover ${percent(ins.payeeCoverage)} of the spending. " +
                        "Some banks never say who was paid."
            )
        }
    }
}

/** The same payee in both months, so a rise or a fall is visible. */
@Composable
private fun MoversCard(ins: InsightData) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    InsightCard("Biggest changes", "vs last month") {
        ins.movers.forEach { mv ->
            val up = mv.delta >= 0
            val tint = if (up) m.negative else m.positive
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (up) Icons.AutoMirrored.Filled.TrendingUp
                    else Icons.AutoMirrored.Filled.TrendingDown,
                    if (up) "Spending up" else "Spending down",
                    Modifier.size(18.dp), tint = tint
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            mv.payee.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (up) "up" else "down",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Footnote("${money(mv.before, show)} to ${money(mv.now, show)}")
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    (if (up) "+" else "-") + money(kotlin.math.abs(mv.delta), show),
                    style = numberStyle,
                    color = tint
                )
            }
        }
    }
}

/** Payments that come back every month, found without any category. */
@Composable
private fun RepeatsCard(ins: InsightData) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    InsightCard("Repeat payments", "${ins.repeats.size}") {
        ins.repeats.take(5).forEach { r ->
            val missed = ins.missedRepeats.any { it.payee.key == r.payee.key }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    when {
                        missed -> Icons.Default.ErrorOutline
                        r.seenThisMonth -> Icons.Default.CheckCircleOutline
                        else -> Icons.Default.Autorenew
                    },
                    null,
                    Modifier.size(18.dp),
                    tint = when {
                        missed -> m.caution
                        r.seenThisMonth -> m.positive
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        r.payee.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Footnote(
                        when {
                            missed -> "Usually by day ${r.expectedDay}. " +
                                    "Last paid ${fmtDay.format(Date(r.lastTs))}."
                            r.seenThisMonth -> "Paid this month. Seen in ${r.monthsSeen} months."
                            else -> "Usually around day ${r.expectedDay}. " +
                                    "Seen in ${r.monthsSeen} months."
                        }
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(money(r.typical, show), style = numberStyle)
            }
        }
        Spacer(Modifier.height(6.dp))
        Footnote("Found from the same payee, a steady amount, and a monthly gap.")
    }
}

/** Where money came in from this month. */
@Composable
private fun SourcesCard(ins: InsightData) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    val peak = ins.topSources.maxOf { it.total }
    InsightCard("Who paid you", "this month") {
        ins.topSources.forEach { p ->
            PayeeRow(
                name = p.payee.name,
                value = money(p.total, show),
                share = if (peak > 0) (p.total / peak).toFloat() else 0f,
                sub = if (p.count > 1)
                    "${p.count} payments, last on ${fmtDay.format(Date(p.lastTs))}"
                else fmtDay.format(Date(p.lastTs)),
                color = m.positive
            )
        }
    }
}

@Composable
private fun MonthsCard(ins: InsightData) {
    val m = moneyColors
    val show = LocalAmountsVisible.current
    InsightCard("Month by month", "spending") {
        MonthBars(
            points = ins.months.map { it.label to it.spend },
            color = m.negative,
            track = MaterialTheme.colorScheme.surfaceContainerHigh,
            description = ins.months.joinToString(". ") {
                "${it.label}, out ${money(it.spend, show)}, in ${money(it.income, show)}"
            }
        )
    }
}

@Composable
private fun NewPayeesCard(ins: InsightData) {
    val show = LocalAmountsVisible.current
    InsightCard("New this month", "${ins.newPayees.size}") {
        ins.newPayees.forEach { p ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    p.payee.name,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                Text(money(p.total, show), style = numberStyle)
            }
        }
        Spacer(Modifier.height(6.dp))
        Footnote("Payees you had not paid before this month.")
    }
}

