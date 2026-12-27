package app.moneta.core.designsystem.showcase

import app.moneta.core.designsystem.component.MtSwitchFormField
import app.moneta.core.designsystem.component.MtDateFormField
import app.moneta.core.designsystem.component.MtFormPair
import app.moneta.core.designsystem.component.MtFormHeader
import app.moneta.core.designsystem.component.MtChipsFormField
import app.moneta.core.designsystem.component.MtMenuFormField
import app.moneta.core.designsystem.component.MtTextFormField
import kotlinx.datetime.LocalDate
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import app.moneta.core.designsystem.component.BudgetAlertRow
import app.moneta.core.designsystem.component.BudgetAlertTone
import app.moneta.core.designsystem.component.MtFabStack
import app.moneta.core.designsystem.component.MtFabMenu
import app.moneta.core.designsystem.component.FabMenuItem
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AccountRow
import app.moneta.core.designsystem.component.Amount
import app.moneta.core.designsystem.component.AmountField
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.BreakdownAlert
import app.moneta.core.designsystem.component.BreakdownHeader
import app.moneta.core.designsystem.component.BreakdownLine
import app.moneta.core.designsystem.component.BreakdownSheet
import app.moneta.core.designsystem.component.BreakdownSum
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryPicker
import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.designsystem.component.ChipRow
import app.moneta.core.designsystem.component.EnvelopeGroupHeader
import app.moneta.core.designsystem.component.EnvelopeNote
import app.moneta.core.designsystem.component.EnvelopeNoteKind
import app.moneta.core.designsystem.component.EnvelopeRow
import app.moneta.core.designsystem.component.TreeLine
import app.moneta.core.designsystem.component.FieldGroup
import app.moneta.core.designsystem.component.CalcKeypad
import app.moneta.core.designsystem.component.Keypad
import app.moneta.core.designsystem.component.LinkField
import app.moneta.core.designsystem.component.ListHeader
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtCategoryChip
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.MtFab
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.MtNavigationBar
import app.moneta.core.designsystem.component.MtSegmentedButton
import app.moneta.core.designsystem.component.MtTagChip
import app.moneta.core.designsystem.component.NavBadge
import app.moneta.core.designsystem.component.NavItem
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.OperationRow
import app.moneta.core.designsystem.component.PlannedBadge
import app.moneta.core.designsystem.component.PlannedOperationRow
import app.moneta.core.designsystem.component.RateLine
import app.moneta.core.designsystem.component.SecondaryAmount
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.component.TagsField
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.component.ToAssign
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.TagColor
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")

private fun amd(value: Long) = Money(value * 100, AMD)
private fun usd(minor: Long) = Money(minor, USD)

/** Showcase sections in the order of the design-system cards; also used for PNG snapshots. */
internal val showcaseSections: List<Pair<String, @Composable ColumnScope.() -> Unit>> = listOf(
    "Amount" to { AmountSection() },
    "Button" to { ButtonSection() },
    "FabMenu" to { FabMenuSection() },
    "SegmentedButton" to { SegmentedSection() },
    "NavigationBar" to { NavigationSection() },
    "Chip" to { ChipSection() },
    "WideFields" to { WideFieldsSection() },
    "OperationRow" to { OperationSection() },
    "AccountRow" to { AccountSection() },
    "AmountField" to { AmountFieldSection() },
    "Keypad" to {
        Keypad(onKey = {}, onDone = {}, onClear = {})
        Caption("Калькулятор")
        CalcKeypad(onKey = {})
    },
    "CategoryPicker" to { CategoryPickerSection() },
    "InlineField" to { InlineFieldSection() },
    "ToAssign" to { ToAssignSection() },
    "EnvelopeRow" to { EnvelopeSection() },
    "Breakdown" to { BreakdownSection() },
    "ReportCard" to { ReportCardSection() },
    "PeriodBar" to { PeriodBarSection() },
    "PeriodSheet" to { PeriodSheetGridSection() },
    "PeriodSheetMore" to { PeriodSheetOtherSection() },
    "SwitchRow" to { SwitchRowSection() },
    "ShareBarRow" to { ShareBarRowSection() },
    "PaceProgress" to { PaceProgressSection() },
    "BudgetMatrix" to { BudgetMatrixSection() },
    "CalendarHeatmap" to { CalendarSection() },
    "CalendarYear" to { CalendarYearSection() },
    "LineChart" to { LineChartSection() },
    "Sparkline" to { SparklineSection() },
    "BarChart" to { BarChartSection() },
    "TrendBars" to { TrendBarsSection() },
)

