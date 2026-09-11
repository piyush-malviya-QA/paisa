package dev.piyush.paisa.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Fired once, [REVEAL_DURATION_MS] after a tap-to-reveal, purely to redraw
 * both widgets now that the reveal window has closed. It does no masking
 * logic itself — [widgetShouldShowReal] already goes back to false on its
 * own once the window passes; this receiver's only job is to ask for a
 * fresh render so that becomes visible instead of waiting for the next
 * account or transaction change.
 */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refreshBalanceWidget(context)
                AccountsWidgetProvider.notifyDataChanged(context)
            } finally {
                pending.finish()
            }
        }
    }
}
