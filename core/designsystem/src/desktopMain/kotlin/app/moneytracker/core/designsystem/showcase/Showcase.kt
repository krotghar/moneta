package app.moneytracker.core.designsystem.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import app.moneytracker.core.designsystem.component.MtFabStack
import app.moneytracker.core.designsystem.component.MtFabMenu
import app.moneytracker.core.designsystem.component.FabMenuItem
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
import app.moneytracker.core.designsystem.component.AccountRow
import app.moneytracker.core.designsystem.component.Amount
import app.moneytracker.core.designsystem.component.AmountField
import app.moneytracker.core.designsystem.component.AmountFieldKind
import app.moneytracker.core.designsystem.component.AmountKind
import app.moneytracker.core.designsystem.component.BreakdownAlert
import app.moneytracker.core.designsystem.component.BreakdownHeader
import app.moneytracker.core.designsystem.component.BreakdownLine
import app.moneytracker.core.designsystem.component.BreakdownSheet
import app.moneytracker.core.designsystem.component.BreakdownSum
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.CategoryPicker
import app.moneytracker.core.designsystem.component.CategoryPickerItem
import app.moneytracker.core.designsystem.component.ChipRow
import app.moneytracker.core.designsystem.component.EnvelopeGroupHeader
import app.moneytracker.core.designsystem.component.EnvelopeNote
import app.moneytracker.core.designsystem.component.EnvelopeNoteKind
import app.moneytracker.core.designsystem.component.EnvelopeRow
import app.moneytracker.core.designsystem.component.FieldGroup
import app.moneytracker.core.designsystem.component.CalcKeypad
import app.moneytracker.core.designsystem.component.Keypad
import app.moneytracker.core.designsystem.component.LinkField
import app.moneytracker.core.designsystem.component.ListHeader
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.component.MtCategoryChip
import app.moneytracker.core.designsystem.component.MtExtendedFab
import app.moneytracker.core.designsystem.component.MtFab
import app.moneytracker.core.designsystem.component.MtFilterChip
import app.moneytracker.core.designsystem.component.MtNavigationBar
import app.moneytracker.core.designsystem.component.MtSegmentedButton
import app.moneytracker.core.designsystem.component.MtTagChip
import app.moneytracker.core.designsystem.component.NavItem
import app.moneytracker.core.designsystem.component.OperationAvatar
import app.moneytracker.core.designsystem.component.OperationRow
import app.moneytracker.core.designsystem.component.PlannedBadge
import app.moneytracker.core.designsystem.component.PlannedOperationRow
import app.moneytracker.core.designsystem.component.RateLine
import app.moneytracker.core.designsystem.component.SecondaryAmount
import app.moneytracker.core.designsystem.component.TagLabel
import app.moneytracker.core.designsystem.component.TagsField
import app.moneytracker.core.designsystem.component.TextInputField
import app.moneytracker.core.designsystem.component.ToAssign
import app.moneytracker.core.designsystem.component.iconName
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.TagColor
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money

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
    MoneyTrackerTheme(darkTheme = dark) {
        Column(Modifier.background(MoneyTrackerTheme.colors.surface).padding(vertical = Spacing.space4)) {
            Row(Modifier.padding(horizontal = Spacing.space4), verticalAlignment = Alignment.CenterVertically) {
                Text("Тёмная тема", style = MoneyTrackerTheme.typography.titleMedium, color = MoneyTrackerTheme.colors.onSurface, modifier = Modifier.weight(1f))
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
        style = MoneyTrackerTheme.typography.labelSmall,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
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
    Amount(amd(18_400), AmountKind.Transfer, style = MoneyTrackerTheme.amountTypography.hero)
    Amount(amd(1_284_650), AmountKind.Transfer, style = MoneyTrackerTheme.amountTypography.large)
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
        MtButton("Удалить", {}, variant = ButtonVariant.Text, icon = "delete", contentColor = MoneyTrackerTheme.colors.error)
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
            NavItem("Бюджет", "donut_large"),
            NavItem("Ещё", "menu"),
        ),
        selectedIndex = selected,
        onSelect = { selected = it },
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
    ListHeader("Сегодня, 30 ноября")
    OperationRow(
        "Продукты", "Ереван Сити · Карта Ameria", OperationAvatar.Category("shopping_cart", CategoryColor.Green),
        amd(18_400), AmountKind.Expense, onClick = {}, tags = listOf(TagLabel("для дома", TagColor.Green)),
    )
    OperationRow("Такси", "Наличные AMD", OperationAvatar.Category("local_taxi", CategoryColor.Blue), amd(1_900), AmountKind.Expense, onClick = {})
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
    ListHeader("В бюджете", icon = "donut_large", iconTint = MoneyTrackerTheme.colors.primary, trailing = "934 810 ֏")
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
    Caption("Перевод между валютами — две суммы")
    AmountField("500,00", "$ USD", "Списать с «Карта USD»", labelEnd = "баланс 1 240,15 $", compact = true, showCaret = false)
    RateLine("1 $ = 387,50 ֏ · курс из ваших сумм", onSwap = {})
    AmountField(
        "193 750", "֏ AMD", "Зачислить на «Карта Ameria»", compact = true, focused = true,
        hint = "По курсу дня вышло бы 194\u2009\u2060100\u00A0֏ — разница 350\u00A0֏",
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
}

@Composable
private fun BreakdownSection() {
    val over = MoneyTrackerTheme.extendedColors.budgetOver
    BreakdownSheet {
        BreakdownHeader("Доступно в «Кафе» · ноябрь", amd(-6_300), color = over)
        BreakdownLine("history", "Перенос с октября", amd(0), caption = "перерасход октября списан из Свободных ноября")
        BreakdownLine("input", "Распределено в ноябрь", amd(30_000), caption = "2 раза, последний — 25 ноя", onClick = {})
        BreakdownLine("receipt_long", "Расход", amd(-37_500), caption = "10 операций", onClick = {})
        BreakdownLine("undo", "Возвраты", amd(1_200), caption = "Пиццерия, 29 ноя", amountColor = MoneyTrackerTheme.extendedColors.amountIncome)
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
