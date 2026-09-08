package dev.piyush.paisa.widget

import android.content.Context
import dev.piyush.paisa.data.AccountRow
import dev.piyush.paisa.data.Balance
import dev.piyush.paisa.data.ManualAnchor
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.Portfolio
import dev.piyush.paisa.data.Txn

/**
 * One-shot read for the home screen widget. Reuses [Portfolio.compute], the same
 * balance math the app screens use, so the widget can never disagree with the app.
 */
suspend fun loadPortfolio(context: Context): Portfolio {
    val dao = PaisaDb.get(context).dao()
    val accs = dao.accountsNow()
    val txns = mutableListOf<Txn>()
    val anchors = mutableListOf<ManualAnchor>()
    for (a in accs) {
        txns += dao.forAccountAsc(a.id)
        dao.latestAnchor(a.id)?.let { anchors += it }
    }
    return Portfolio.compute(accs, txns, anchors)
}

/** Every visible account as one flat, ordered list, for the widget's scrollable row. */
fun Portfolio.accountRows(): List<AccountRow> =
    (banks + cards + wallets).sortedWith(compareBy({ it.account.type }, { it.account.bank }, { it.account.last4 }))

/** Bank and wallet balances minus card outstanding. Shown only on the largest widget size. */
fun netWorthOf(portfolio: Portfolio): Double =
    Balance.round2(portfolio.totalInBanks - portfolio.totalCardOutstanding)
