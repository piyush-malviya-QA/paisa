package dev.piyush.paisa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.Repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Catches each new SMS as it arrives, so the app stays current without a scan. */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return

        // Multipart messages arrive as several parts of one message. Join them.
        val sender = msgs.firstOrNull()?.originatingAddress ?: return
        val ts = msgs.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        if (body.isBlank()) return

        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Repo(app, PaisaDb.get(app).dao()).ingest(sender, ts, body)
                // The balance just moved. Redraw the home screen widgets.
                dev.piyush.paisa.widget.refreshBalanceWidget(app)
                dev.piyush.paisa.widget.AccountsWidgetProvider.notifyDataChanged(app)
            } catch (e: Exception) {
                // Never let a bad message kill the receiver.
            } finally {
                pending.finish()
            }
        }
    }
}
