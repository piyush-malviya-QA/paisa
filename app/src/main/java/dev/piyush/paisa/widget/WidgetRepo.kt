package dev.piyush.paisa.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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

private const val KEY_REVEALED_UNTIL = "revealedUntil"
const val REVEAL_DURATION_MS = 60_000L
private const val ACTION_WIDGET_TICK = "dev.piyush.paisa.widget.ACTION_WIDGET_TICK"

/**
 * Tap-to-reveal: off by default (dots), a tap on either widget shows real
 * figures for [REVEAL_DURATION_MS] and then falls back to dots on its own —
 * a self-expiring alternative to the persistent "always show" switch above,
 * which a phone handed over unlocked would otherwise leave open indefinitely.
 */
private fun revealedUntil(context: Context): Long =
    context.applicationContext
        .getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getLong(KEY_REVEALED_UNTIL, 0L)

private fun isWidgetRevealed(context: Context): Boolean =
    System.currentTimeMillis() < revealedUntil(context)

/** Either the persistent switch is on, or a tap-to-reveal window is still open. */
fun widgetShouldShowReal(context: Context): Boolean =
    widgetShowsRealAmounts(context) || isWidgetRevealed(context)

/**
 * Closes any open tap-to-reveal window immediately, so switching the persistent
 * "always show" setting off actually masks the widget right away instead of
 * leaving real figures up until a reveal tapped earlier happens to expire.
 * The caller is still responsible for redrawing the widgets afterwards.
 */
fun clearWidgetReveal(context: Context) {
    context.applicationContext
        .getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .edit().remove(KEY_REVEALED_UNTIL).apply()
    val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
    val intent = Intent(context, WidgetTickReceiver::class.java).setAction(ACTION_WIDGET_TICK)
    val pending = PendingIntent.getBroadcast(
        context, 0, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    am?.cancel(pending)
}

/**
 * Starts (or restarts) a reveal window, refreshes both widgets so the real
 * figures show immediately, and schedules the re-mask redraw for when it
 * expires. Called from both widgets' own reveal tap, so they always agree.
 */
suspend fun revealWidgets(context: Context) {
    context.applicationContext
        .getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .edit().putLong(KEY_REVEALED_UNTIL, System.currentTimeMillis() + REVEAL_DURATION_MS).apply()
    refreshBalanceWidget(context)
    AccountsWidgetProvider.notifyDataChanged(context)
    scheduleWidgetReMask(context)
}

/**
 * An inexact alarm is enough here — being a little late just means the
 * figures stay visible a few extra seconds, not a security boundary, and it
 * needs no special permission unlike an exact one.
 */
private fun scheduleWidgetReMask(context: Context, delayMs: Long = REVEAL_DURATION_MS) {
    val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
    val intent = Intent(context, WidgetTickReceiver::class.java).setAction(ACTION_WIDGET_TICK)
    val pending = PendingIntent.getBroadcast(
        context, 0, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    am.set(AlarmManager.RTC, System.currentTimeMillis() + delayMs, pending)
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
