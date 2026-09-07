package dev.piyush.paisa.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll

class BalanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BalanceWidget()
}

/**
 * Redraws every placed widget. Safe to call when none exist, and safe to call
 * often, so the app and the home screen never show different numbers.
 */
suspend fun refreshBalanceWidget(context: Context) {
    try {
        BalanceWidget().updateAll(context)
    } catch (e: Throwable) {
        // No widget placed, or the host refused. Never break the caller.
        android.util.Log.w("PaisaWidget", "could not refresh widget", e)
    }
}