/** Full-bleed sections: rows and sheets are drawn edge to edge, like in the design-system previews. */
internal val fullBleed = setOf("NavigationBar", "OperationRow", "AccountRow", "EnvelopeRow", "Breakdown", "ShareBarRow", "BudgetMatrix", "PeriodSheet", "PeriodSheetMore")

@Composable
fun ShowcaseScreen(dark: Boolean, onDarkChange: (Boolean) -> Unit) {
    MonetaTheme(darkTheme = dark) {
        Column(Modifier.background(MonetaTheme.colors.surface).padding(vertical = Spacing.space4)) {
            Row(Modifier.padding(horizontal = Spacing.space4), verticalAlignment = Alignment.CenterVertically) {
                Text("Тёмная тема", style = MonetaTheme.typography.titleMedium, color = MonetaTheme.colors.onSurface, modifier = Modifier.weight(1f))
                Switch(checked = dark, onCheckedChange = onDarkChange)
            }
            showcaseSections.forEach { (title, content) -> ShowcaseCard(title, title in fullBleed, content) }
        }
    }
}

@Composable
internal fun ShowcaseCard(title: String, fullBleed: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = Spacing.space3)) {
        Caption(title, Modifier.padding(horizontal = Spacing.space4))
        Column(
            Modifier.fillMaxWidth().padding(top = Spacing.space2, start = if (fullBleed) 0.dp else Spacing.space4, end = if (fullBleed) 0.dp else Spacing.space4),
            verticalArrangement = Arrangement.spacedBy(if (fullBleed) 0.dp else Spacing.space3),
            content = content,
        )
    }
}

@Composable
private fun Caption(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MonetaTheme.typography.labelSmall,
        color = MonetaTheme.colors.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun AmountSection() {
    Caption("Виды")
    ChipRow {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Amount(amd(18_400), AmountKind.Expense)
            Amount(amd(850_000), AmountKind.Income)
            Amount(usd(50_000), AmountKind.Transfer)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Amount(Money(3_590, EUR), AmountKind.Expense)
        Amount(amd(8_000), AmountKind.PlannedExpense)
        Amount(amd(-84_200), AmountKind.Balance)
    }
    Caption("Размеры")
    Amount(amd(18_400), AmountKind.Transfer, style = MonetaTheme.amountTypography.hero)
    Amount(amd(1_284_650), AmountKind.Transfer, style = MonetaTheme.amountTypography.large)
    Amount(usd(4_250), AmountKind.Expense)
    SecondaryAmount(amd(16_470))
}

@Composable
private fun FabMenuSection() {
    var menu by remember { mutableStateOf(true) }
    var stack by remember { mutableStateOf(true) }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space4)) {
        Box(Modifier.size(width = 240.dp, height = 300.dp)) {
            MtFabMenu(
                expanded = menu,
                onExpandedChange = { menu = it },
                items = listOf(
                    FabMenuItem("Операция", "receipt_long") {},
                    FabMenuItem("Счёт", "account_balance_wallet") {},
                ),
            )
        }
        Box(Modifier.size(width = 240.dp, height = 300.dp)) {
            MtFabStack(
                mainText = "Сохранить",
                mainIcon = "check",
                onMain = {},
                items = listOf(
                    FabMenuItem("Скрыть счёт", "visibility_off") {},
                    FabMenuItem("Удалить счёт", "delete", danger = true) {},
                ),
                expanded = stack,
                onExpandedChange = { stack = it },
            )
        }
        Box(Modifier.size(width = 240.dp, height = 300.dp)) {
            MtExtendedFab("Изменить", {}, Modifier.align(Alignment.BottomEnd).padding(16.dp), icon = "edit")
        }
    }
}

