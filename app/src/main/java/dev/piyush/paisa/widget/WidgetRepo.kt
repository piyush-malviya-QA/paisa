package dev.piyush.paisa.widget

import android.content.Context
import dev.piyush.paisa.data.AccountRow
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.Portfolio

/**
 * Stands in for every figure a home screen widget would otherwise print.
 *
 * The widgets live outside the app lock, on a screen a handed-over phone shows
 * to anyone. They still say which accounts exist and whether each balance is
 * confirmed, estimated or missing, because none of that is sensitive; the
 * amounts are one tap inside the locked app.
 */
const val WIDGET_MASK = "••••"

private const val WIDGET_PREFS = "paisa_widget_prefs"
private const val KEY_SHOW_REAL = "showRealAmounts"

/**
 * Whether the user has opted in to real figures on the widget, accepting that
 * it is then visible before the phone is unlocked. Off by default — turning
 * it on is a deliberate, one-way-warned choice made from the Security screen.
 */
fun widgetShowsRealAmounts(context: Context): Boolean =
    context.applicationContext
        .getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_SHOW_REAL, false)

fun setWidgetShowsRealAmounts(context: Context, show: Boolean) {
    context.applicationContext
        .getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_SHOW_REAL, show).apply()
}

/**
 * One-shot read for the home screen widget. Reuses [Portfolio.compute], the same
 * balance math the app screens use, so the widget can never disagree with the app.
 *
 * Three queries, not one per account plus one per account for its anchor. The
 * widget refreshes on every account, balance or transaction change, so a scan
 * that grew with the number of accounts meant the whole database was reopened
 * and walked many times over on each refresh.
 */
suspend fun loadPortfolio(context: Context): Portfolio {
    val dao = PaisaDb.get(context).dao()
    return Portfolio.compute(dao.accountsNow(), dao.allAscNow(), dao.anchorsNow())
}

/** Every visible account as one flat, ordered list, for the widget's scrollable row. */
fun Portfolio.accountRows(): List<AccountRow> =
    (banks + cards + wallets).sortedWith(compareBy({ it.account.type }, { it.account.bank }, { it.account.last4 }))
