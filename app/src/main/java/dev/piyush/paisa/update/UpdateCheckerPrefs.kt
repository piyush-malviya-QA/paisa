package dev.piyush.paisa.update

import android.content.Context

private const val UPDATE_PREFS = "paisa_update_prefs"
private const val KEY_ENABLED = "checkForUpdatesEnabled"

/**
 * Whether UpdateChecker.kt is allowed to run. Default on. Turning it off stops the
 * update check only: the app's one other network use, the exchange-rate lookup in
 * net/FxRates.kt, still runs when a card is charged in another currency.
 */
fun updateChecksEnabled(context: Context): Boolean =
    context.applicationContext
        .getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_ENABLED, true)

fun setUpdateChecksEnabled(context: Context, enabled: Boolean) {
    context.applicationContext
        .getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_ENABLED, enabled).apply()
}