@Composable
private fun ButtonSection() {
    ChipRow {
        MtButton("Сохранить", {})
        MtButton("Ещё одну", {}, variant = ButtonVariant.Tonal)
        MtButton("Экспорт", {}, variant = ButtonVariant.Outlined, icon = "file_download")
        MtButton("Отмена", {}, variant = ButtonVariant.Text)
        MtButton("Удалить", {}, variant = ButtonVariant.Text, icon = "delete", contentColor = MonetaTheme.colors.error)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
        MtButton("Провести", {}, variant = ButtonVariant.Planned, icon = "check")
        MtFab({}, contentDescription = "Новая операция")
        MtExtendedFab("Операция", {})
    }
}

@Composable
private fun SegmentedSection() {
    var type by remember { mutableIntStateOf(0) }
    MtSegmentedButton(listOf("Расход", "Доход", "Перевод"), type, { type = it })
    var period by remember { mutableIntStateOf(1) }
    MtSegmentedButton(listOf("Неделя", "Период", "Год"), period, { period = it })
}

@Composable
private fun NavigationSection() {
    var selected by remember { mutableIntStateOf(0) }
    MtNavigationBar(
        items = listOf(
            NavItem("Операции", "receipt_long"),
            NavItem("Счета", "account_balance_wallet"),
            NavItem("Бюджет", "donut_large", badge = NavBadge.Positive),
            NavItem("Ещё", "menu", badge = NavBadge.Error),
        ),
        selectedIndex = selected,
        onSelect = { selected = it },
    )
    MtNavigationBar(
        items = listOf(
            NavItem("Операции", "receipt_long", plannedCount = 3),
            NavItem("Счета", "account_balance_wallet"),
            NavItem("Бюджет", "donut_large", badge = NavBadge.Warning),
            NavItem("Ещё", "menu"),
        ),
        selectedIndex = 2,
        onSelect = {},
    )
}

@Composable
private fun ChipSection() {
    Caption("Фильтры ленты")
    ChipRow {
        MtFilterChip("Расходы", selected = true, onClick = {})
        MtFilterChip("Ноябрь", selected = false, onClick = {}, dropdown = true)
        MtFilterChip("Все счета", selected = false, onClick = {}, dropdown = true)
    }
    Caption("Компактный ряд")
    ChipRow {
        MtFilterChip("Ноябрь", selected = true, onClick = {}, dropdown = true, compact = true)
        MtFilterChip("Все счета", selected = false, onClick = {}, dropdown = true, compact = true)
        MtFilterChip("Категория", selected = false, onClick = {}, dropdown = true, compact = true)
        MtFilterChip("Метки", selected = false, onClick = {}, dropdown = true, compact = true)
    }
    Caption("Категории")
    ChipRow {
        MtCategoryChip("Продукты", "shopping_cart", CategoryColor.Green, selected = true, onClick = {})
        MtCategoryChip("Такси", "local_taxi", CategoryColor.Blue, selected = false, onClick = {})
        MtCategoryChip("Кафе", "restaurant", CategoryColor.Ochre, selected = false, onClick = {})
    }
    Caption("Метки и плановое")
    ChipRow {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
            MtTagChip("отпуск", TagColor.Blue)
            MtTagChip("для дома", TagColor.Green)
            PlannedBadge("по плану · 5 дек")
            PlannedBadge("ждёт с 28 ноя", late = true)
        }
    }
}

