package app.moneta.feature.widgets

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.state.updateAppWidgetState

/** A tap on the name: the widget shows the next budget account, round. */
class NextAccountAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val lines = accountsFor(context, stampOf(context, glanceId))
        updateAppWidgetState(context, glanceId) { prefs ->
            nextAccountId(lines, prefs[ACCOUNT_ID])?.let { prefs[ACCOUNT_ID] = it.value.toString() }
        }
        AccountWidget().update(context, glanceId)
    }
}

/** A tap on the balance: hides the amount or shows it again. */
class ToggleBalanceAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { it[BALANCE_HIDDEN] = it[BALANCE_HIDDEN] != true }
        AccountWidget().update(context, glanceId)
    }
}
