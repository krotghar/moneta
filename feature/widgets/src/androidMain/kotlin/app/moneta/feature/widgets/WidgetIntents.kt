package app.moneta.feature.widgets

import android.content.Context
import android.content.Intent

/** Intents of the widget taps and the shortcut action `MainActivity` reads. */
object WidgetIntents {
    const val ACTION_NEW_OPERATION = "app.moneta.action.NEW_OPERATION"
    const val EXTRA_KIND = "kind"
    const val ACTION_OPEN_SCREEN = "app.moneta.action.OPEN_SCREEN"
    const val EXTRA_SCREEN = "screen"

    fun openScreen(context: Context, screen: String): Intent = app(context, ACTION_OPEN_SCREEN).putExtra(EXTRA_SCREEN, screen)

    private fun app(context: Context, action: String): Intent = Intent(action)
        .setComponent(context.packageManager.getLaunchIntentForPackage(context.packageName)!!.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
