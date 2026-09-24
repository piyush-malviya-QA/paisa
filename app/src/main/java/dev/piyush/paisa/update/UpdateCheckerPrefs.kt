package dev.piyush.paisa.update

import android.content.Context

private const val UPDATE_PREFS = "paisa_update_prefs"
private const val KEY_ENABLED = "checkForUpdatesEnabled"

/**
 * Whether UpdateChecker.kt is allowed to run. Default on; turning it off returns
 * the app to zero network activity, since it is the only caller of that module.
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
