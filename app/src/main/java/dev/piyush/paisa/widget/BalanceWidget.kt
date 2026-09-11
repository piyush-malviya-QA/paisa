package dev.piyush.paisa.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.action.actionStartActivity
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dev.piyush.paisa.MainActivity
import dev.piyush.paisa.R
import dev.piyush.paisa.data.BalStatus
import dev.piyush.paisa.data.PaisaDb
import dev.piyush.paisa.data.Portfolio
import dev.piyush.paisa.ui.DarkColors
import dev.piyush.paisa.ui.LightColors
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn

/** What the widget draws. Read once, off the main thread, before composing. */
private data class WidgetData(
    val total: Double,
    val anyUnknown: Boolean,
    val showReal: Boolean,
    val accounts: List<WidgetAccount>
)

private data class WidgetAccount(
    val id: String,
    val name: String,
    val balance: Double?,
    val status: BalStatus
)

/**
 * The home screen sits in front of the app lock, and a phone is often handed
 * over already unlocked, so by default the widget never prints an actual
 * figure — it shows which accounts exist and whether each one's balance is
 * settled, estimated or missing, with the numbers themselves one tap away
 * behind the lock. Tapping the eye icon reveals them for 30 seconds
 * ([widgetShouldShowReal]); a user who has separately opted in to the
 * persistent "always show" switch (warned once, in the Security screen)
 * sees them all the time instead.
 */
private const val MASK = "••••"

private fun rupees(v: Double?, showReal: Boolean): String = when {
    v == null -> "--"
    showReal -> dev.piyush.paisa.ui.money(v)
    else -> MASK
}

/**
 * The rollup as a stream, so the composition re-reads it rather than replaying a
 * value captured once. A Glance recomposition renders whatever the composition
 * can see; data captured outside it would never change.
 */
private fun dataFlow(context: Context): Flow<WidgetData> {
    val dao = PaisaDb.get(context).dao()
    return combine(dao.accounts(), dao.allAsc(), dao.anchors()) { accs, txns, anchors ->
        val p = Portfolio.compute(accs, txns, anchors)
        WidgetData(
            total = p.totalInBanks,
            anyUnknown = p.anyBankUnknown,
            showReal = widgetShouldShowReal(context),
            accounts = p.banks.map {
                WidgetAccount(it.account.id, it.account.name, it.snap.balance, it.snap.status)
            }
        )
    }.flowOn(Dispatchers.Default)
}

/**
 * Home screen widget: what is in every bank account, added up, with each account
 * underneath it.
 *
 * The refresh button only recomputes from the database. It never texts or calls a
 * bank, because that costs money and must stay a deliberate tap inside the app.
 */
class BalanceWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val flow = dataFlow(context)
        provideContent {
            val data by flow.collectAsState(initial = null)
            GlanceTheme(colors = ColorProviders(light = LightColors, dark = DarkColors)) {
                val d = data
                if (d == null) Loading() else Body(d)
            }
        }
    }

    @Composable
    private fun Loading() {
        Box(
            GlanceModifier.fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .cornerRadius(24.dp)
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Reading balances…",
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp)
            )
        }
    }

    @Composable
    private fun Body(data: WidgetData) {
        // Below roughly two rows tall there is no room for a list, so show the
        // total on its own rather than a cramped, unreadable one.
        val compact = LocalSize.current.height < 160.dp

        Column(
            GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .cornerRadius(24.dp)
                .padding(16.dp)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Text(
                        "In bank accounts",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        rupees(data.total, data.showReal),
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = if (compact) 26.sp else 30.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Text(
                        "Tap to open Paisa",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 10.sp
                        ),
                        maxLines = 1
                    )
                }
                Box(
                    GlanceModifier
                        .size(36.dp)
                        .cornerRadius(18.dp)
                        .background(GlanceTheme.colors.secondaryContainer)
                        .clickable(actionRunCallback<RevealAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_reveal),
                        contentDescription = "Show amount for 30 seconds",
                        modifier = GlanceModifier.size(18.dp),
                        colorFilter = androidx.glance.ColorFilter.tint(
                            GlanceTheme.colors.onSecondaryContainer
                        )
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                Box(
                    GlanceModifier
                        .size(36.dp)
                        .cornerRadius(18.dp)
                        .background(GlanceTheme.colors.secondaryContainer)
                        .clickable(actionRunCallback<RefreshAction>()),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_refresh),
                        contentDescription = "Refresh balances",
                        modifier = GlanceModifier.size(18.dp),
                        colorFilter = androidx.glance.ColorFilter.tint(
                            GlanceTheme.colors.onSecondaryContainer
                        )
                    )
                }
            }

            if (data.accounts.isEmpty()) {
                Spacer(GlanceModifier.height(10.dp))
                Text(
                    "No bank accounts yet. Open Paisa and tap Find my accounts.",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                )
                return@Column
            }

            if (data.anyUnknown) {
                Spacer(GlanceModifier.height(4.dp))
                Text(
                    "Some accounts still need a balance",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp
                    ),
                    maxLines = 1
                )
            }

            if (!compact) {
                Spacer(GlanceModifier.height(12.dp))
                LazyColumn(GlanceModifier.fillMaxSize()) {
                    items(data.accounts, itemId = { it.id.hashCode().toLong() }) { a ->
                        AccountLine(a, data.showReal)
                    }
                }
            }
        }
    }

    @Composable
    private fun AccountLine(a: WidgetAccount, showReal: Boolean) {
        Row(
            GlanceModifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                GlanceModifier
                    .size(8.dp)
                    .cornerRadius(4.dp)
                    .background(
                        when (a.status) {
                            BalStatus.CONFIRMED -> GlanceTheme.colors.primary
                            BalStatus.ESTIMATED -> GlanceTheme.colors.tertiary
                            BalStatus.NEEDS_BALANCE -> GlanceTheme.colors.error
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {}
            Spacer(GlanceModifier.width(10.dp))
            Text(
                a.name,
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight()
            )
            Spacer(GlanceModifier.width(8.dp))
            Text(
                rupees(a.balance, showReal),
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }
}

/** Recomputes from what is already stored. Sends nothing to any bank. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: androidx.glance.action.ActionParameters
    ) {
        BalanceWidget().update(context, glanceId)
    }
}

/** Opens a 30-second reveal window and redraws both widgets to show it. */
class RevealAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: androidx.glance.action.ActionParameters
    ) {
        revealWidgets(context)
    }
}
