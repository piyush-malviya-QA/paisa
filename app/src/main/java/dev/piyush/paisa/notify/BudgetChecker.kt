package dev.piyush.paisa.notify

import android.content.Context
import dev.piyush.paisa.data.BUDGET_MONTHLY
import dev.piyush.paisa.data.BUDGET_WEEKLY
import dev.piyush.paisa.data.Insights
import dev.piyush.paisa.data.PaisaDao

/**
 * Runs after every ingested transaction (see [dev.piyush.paisa.data.Repo.ingest],
 * the one place both the SMS receiver and manual entry funnel through) and
 * decides whether the user just crossed a budget they set. `notifiedAt` on the
 * [dev.piyush.paisa.data.Budget] row makes this idempotent: once it is within
 * the current period, further transactions in that same period stay quiet.
 */
object BudgetChecker {
    suspend fun checkAndNotify(context: Context, dao: PaisaDao) {
        val now = System.currentTimeMillis()
        val accs = dao.accountsNow()
        val txns = dao.allAscNow()

        check(context, dao, BUDGET_WEEKLY, "weekly", Insights.weekStart(now), accs, txns, now)
        check(context, dao, BUDGET_MONTHLY, "monthly", Insights.monthStart(now), accs, txns, now)
    }

    private suspend fun check(
        context: Context,
        dao: PaisaDao,
        period: String,
        label: String,
        periodStart: Long,
        accs: List<dev.piyush.paisa.data.Account>,
        txns: List<dev.piyush.paisa.data.Txn>,
        now: Long
    ) {
        val budget = dao.budget(period) ?: return
        if (budget.amount <= 0) return
        // Already notified for this period — do not fire again until a new one starts.
        if (budget.notifiedAt != null && budget.notifiedAt >= periodStart) return

        val spent = Insights.spendInPeriod(txns, accs, periodStart)
        if (spent <= budget.amount) return

        BudgetNotifier.notifyOverBudget(context, label, spent, budget.amount)
        dao.putBudget(budget.copy(notifiedAt = now))
    }
}
