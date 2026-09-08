package dev.piyush.paisa.widget

import android.content.Context
import dev.piyush.paisa.data.Balance
import dev.piyush.paisa.data.ManualAnchor
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.TYPE_CARD
import dev.piyush.paisa.data.Txn
import dev.piyush.paisa.ui.AccountRow
import dev.piyush.paisa.ui.buildAccountRows

/**
 * One-shot read for the home screen widget. Reuses [buildAccountRows], the same balance
 * math the app screens use, so the widget can never disagree with the app.
 */
suspend fun loadWidgetRows(context: Context): List<AccountRow> {
    val dao = PaisaDb.get(context).dao()
    val accs = dao.accountsNow()
    val txns = mutableListOf<Txn>()
    val anchors = mutableListOf<ManualAnchor>()
    for (a in accs) {
        txns += dao.forAccountAsc(a.id)
        dao.latestAnchor(a.id)?.let { anchors += it }
    }
    return buildAccountRows(accs, txns, anchors)
        .sortedWith(compareBy({ it.account.type }, { it.account.bank }, { it.account.last4 }))
}

/** Bank and wallet balances minus card outstanding. Shown only on the largest widget size. */
fun netWorthOf(rows: List<AccountRow>): Double {
    val assets = rows.filter { it.account.type != TYPE_CARD }.mapNotNull { it.snap.balance }.sum()
    val owed = rows.filter { it.account.type == TYPE_CARD }.mapNotNull { it.snap.balance }.sum()
    return Balance.round2(assets - owed)
}
