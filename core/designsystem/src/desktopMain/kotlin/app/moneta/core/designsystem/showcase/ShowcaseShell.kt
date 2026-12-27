package app.moneta.core.designsystem.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtCardLayout
import app.moneta.core.designsystem.component.MtFabMenu
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtMoreButton
import app.moneta.core.designsystem.component.MtSidebar
import app.moneta.core.designsystem.component.MtSidebarAccount
import app.moneta.core.designsystem.component.MtSidebarGroup
import app.moneta.core.designsystem.component.MtSidebarSync
import app.moneta.core.designsystem.component.MtUndoToast
import app.moneta.core.designsystem.component.NavBadge
import app.moneta.core.designsystem.component.NavItem
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.rememberMtCardState
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.undo.UndoHistory
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/** A section of the wide layout: drawn at its own window size. */
private class ShellSection(val title: String, val width: Int, val height: Int, val window: Dp, val content: @Composable () -> Unit)

private val shellSections = listOf(
    ShellSection("WideSidebar", 744, 720, 1440.dp) { SidebarSection() },
    ShellSection("WideCardCompact", 1000, 560, 1000.dp) { CardSection() },
    ShellSection("WideCardBeside", 1200, 560, 1200.dp) { CardSection() },
    ShellSection("WideForm", 980, 560, 1440.dp) { FormSection() },
    ShellSection("WideMenu", 700, 560, 1440.dp) { MenuSection() },
    ShellSection("WideActions", 1000, 560, 1440.dp) { ActionsSection() },
)

/** PNG of the wide sections in both themes. */
internal fun snapshotShell(dir: File) {
    listOf(false to "light", true to "dark").forEach { (dark, themeName) ->
        shellSections.forEach { section ->
            ImageComposeScene(section.width * 2, section.height * 2, Density(2f)) {
                MonetaTheme(darkTheme = dark) {
                    CompositionLocalProvider(LocalWindowLayout provides WindowLayout(section.window, section.height.dp)) {
                        Box(Modifier.fillMaxSize().background(MonetaTheme.colors.surface)) { section.content() }
                    }
                }
            }.use { scene ->
                // Effects (focus, the question, the message) need frames and a moment.
                var time = 0L
                repeat(30) {
                    time += 16_000_000L
                    scene.render(time)
                    Thread.sleep(5)
                }
                val data = scene.render(time + 16_000_000L).encodeToData(EncodedImageFormat.PNG) ?: error("PNG encoding failed")
                File(dir, "${section.title}-$themeName.png").writeBytes(data.bytes)
            }
        }
    }
}

private val sections = listOf(
    NavItem("Операции", "receipt_long", plannedCount = 3),
    NavItem("Счета", "account_balance_wallet"),
    NavItem("Бюджет", "donut_large", badge = NavBadge.Warning, badgeDescription = "есть перерасход"),
    NavItem("Аналитика", "bar_chart"),
    NavItem("Ещё", "menu"),
)

private val accounts = listOf(
    MtSidebarGroup(
        "В бюджете", "1 240 500 ֏",
        listOf(
            MtSidebarAccount("Наличные", "38 000 ֏", {}),
            MtSidebarAccount("Карта для покупок", "214 300 ֏", {}, selected = true),
            MtSidebarAccount("Кредитная карта с длинным названием", "−52 400 ֏", {}, negative = true),
            MtSidebarAccount("Долларовый", "1 200 $", {}),
        ),
    ),
    MtSidebarGroup(
        "Вне бюджета", "3 410 000 ֏",
        listOf(MtSidebarAccount("Вклад", "3 000 000 ֏", {}), MtSidebarAccount("Накопления", "410 000 ֏", {})),
    ),
)

@Composable
private fun SidebarSection() {
    val syncs = listOf(
        MtSidebarSync("cloud_done", "Сохранено в 22:04", onClick = {}),
        MtSidebarSync("cloud_done", "Сохранено в 22:04"),
        MtSidebarSync("cloud_sync", "Синхронизация…", busy = true),
        MtSidebarSync("cloud_off", "Нет связи. Не отправлено правок: 2", error = true),
    )
    Row(Modifier.fillMaxSize()) {
        WideSize.entries.forEachIndexed { index, size ->
            CompositionLocalProvider(LocalWindowLayout provides WindowLayout(size.minWidth, 720.dp)) {
                MtSidebar(sections, selectedIndex = 0, onSelect = {}, actionText = "Новая операция", onAction = {}, groups = accounts, sync = syncs[index])
            }
        }
    }
}

