package app.moneta.feature.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.budget.BudgetHealth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** Settings of one «Темп месяца» / «Свободно» widget: opens on adding and on «Настроить виджет». */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val appWidgetId = intent.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)
        if (info == null) {
            finish()
            return
        }
        val providerClass = info.provider.className
        val isPace = providerClass?.endsWith("PaceWidgetReceiver") == true
        val widget: GlanceAppWidget = if (isPace) PaceWidget() else FreeWidget()
        lifecycleScope.launch {
            val glanceId = try {
                GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(appWidgetId)
            } catch (e: IllegalArgumentException) {
                finish()
                return@launch
            }
            val prefs = getAppWidgetState<Preferences>(this@WidgetConfigActivity, PreferencesGlanceStateDefinition, glanceId)
            val hidden = prefs[HIDE_AMOUNTS] == true
            val isReconfigure = prefs[CONFIGURED] == true
            val dynamic = withContext(Dispatchers.IO) { widgetDynamicColor(applicationContext) }
            setContent {
                MonetaTheme(darkTheme = isSystemInDarkTheme(), dynamicColor = dynamic) {
                    ConfigScreen(
                        isPace = isPace,
                        initialHidden = hidden,
                        isReconfigure = isReconfigure,
                        onClose = ::finish,
                        onSave = { hide ->
                            lifecycleScope.launch {
                                updateAppWidgetState(this@WidgetConfigActivity, glanceId) {
                                    it[HIDE_AMOUNTS] = hide
                                    it[CONFIGURED] = true
                                }
                                widget.update(this@WidgetConfigActivity, glanceId)
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                                finish()
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@Composable
private fun ConfigScreen(
    isPace: Boolean,
    initialHidden: Boolean,
    isReconfigure: Boolean,
    onClose: () -> Unit,
    onSave: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var hidden by rememberSaveable { mutableStateOf(initialHidden) }
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    // The room is the screen minus the screen padding (20 + 20) and the padding of the preview box (20 + 20).
    val size = if (isPace) DpSize(screenWidth - 80.dp, 184.dp) else DpSize(220.dp, 88.dp)
    val pace by produceState<PaceInput?>(null) { value = if (isPace) loadPace(context) else null }
    val free by produceState<Pair<BudgetHealth, LocalDate>?>(null) { value = if (isPace) null else loadFree(context) }
    val preview by produceState<RemoteViews?>(null, hidden, pace, free) {
        val state = mutablePreferencesOf(HIDE_AMOUNTS to hidden)
        val paceInput = pace
        val freeData = free
        value = when {
            isPace && paceInput != null -> GlanceRemoteViews().compose(context, size, state) {
                MonetaWidgetTheme { PaceContent(paceWidgetUi(paceInput, hidden), hidden, wide = size.width >= PACE_WIDE_MIN_WIDTH) }
            }.remoteViews
            freeData != null -> GlanceRemoteViews().compose(context, size, state) {
                MonetaWidgetTheme { FreeContent(freeWidgetUi(freeData.first, freeData.second, hidden), hidden) }
            }.remoteViews
            else -> null
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) {
        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.clip(MtShapes.full).clickable(onClick = onClose).padding(8.dp),
                ) { MtIcon("close", contentDescription = "Закрыть", tint = MonetaTheme.colors.onSurface) }
                Spacer(Modifier.width(12.dp))
                Text(
                    if (isPace) "Виджет «Темп месяца»" else "Виджет «Свободно»",
                    style = MonetaTheme.typography.titleLarge,
                    color = MonetaTheme.colors.onSurface,
                )
            }
            Box(
                modifier = Modifier.fillMaxWidth().clip(MtShapes.lg).background(MonetaTheme.colors.surfaceContainer).padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    modifier = Modifier.width(size.width).height(size.height),
                    factory = { InterceptingFrameLayout(it) },
                    update = { frame ->
                        frame.removeAllViews()
                        preview?.let { frame.addView(it.apply(frame.context, frame)) }
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Так виджет будет выглядеть на рабочем столе",
                style = MonetaTheme.typography.bodySmall,
                color = MonetaTheme.colors.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)
                    .toggleable(value = hidden, role = Role.Switch, onValueChange = { hidden = it }),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                MtIcon("visibility_off", tint = MonetaTheme.colors.onSurfaceVariant)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Скрывать суммы", style = MonetaTheme.typography.titleMedium, color = MonetaTheme.colors.onSurface)
                    Text(
                        if (hidden) "Вместо сумм — •••. Цвет, проценты и полоса остаются." else "Суммы видны всем, кто видит экран телефона.",
                        style = MonetaTheme.typography.bodySmall,
                        color = MonetaTheme.colors.onSurfaceVariant,
                    )
                }
                Switch(checked = hidden, onCheckedChange = null)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MtIcon("info", size = 16.dp, tint = MonetaTheme.colors.onSurfaceVariant)
                Text(
                    "Поменять потом: долгое нажатие на виджет → «Настроить виджет».",
                    style = MonetaTheme.typography.bodySmall,
                    color = MonetaTheme.colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(112.dp))
        }
        MtExtendedFab(
            text = if (isReconfigure) "Сохранить" else "Добавить",
            onClick = { onSave(hidden) },
            icon = "check",
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
        )
    }
}

/** Shows a widget preview that does not react to touches. */
private class InterceptingFrameLayout(context: Context) : FrameLayout(context) {
    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = true

    override fun onTouchEvent(event: MotionEvent?): Boolean = true
}
