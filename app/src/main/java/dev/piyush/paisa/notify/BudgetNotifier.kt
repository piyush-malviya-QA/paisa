package dev.piyush.paisa.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dev.piyush.paisa.MainActivity
import dev.piyush.paisa.R

/**
 * The app's only notification: fired when spend for a period the user set a
 * budget for has crossed it. Fully local — nothing here reaches a server,
 * matching the rest of the app.
 */
object BudgetNotifier {
    const val CHANNEL_ID = "budget_alerts"
    private const val NOTIFICATION_ID = 1001

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Tells you when you go over a budget you set." }
        )
    }

    fun notifyOverBudget(context: Context, periodLabel: String, spent: Double, budget: Double) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        ensureChannel(context)

        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_budget)
            .setContentTitle("Over your $periodLabel budget")
            .setContentText(
                "You've spent ${dev.piyush.paisa.ui.money(spent)} against a budget of " +
                        dev.piyush.paisa.ui.money(budget) + "."
            )
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }
}
