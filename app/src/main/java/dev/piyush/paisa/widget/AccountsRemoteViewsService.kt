package dev.piyush.paisa.widget

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import dev.piyush.paisa.R
import dev.piyush.paisa.data.AccountRow
import dev.piyush.paisa.data.BalStatus
import dev.piyush.paisa.data.TYPE_CARD
import kotlinx.coroutines.runBlocking
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val GREEN = 0xFF1B7F4B.toInt()
private const val RED = 0xFFB3261E.toInt()
private const val AMBER = 0xFF8A6100.toInt()

class AccountsRemoteViewsService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        AccountsFactory(applicationContext, intent)
}

/**
 * Feeds one account row per list position. Which layout and how much detail per row
 * depends on [level] — chosen widget-wide by [AccountsWidgetProvider] from the widget's
 * live size, and re-read here on every data refresh.
 */
private class AccountsFactory(
    private val context: Context,
    intent: Intent
) : RemoteViewsService.RemoteViewsFactory {

    private val level = intent.getStringExtra(EXTRA_LEVEL)
        ?.let { runCatching { WidgetLevel.valueOf(it) }.getOrNull() } ?: WidgetLevel.DETAILED
    private var rows: List<AccountRow> = emptyList()
    private val tsFormat = SimpleDateFormat("dd MMM yy, HH:mm", Locale.getDefault())
    private val dayFormat = SimpleDateFormat("dd MMM", Locale.getDefault())

    override fun onCreate() {}
    override fun onDestroy() { rows = emptyList() }

    override fun onDataSetChanged() {
        rows = runBlocking { loadPortfolio(context).accountRows() }
    }

    override fun getCount() = rows.size
    override fun getViewTypeCount() = 2
    override fun getItemId(position: Int) = position.toLong()
    override fun hasStableIds() = true
    override fun getLoadingView(): RemoteViews? = null

    override fun getViewAt(position: Int): RemoteViews {
        val row = rows[position]
        val a = row.account
        val s = row.snap
        val isCard = a.type == TYPE_CARD
        val amountColor = if (isCard) RED else GREEN

        val rv = RemoteViews(
            context.packageName,
            if (level == WidgetLevel.COMPACT) R.layout.widget_row_compact else R.layout.widget_row_detailed
        )
        rv.setTextViewText(R.id.row_name, a.name)
        // Masked by default: the amount is behind the app lock. The colour
        // still says whether this row is money in (green) or owed (red). Shows
        // the real figure only if the user opted in via the Security screen.
        rv.setTextViewText(
            R.id.row_amount,
            when {
                s.balance == null -> "--"
                widgetShowsRealAmounts(context) -> dev.piyush.paisa.ui.money(s.balance)
                else -> WIDGET_MASK
            }
        )
        rv.setTextColor(R.id.row_amount, amountColor)

        if (level != WidgetLevel.COMPACT) {
            val (chipText, chipColor, chipBg) = when (s.status) {
                BalStatus.CONFIRMED -> Triple("Confirmed", GREEN, R.drawable.chip_bg_green)
                BalStatus.ESTIMATED -> Triple(
                    if (level == WidgetLevel.FULL && s.anchorTs != null)
                        "Estimated since ${dayFormat.format(Date(s.anchorTs))}"
                    else "Estimated",
                    AMBER, R.drawable.chip_bg_amber
                )
                BalStatus.NEEDS_BALANCE -> Triple("Needs balance", RED, R.drawable.chip_bg_red)
            }
            rv.setTextViewText(R.id.row_chip, chipText)
            rv.setTextColor(R.id.row_chip, chipColor)
            rv.setInt(R.id.row_chip, "setBackgroundResource", chipBg)

            val sub = when {
                isCard -> "outstanding"
                level == WidgetLevel.FULL && s.anchorTs != null -> "upd ${tsFormat.format(Date(s.anchorTs))}"
                else -> ""
            }
            rv.setTextViewText(R.id.row_sub, sub)
        }

        rv.setOnClickFillInIntent(R.id.row_root, Intent())
        return rv
    }
}