@Composable
private fun OperationSection() {
    ListHeader("Запланировано на сегодня · 2", trailing = "−9 550 ֏", planned = true)
    PlannedOperationRow(
        title = "Жильё / Интернет",
        subtitle = "Карта Ameria",
        icon = "wifi",
        badge = "сегодня",
        amount = amd(8_000),
        onClick = {},
        onSkip = {},
        onPost = {},
    )
    PlannedOperationRow(
        title = "Связь",
        subtitle = "Карта Ameria",
        icon = "smartphone",
        badge = "ждёт с 28 ноя",
        amount = amd(1_550),
        onClick = {},
        onSkip = null,
        onPost = null,
        badgeLate = true,
    )
    ListHeader("Сегодня, 30 ноября", trailing = "−20 300 ֏")
    OperationRow(
        "Продукты", "Ереван Сити · Карта Ameria", OperationAvatar.Category("shopping_cart", CategoryColor.Green),
        amd(18_400), AmountKind.Expense, onClick = {}, tags = listOf(TagLabel("для дома", TagColor.Green)),
    )
    OperationRow(
        "Такси", "Наличные AMD", OperationAvatar.Category("local_taxi", CategoryColor.Blue), amd(1_900), AmountKind.Expense,
        onClick = {}, alert = "конверт −3 200 ֏",
    )
    OperationRow("Зарплата", "Карта Ameria", OperationAvatar.Category("payments", CategoryColor.Teal), amd(850_000), AmountKind.Income, onClick = {})
    OperationRow(
        "Кафе · возврат", "Пиццерия · Карта Ameria · в конверт «Кафе»", OperationAvatar.Category("restaurant", CategoryColor.Ochre),
        amd(1_200), AmountKind.Income, onClick = {}, subtitleIcon = "undo",
    )
    OperationRow(
        "Карта USD → Карта Ameria", "курс 387,50", OperationAvatar.Transfer, usd(50_000), AmountKind.Transfer,
        onClick = {}, secondaryAmount = amd(193_750), secondaryPrefix = "→",
    )
    OperationRow(
        "Карта USD → Карта Ameria", "курс 387,50", OperationAvatar.Transfer, usd(50_000), AmountKind.Transfer,
        onClick = {}, secondaryAmount = amd(193_750), secondaryPrefix = "→", dense = true,
    )
    OperationRow(
        "Онлайн-кинотеатр", "Карта USD · ежемесячно", OperationAvatar.Category("subscriptions", CategoryColor.Lilac),
        usd(799), AmountKind.Expense, onClick = {}, secondaryAmount = amd(3_100),
    )
}

@Composable
private fun AccountSection() {
    ListHeader("В бюджете", icon = "donut_large", iconTint = MonetaTheme.colors.primary, trailing = "934 810 ֏")
    AccountRow("Наличные", "Наличные · AMD", AccountType.CASH.iconName(), amd(62_300), onClick = {})
    AccountRow("Карта Ameria", "Карта · AMD", AccountType.CARD.iconName(), amd(412_850), onClick = {})
    AccountRow("Карта USD", "Карта · USD", AccountType.CARD.iconName(), usd(124_015), onClick = {}, convertedBalance = amd(480_560))
    AccountRow("Кредитка", "Кредит · лимит 500 000 ֏", AccountType.LOAN.iconName(), amd(-84_200), onClick = {})
    ListHeader("Вне бюджета", icon = "visibility", trailing = "2 000 000 ֏")
    AccountRow(
        "Вклад «Накопительный»", "Вклад · 9 %", AccountType.DEPOSIT.iconName(), amd(2_000_000),
        onClick = {}, budgetLabel = "вне бюджета",
    )
}

