package app.moneta.feature.widgets

import android.content.Context
import android.content.Intent
import app.moneta.core.navigation.ScreenIntent

/** Intents of the widget taps and the shortcut action `MainActivity` reads. */
object WidgetIntents {
    const val ACTION_NEW_OPERATION = "app.moneta.action.NEW_OPERATION"
    const val EXTRA_KIND = "kind"
    const val EXTRA_ACCOUNT_ID = "account_id"
    const val ACTION_OPEN_SCREEN = ScreenIntent.ACTION_OPEN_SCREEN
    const val EXTRA_SCREEN = ScreenIntent.EXTRA_SCREEN

    fun openScreen(context: Context, screen: String): Intent = app(context, ACTION_OPEN_SCREEN).putExtra(EXTRA_SCREEN, screen)

    /** A new expense, on [accountId] (a UUID string) when it is given. */
    fun newExpense(context: Context, accountId: String?): Intent =
        app(context, ACTION_NEW_OPERATION).putExtra(EXTRA_KIND, "EXPENSE").apply { accountId?.let { putExtra(EXTRA_ACCOUNT_ID, it) } }

    private fun app(context: Context, action: String): Intent = Intent(action)
        .setComponent(context.packageManager.getLaunchIntentForPackage(context.packageName)!!.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
