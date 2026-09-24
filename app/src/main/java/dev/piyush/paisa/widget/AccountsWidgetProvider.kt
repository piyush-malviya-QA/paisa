package dev.piyush.paisa.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import dev.piyush.paisa.MainActivity
import dev.piyush.paisa.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val ACTION_REFRESH = "dev.piyush.paisa.widget.ACTION_REFRESH"
private const val ACTION_REVEAL = "dev.piyush.paisa.widget.ACTION_REVEAL"
const val EXTRA_LEVEL = "level"

/**
 * How much a widget instance currently shows. Picked from its live size in
 * onAppWidgetOptionsChanged, so a bigger widget shows more real content instead of the
 * same content stretched over empty space. Carried to the RemoteViewsFactory on the
 * adapter Intent itself (see EXTRA_LEVEL) rather than stored, since a level change
 * always comes with a fresh adapter Intent anyway.
 */
enum class WidgetLevel { COMPACT, DETAILED, FULL }

private fun levelFor(minWidthDp: Int, minHeightDp: Int): WidgetLevel = when {
    minWidthDp < 190 -> WidgetLevel.COMPACT
    minWidthDp < 260 || minHeightDp < 250 -> WidgetLevel.DETAILED
    else -> WidgetLevel.FULL
}

class AccountsWidgetProvider : AppWidgetProvider() {

    // goAsync() may only be called once per onReceive() dispatch, so every entry point
    // below funnels through this single helper instead of calling it per widget id.
    override fun onUpdate(context: Context, mgr: AppWidgetManager, appWidgetIds: IntArray) {
        refreshAll(context, mgr, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, mgr: AppWidgetManager, appWidgetId: Int, newOptions: Bundle
    ) {
        refreshAll(context, mgr, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_REFRESH -> {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, AccountsWidgetProvider::class.java))
                refreshAll(context, mgr, ids)
            }
            ACTION_REVEAL -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        revealWidgets(context)
                    } catch (e: Throwable) {
                        // Never let a bad reveal kill the receiver.
                        android.util.Log.w("PaisaWidget", "reveal failed", e)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    private fun refreshAll(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                for (id in ids) updateOne(context, mgr, id)
            } catch (e: Throwable) {
                // Never let a bad account/balance reach kill the receiver.
                android.util.Log.w("PaisaWidget", "widget refresh failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun updateOne(context: Context, mgr: AppWidgetManager, id: Int) {
        val opts = mgr.getAppWidgetOptions(id)
        val minW = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
        val minH = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 250)
        val level = levelFor(minW, minH)

        val views = RemoteViews(context.packageName, R.layout.widget_accounts)

        if (level == WidgetLevel.FULL) {
            views.setViewVisibility(R.id.networth_row, View.VISIBLE)
            if (widgetShouldShowReal(context)) {
                val p = loadPortfolio(context)
                views.setTextViewText(R.id.networth_value, dev.piyush.paisa.ui.money(p.totalInBanks))
            } else {
                // Masked like every other figure on the widget. No portfolio read
                // here just to blank it out.
                views.setTextViewText(R.id.networth_value, WIDGET_MASK)
            }
        } else {
            views.setViewVisibility(R.id.networth_row, View.GONE)
        }

        // A unique intent per widget id (and level, so a resize starts a fresh factory
        // instead of reusing one built for the other row layout).
        val adapterIntent = Intent(context, AccountsRemoteViewsService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            putExtra(EXTRA_LEVEL, level.name)
            data = Uri.parse("paisa-widget://accounts/$id/${level.name}")
        }
        views.setRemoteAdapter(R.id.accounts_list, adapterIntent)
        views.setEmptyView(R.id.accounts_list, R.id.empty_view)

        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setPendingIntentTemplate(R.id.accounts_list, openApp)

        val refreshIntent = Intent(context, AccountsWidgetProvider::class.java).setAction(ACTION_REFRESH)
        val refreshPending = PendingIntent.getBroadcast(
            context, id, refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.refresh_btn, refreshPending)

        val revealIntent = Intent(context, AccountsWidgetProvider::class.java).setAction(ACTION_REVEAL)
        val revealPending = PendingIntent.getBroadcast(
            context, id + 1_000_000, revealIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.reveal_btn, revealPending)

        mgr.updateAppWidget(id, views)
        mgr.notifyAppWidgetViewDataChanged(id, R.id.accounts_list)
    }

    companion object {
        /** Called after any account, balance or transaction change so every placed widget catches up. */
        fun notifyDataChanged(context: Context) {
            context.sendBroadcast(Intent(context, AccountsWidgetProvider::class.java).setAction(ACTION_REFRESH))
        }
    }
}