@Composable
private fun AmountFieldSection() {
    Caption("Расход")
    AmountField("18 400", "֏ AMD", "Сумма расхода", labelEnd = "баланс 412 850 ֏", kind = AmountFieldKind.Expense)
    Caption("Конверт после сохранения — нижняя строка")
    AmountField(
        "3 500", "֏ AMD", "Сумма расхода", labelEnd = "баланс 412 850 ֏", kind = AmountFieldKind.Expense,
        footer = "конверт «Кафе» · перерасход", footerEnd = "−1 200 ֏", footerNegative = true,
    )
    Caption("Перевод между валютами — две суммы")
    AmountField("500,00", "$ USD", "Списать с «Карта USD»", labelEnd = "баланс 1 240,15 $", compact = true, showCaret = false)
    RateLine("1 $ = 387,50 ֏ · курс из ваших сумм", onSwap = {})
    AmountField(
        "193 750", "֏ AMD", "Зачислить на «Карта Ameria»", compact = true, focused = true,
        hint = "По курсу дня вышло бы 194\u2006\u2060100\u00A0֏ — разница 350\u00A0֏",
    )
    Caption("Валюта покупки — чип в поле")
    AmountField(
        "25", "$ USD", "Сумма в чеке", labelEnd = "на чеке, в валюте покупки", kind = AmountFieldKind.Expense, compact = true,
        currencyContent = { MtFilterChip("$ USD", selected = false, onClick = {}, dropdown = true) },
    )
    Caption("Ошибка")
    AmountField("0", "֏ AMD", "Сумма расхода", kind = AmountFieldKind.Expense, error = true, hint = "Введите сумму больше нуля")
}

@Composable
private fun CategoryPickerSection() {
    var selected by remember { mutableStateOf("food") }
    CategoryPicker(
        items = listOf(
            CategoryPickerItem("food", "Продукты", "shopping_cart", CategoryColor.Green),
            CategoryPickerItem("cafe", "Кафе", "restaurant", CategoryColor.Ochre),
            CategoryPickerItem("taxi", "Такси", "local_taxi", CategoryColor.Blue),
            CategoryPickerItem("pharmacy", "Аптека", "medication", CategoryColor.Pink),
            CategoryPickerItem("subs", "Подписки", "subscriptions", CategoryColor.Lilac),
            CategoryPickerItem("fuel", "Бензин", "local_gas_station", CategoryColor.Teal),
            CategoryPickerItem("home", "Жильё", "home", CategoryColor.Terracotta),
        ),
        selectedKey = selected,
        onSelect = { selected = it.key },
        onShowAll = {},
    )
}

@Composable
private fun InlineFieldSection() {
    var comment by remember { mutableStateOf("") }
    FieldGroup {
        LinkField("storefront", "Ереван Сити", onClick = {}, hint = "из последних")
        TagsField(listOf(TagLabel("для дома", TagColor.Green), TagLabel("с Ани", TagColor.Pink)), onClick = {})
        TextInputField("notes", comment, { comment = it }, placeholder = "Комментарий")
    }
    Caption("Отдельное поле")
    TextInputField("notes", "", {}, placeholder = "Комментарий")
}

@Composable
private fun ToAssignSection() {
    ToAssign(amd(38_810), caption = "ноябрь", onAmountClick = {}, onAssign = {})
    ToAssign(amd(0), caption = "октябрь", onAmountClick = {}, onAssign = {})
    ToAssign(
        amd(-12_000), caption = "декабрь", onAmountClick = {}, onAssign = {},
        negativeHint = "Заберите 12 000 ֏ из конвертов, чтобы бюджет сошёлся.",
    )
    BudgetAlertRow("Перерасход · 2 конверта · 3 120 ֏", BudgetAlertTone.Over, onClick = {}, subtitle = "Кафе, Подписки")
    BudgetAlertRow("1 операция без категории · 2 000 ֏", BudgetAlertTone.Todo, onClick = {}, subtitle = "разберите, чтобы трата ушла в свой конверт")
}