@Composable
private fun FakeRows(clear: Dp = 0.dp) {
    Column(Modifier.fillMaxSize().padding(top = clear)) {
        repeat(14) {
            Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Получатель ${it + 1}", Modifier.weight(1f), style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurface)
                Text("−${it + 1} 200 ֏", style = MonetaTheme.typography.bodyMedium, color = MonetaTheme.colors.onSurface)
            }
            HorizontalDivider(color = MonetaTheme.colors.surfaceContainerHighest)
        }
    }
}

@Composable
private fun CardSection() {
    val shown = remember { mutableStateOf<String?>("Супермаркет у дома") }
    MtCardLayout(
        state = rememberMtCardState(shown),
        main = { FakeRows() },
        card = { title ->
            Column {
                MtCardHeader(title, onClose = {}, subtitle = "24 декабря") { MtMoreButton(listOf(FabMenuItem("Удалить", "delete", danger = true) {})) }
                Text("−12 400 ֏", Modifier.padding(16.dp), style = MonetaTheme.amountTypography.large, color = MonetaTheme.colors.onSurface)
            }
        },
    )
}

@Composable
private fun FormSection() {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        FormColumn("Изменить счёт", dirty = true, ask = false)
        FormColumn("Изменить счёт", dirty = true, ask = true)
        val form = rememberMtFormState()
        Box(Modifier.width(324.dp).fillMaxHeight().background(MonetaTheme.colors.surfaceContainerLow)) {
            MtCardForm(
                "Регулярная",
                dirty = false,
                onSave = {},
                onClose = {},
                state = form,
                idleActions = { Text("Удалить", color = MonetaTheme.colors.error, style = MonetaTheme.typography.labelLarge) },
            ) { TextInputField("notes", "Интернет", {}) }
        }
    }
}

@Composable
private fun FormColumn(title: String, dirty: Boolean, ask: Boolean) {
    val guard = remember { MtLeaveGuard() }
    CompositionLocalProvider(LocalLeaveGuard provides guard) {
        Box(Modifier.width(324.dp).fillMaxHeight().background(MonetaTheme.colors.surfaceContainerLow)) {
            val form = rememberMtFormState()
            MtCardForm(title, dirty = dirty, onSave = {}, onClose = {}, state = form) {
                TextInputField("edit", "Карта для покупок", {}, Modifier.formField(form, "name", first = !ask))
                TextInputField("payments", "38 000", {}, Modifier.formField(form, "start"))
            }
        }
    }
    if (ask) {
        LaunchedEffect(Unit) {
            repeat(3) { withFrameNanos {} }
            guard.leave {}
        }
    }
}

@Composable
private fun MenuSection() {
    val extended = MonetaTheme.extendedColors
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        open = true
    }
    if (open) {
        MtAnchoredMenu(
            Rect(120f, 40f, 420f, 104f),
            listOf(
                MtMenuEntry.Header("Еда"),
                MtMenuEntry.Item("Продукты", icon = "shopping_cart", trailing = "48 200", avatar = extended.category(CategoryColor.entries[0])) {},
                MtMenuEntry.Item("Кафе и рестораны", icon = "restaurant", trailing = "−3 100", trailingError = true, avatar = extended.category(CategoryColor.entries[1]), selected = true) {},
                MtMenuEntry.Header("Дом"),
                MtMenuEntry.Item("Коммунальные платежи за квартиру и интернет", icon = "home", trailing = "12 000", avatar = extended.category(CategoryColor.entries[2])) {},
                MtMenuEntry.Divider,
                MtMenuEntry.Item("Новая категория", icon = "add") {},
                MtMenuEntry.Item("Удалить", icon = "delete", danger = true) {},
            ),
            onDismiss = {},
            searchHint = "Категория: начните печатать",
            width = 340.dp,
        )
    }
}

@Composable
private fun ActionsSection() {
    val history = remember { UndoHistory().apply { record("Категория: Кафе · 3 операции") {} } }
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Text("Счета", Modifier.padding(start = 16.dp, top = 18.dp), style = MonetaTheme.typography.headlineSmall, color = MonetaTheme.colors.onSurface)
            FakeRows(clear = 64.dp)
            MtFabMenu(expanded = false, onExpandedChange = {}, items = listOf(FabMenuItem("Операция", "receipt_long") {}))
            MtUndoToast(history, Modifier.align(Alignment.BottomEnd).padding(20.dp))
        }
        Box(Modifier.width(324.dp).fillMaxHeight().background(MonetaTheme.colors.surfaceContainerLow)) {
            MtFabStack("Операция", "add", {}, listOf(FabMenuItem("Изменить", "edit") {}), expanded = false, onExpandedChange = {})
        }
    }
}
