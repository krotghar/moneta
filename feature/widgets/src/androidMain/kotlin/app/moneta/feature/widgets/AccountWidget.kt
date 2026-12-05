package app.moneta.feature.widgets

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.background
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.model.account.AccountType

/** Full layout (with the type icon, balance 20 sp) from this width; below it the compact one. */
internal val ACCOUNT_WIDE_MIN_WIDTH = 300.dp

/** The pill sits in the middle of the launcher cell, transparent around it. */
private val ACCOUNT_PILL_HEIGHT = 52.dp

class AccountWidget : GlanceAppWidget() {
    // Exact: the pill must not outgrow a cell lower than ACCOUNT_PILL_HEIGHT, and Responsive reports thresholds, not the size.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = accountsFor(stampOf(context, id))
        provideContent {
            val prefs = currentState<Preferences>()
            val stamp = prefs[REFRESH_STAMP] ?: 0L
            val lines by produceState(initial, stamp) { value = accountsFor(stamp) }
            // Read here, not inside MonetaWidgetTheme: a new stamp must reach the palette even when the data is the same.
            MonetaWidgetTheme(widgetColors(context)) {
                val size = LocalSize.current
                AccountContent(
                    ui = accountWidgetUi(lines, prefs[ACCOUNT_ID], prefs[BALANCE_HIDDEN] == true),
                    wide = size.width >= ACCOUNT_WIDE_MIN_WIDTH,
                    pillHeight = minOf(ACCOUNT_PILL_HEIGHT, size.height),
                )
            }
        }
    }
}

class AccountWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AccountWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetDayWorker.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        cancelDayWorkerIfNoWidgets(context)
    }
}

@Composable
internal fun AccountContent(ui: AccountWidgetUi, wide: Boolean, pillHeight: Dp) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val shown = ui as? AccountWidgetUi.Shown
    Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(pillHeight)
                .appWidgetBackground()
                .rounded(colors.widgetBackground, pillHeight / 2, R.drawable.widget_bg)
                .padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val nameModifier = GlanceModifier.defaultWeight().height(pillHeight).withCorners(pillHeight / 2).padding(horizontal = 8.dp)
            if (shown != null) {
                Row(
                    modifier = nameModifier
                        .clickable(actionRunCallback<NextAccountAction>())
                        .semantics { contentDescription = shown.nameDescription },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val icon = accountIcon(shown.type)
                    if (wide && icon != null) {
                        Image(
                            provider = ImageProvider(icon),
                            contentDescription = null,
                            modifier = GlanceModifier.size(20.dp),
                            colorFilter = ColorFilter.tint(colors.onSurfaceVariant),
                        )
                        Spacer(modifier = GlanceModifier.width(8.dp))
                    }
                    Text(shown.name, style = widgetText(15, FontWeight.Medium, colors.onSurface), maxLines = 1)
                }
                Spacer(modifier = GlanceModifier.width(2.dp))
                Row(
                    modifier = GlanceModifier.height(pillHeight).withCorners(16.dp).padding(horizontal = if (wide) 8.dp else 6.dp)
                        .clickable(actionRunCallback<ToggleBalanceAction>())
                        .semantics { contentDescription = shown.balanceDescription },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val balanceColor = if (shown.negative) WidgetStatusColors.error else colors.onSurface
                    Text(shown.balance, style = widgetText(if (wide) 20 else 17, FontWeight.Bold, balanceColor), maxLines = 1)
                    if (shown.hidden) {
                        Spacer(modifier = GlanceModifier.width(4.dp))
                        Image(
                            provider = ImageProvider(R.drawable.ic_widget_visibility_off),
                            contentDescription = null,
                            modifier = GlanceModifier.size(16.dp),
                            colorFilter = ColorFilter.tint(colors.onSurfaceVariant),
                        )
                    }
                }
            } else {
                Row(
                    modifier = nameModifier.semantics { contentDescription = AccountWidgetUi.NoAccounts.NAME },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(AccountWidgetUi.NoAccounts.NAME, style = widgetText(15, FontWeight.Medium, colors.onSurface), maxLines = 1)
                }
            }
            Spacer(modifier = GlanceModifier.width(4.dp))
            Box(modifier = GlanceModifier.width(1.dp).height(pillHeight / 2).background(colors.outline)) {}
            Box(
                modifier = GlanceModifier.width(52.dp).height(pillHeight).withCorners(pillHeight / 2)
                    .clickable(actionStartActivity(WidgetIntents.newExpense(context, shown?.accountId?.value?.toString())))
                    .semantics { contentDescription = ui.plusDescription },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_add),
                    contentDescription = null,
                    modifier = GlanceModifier.size(24.dp),
                    colorFilter = ColorFilter.tint(colors.primary),
                )
            }
        }
    }
}

/** Rounds the ripple of a tap zone: Glance supports it on Android 12+ only. */
private fun GlanceModifier.withCorners(radius: androidx.compose.ui.unit.Dp): GlanceModifier =
    if (Build.VERSION.SDK_INT >= 31) cornerRadius(radius) else this

/** The drawable of the same glyph «Счета» show for the type. */
private fun accountIcon(type: AccountType): Int? = when (type.iconName()) {
    "payments" -> R.drawable.ic_widget_payments
    "credit_card" -> R.drawable.ic_widget_credit_card
    "account_balance" -> R.drawable.ic_widget_account_balance
    "savings" -> R.drawable.ic_widget_savings
    "credit_score" -> R.drawable.ic_widget_credit_score
    else -> null
}