@Composable
private fun EnvelopeSection() {
    EnvelopeGroupHeader("Повседневное", "доступно 17 500 ֏")
    EnvelopeGroupHeader("Повседневное", "доступно 17 500 ֏", icon = "chevron_right")
    EnvelopeRow("Продукты", "shopping_cart", CategoryColor.Green, "расход 98 600 из 110 000", amd(23_800), onClick = {})
    EnvelopeRow(
        "Подписки", "subscriptions", CategoryColor.Lilac, "расход 3 100 из 4 000", amd(900), onClick = {},
        note = EnvelopeNote(EnvelopeNoteKind.Warning, "не хватит 650 ֏ на регулярные"),
    )
    EnvelopeRow(
        "Интернет", "wifi", CategoryColor.Terracotta, "расход 0 из 8 000", amd(8_000), onClick = {},
        note = EnvelopeNote(EnvelopeNoteKind.Planned, "ожидается 8 000 ֏ сегодня"),
    )
    EnvelopeRow(
        "Кафе", "restaurant", CategoryColor.Ochre, "расход 36 300 из 30 000", amd(-6_300), onClick = {},
        note = EnvelopeNote(EnvelopeNoteKind.Overspent, "перерасход"),
    )
    EnvelopeRow("Аренда", "key", CategoryColor.Terracotta, "расход 200 000 из 200 000", amd(0), onClick = {})
    EnvelopeRow("Отпуск", "beach_access", CategoryColor.Teal, "перенос 180 000 + 50 000", amd(230_000), onClick = {}, chevron = false)
    EnvelopeRow(
        "Коммуналка", "home", CategoryColor.Terracotta, "расход 10 500 из 14 000", amd(4_000), onClick = {},
        nameTrailing = { MtIcon("expand_less", size = 20.dp, tint = MonetaTheme.colors.onSurfaceVariant) },
    )
    EnvelopeRow(
        "Интернет", "wifi", CategoryColor.Terracotta, "расход 9 500 из 8 000", amd(0), onClick = {},
        note = EnvelopeNote(EnvelopeNoteKind.Covered, "перерасход 1 500 ֏ покрыт родителем"),
        treeChild = TreeLine.Last,
    )
}

@Composable
private fun BreakdownSection() {
    val over = MonetaTheme.extendedColors.budgetOver
    BreakdownSheet {
        BreakdownHeader("Доступно в «Кафе» · ноябрь", amd(-6_300), color = over)
        BreakdownLine("history", "Перенос с октября", amd(0), caption = "перерасход октября списан из Свободных ноября")
        BreakdownLine("input", "Распределено в ноябрь", amd(30_000), caption = "2 раза, последний — 25 ноя", onClick = {})
        BreakdownLine("receipt_long", "Расход", amd(-37_500), caption = "10 операций", onClick = {})
        BreakdownLine("undo", "Возвраты", amd(1_200), caption = "Пиццерия, 29 ноя", amountColor = MonetaTheme.extendedColors.amountIncome)
        BreakdownLine("event_repeat", "Ожидается: Интернет", amd(-8_000), caption = "5 дек, в итог не входит", planned = true)
        BreakdownSum("Доступно", amd(-6_300), color = over)
        BreakdownAlert(
            "Если не покрыть до конца месяца, 6 300 ֏ спишутся из Свободных декабря отдельной строкой, а конверт начнёт декабрь с нуля.",
            Modifier.padding(top = Spacing.space3),
        )
        ChipRow(Modifier.padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space3)) {
            MtButton("Покрыть из Свободных · 6 300", {}, icon = "input")
            MtButton("Изменить сумму", {}, variant = ButtonVariant.Outlined, icon = "edit")
        }
    }
}

@Composable
private fun WideFieldsSection() {
    val today = LocalDate(2026, 12, 26)
    // The inside of a 296 card.
    Column(Modifier.width(264.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        MtTextFormField("Название", "Карта Ани", {}, trailing = "֏ AMD")
        MtTextFormField("Сумма", "", {}, placeholder = "0 ֏", error = "Введите сумму", hint = "Остаток на сегодня")
        MtMenuFormField("Банк для курса", "По курсу ЦБ Армении", emptyList())
        MtChipsFormField("Тип", listOf("Карта", "Вклад", "Кредит", "Наличные"), "Вклад", {}, { it })
        MtFormHeader("Вклад")
        MtFormPair {
            MtDateFormField("Открыт", "24.12.2026", { _, _ -> }, today, Modifier.weight(1f))
            MtDateFormField("Срок", "31.02", { _, _ -> }, today, Modifier.weight(1f), clearLabel = "Без срока")
        }
        MtSwitchFormField("Учитывать в бюджете", true, {}, hint = "Деньги счёта распределяются по конвертам")
        MtSwitchFormField("Накопительный", false, {})
    }
}
