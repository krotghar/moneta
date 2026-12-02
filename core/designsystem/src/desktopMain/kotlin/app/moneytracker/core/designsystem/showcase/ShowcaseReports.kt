package app.moneytracker.core.designsystem.showcase

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneytracker.core.designsystem.chart.CalendarMonthHeatmap
import app.moneytracker.core.designsystem.chart.CalendarYearHeatmap
import app.moneytracker.core.designsystem.chart.HeatDay
import app.moneytracker.core.designsystem.chart.HeatLevel
import app.moneytracker.core.designsystem.chart.HeatMonth
import app.moneytracker.core.designsystem.chart.HeatScale
import app.moneytracker.core.designsystem.chart.WeekdayBar
import app.moneytracker.core.designsystem.chart.WeekdayBars
import app.moneytracker.core.designsystem.component.BudgetMatrixCell
import app.moneytracker.core.designsystem.component.BudgetMatrixHeader
import app.moneytracker.core.designsystem.component.BudgetMatrixRow
import app.moneytracker.core.designsystem.component.CategoryAvatar
import app.moneytracker.core.designsystem.component.DeltaLabel
import app.moneytracker.core.designsystem.component.DeltaValue
import app.moneytracker.core.designsystem.component.PaceProgress
import app.moneytracker.core.designsystem.component.PeriodBar
import app.moneytracker.core.designsystem.component.PeriodPick
import app.moneytracker.core.designsystem.component.PeriodSheetContent
import app.moneytracker.core.designsystem.component.ReportCard
import app.moneytracker.core.designsystem.component.RowAvatar
import app.moneytracker.core.designsystem.component.ShareBarRow
import app.moneytracker.core.designsystem.component.SwitchRow
import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth

private val today = LocalDate(2026, 11, 18)
private val dram = CurrencyCode("AMD")

private fun dram(value: Long) = formatAmount(Money(value * 100, dram), AmountSign.None, wholeUnits = true)

private val novemberSpending = listOf(4300, 6100, 15800, 3900, 9200, 2600, 7400, 5100, 3300, 254100, 4800, 6900, 3100, 8800, 5600, 4200, 9600, 13400)

private fun heatLevel(value: Int): HeatLevel = when {
    value < 4000 -> HeatLevel.L1
    value < 7000 -> HeatLevel.L2
    value < 10000 -> HeatLevel.L3
    value < 20000 -> HeatLevel.L4
    else -> HeatLevel.MAX
}

private fun thousands(value: Int): String =
    if (value >= 100_000) "${value / 1000}к" else "${value / 1000},${value % 1000 / 100}"

private val novemberDays = (1..30).map { day ->
    val value = novemberSpending.getOrNull(day - 1)
    if (value == null) HeatDay(day, HeatLevel.NONE, null, isFuture = true) else HeatDay(day, heatLevel(value), thousands(value))
}

private val categories = listOf(
    Triple("Жильё", RowAvatar("home", CategoryColor.Terracotta), 262_000L to DeltaValue.Change("+10 000", up = true)),
    Triple("Продукты", RowAvatar("shopping_cart", CategoryColor.Green), 41_300L to DeltaValue.Change("+2 100", up = true)),
    Triple("Кафе", RowAvatar("restaurant", CategoryColor.Ochre), 28_900L to DeltaValue.Change("+8 700", up = true)),
    Triple("Транспорт", RowAvatar("local_taxi", CategoryColor.Blue), 9_800L to DeltaValue.Change("−600", up = false)),
    Triple("Подписки", RowAvatar("subscriptions", CategoryColor.Lilac), 9_200L to DeltaValue.Same),
    Triple("Одежда", RowAvatar("checkroom", CategoryColor.Graphite), 2_800L to DeltaValue.New),
)

@Composable
internal fun ReportCardSection() {
    val colors = MoneyTrackerTheme.colors
    ReportCard("Расходы по категориям", onClick = {}) {
        listOf("Жильё" to 262_000L, "Продукты" to 41_300L, "Кафе" to 28_900L, "Транспорт" to 9_800L).forEach { (name, value) ->
            ShareBarRow(name, dram(value), value / 262_000f, share = "${value * 100 / 368_200} %", compact = true)
        }
        Text(withCurrencyGlyphs("и ещё 6 категорий · ${dram(26_200)}"), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    ReportCard("Тренды", onClick = null, placeholder = true, contentSpacing = 6.dp) {
        Text(
            "Появятся, когда наберётся 6 полных месяцев истории — сейчас 2. Пока смотрите «Сравнение с обычным».",
            style = MoneyTrackerTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(0.33f).height(6.dp).background(colors.primary))
        }
    }
    ReportCard("Календарь расходов", onClick = {}) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space4), verticalAlignment = Alignment.CenterVertically) {
            CalendarMonthHeatmap(novemberDays, leadingBlanks = 6, compact = true)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Дороже всего", style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text("по субботам", style = MoneyTrackerTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.onSurface)
                Text(withCurrencyGlyphs("в среднем ${dram(9_400)} за день"), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun PeriodBarSection() {
    PeriodBar("Ноябрь 2026", onPrevious = {}, onNext = {}, onOpen = {}, nextEnabled = false)
    PeriodBar("2025 год", onPrevious = {}, onNext = {}, onOpen = {})
    PeriodBar("1 сен – 18 ноя 2026", onPrevious = {}, onNext = {}, onOpen = {}, previousEnabled = false)
}

@Composable
private fun SheetPreview(initial: PeriodPick) {
    PeriodSheetContent(
        initial = initial,
        today = today,
        years = listOf(2023, 2024, 2025, 2026),
        onApply = {},
        onDismiss = {},
        modifier = Modifier.clip(MtShapes.sheet).background(MoneyTrackerTheme.colors.surfaceContainerLow),
    )
}

@Composable
internal fun PeriodSheetGridSection() {
    SheetPreview(PeriodPick.Month(YearMonth(2026, Month.NOVEMBER)))
    SheetPreview(PeriodPick.Quarter(2026, 4))
}

@Composable
internal fun PeriodSheetOtherSection() {
    SheetPreview(PeriodPick.Year(2026))
    SheetPreview(PeriodPick.Range(LocalDate(2026, 9, 1), today))
}

@Composable
internal fun SwitchRowSection() {
    var regular by remember { mutableStateOf(true) }
    var savings by remember { mutableStateOf(false) }
    SwitchRow("Без регулярных", regular, { regular = it }, subtitle = "скрыть аренду, подписки и другие правила")
    SwitchRow("Вклад Ардшин", savings, { savings = it }, subtitle = "вне бюджета")
    SwitchRow(
        "Продукты",
        checked = true,
        onCheckedChange = {},
        leading = { CategoryAvatar("shopping_cart", CategoryColor.Green, size = 32.dp, iconSize = 18.dp) },
    )
}

@Composable
internal fun ShareBarRowSection() {
    val total = categories.sumOf { it.third.first }
    Column(Modifier.padding(horizontal = Spacing.space4)) {
        categories.forEach { (name, avatar, data) ->
            val (value, delta) = data
            ShareBarRow(
                name = name,
                amount = dram(value),
                fraction = value / 262_000f,
                share = if (value * 100 / total == 0L) "<1 %" else "${value * 100 / total} %",
                avatar = avatar,
                delta = delta,
                onClick = {},
            )
        }
        Text("Подкатегории", style = MoneyTrackerTheme.typography.titleSmall, color = MoneyTrackerTheme.colors.onSurface, modifier = Modifier.padding(top = Spacing.space3))
        listOf(
            Triple("Рестораны", "5 операций", 12_400L to DeltaValue.Change("+6 100", up = true)),
            Triple("Кофейни", "6 операций", 11_200L to DeltaValue.Change("−1 200", up = false)),
            Triple("Доставка", "3 операции", 5_300L to DeltaValue.Change("+2 400", up = true)),
        ).forEach { (name, count, data) ->
            ShareBarRow(name, dram(data.first), data.first / 12_400f, share = count, delta = data.second, amountWidth = 96.dp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space4), modifier = Modifier.padding(top = Spacing.space3)) {
            DeltaLabel(DeltaValue.Change("+7 300 ֏", up = true))
            DeltaLabel(DeltaValue.Change("−1 200 ֏ (−4 %)", up = false))
            DeltaLabel(DeltaValue.Same)
            DeltaLabel(DeltaValue.New)
        }
    }
}

@Composable
internal fun PaceProgressSection() {
    listOf(
        listOf("Продукты", "shopping_cart", 41_300, 60_000, "Ровно: 69 % денег за 60 % месяца"),
        listOf("Кафе", "restaurant", 28_900, 30_000, "Быстрее месяца: 96 % — осталось 1 100"),
        listOf("Транспорт", "local_taxi", 9_800, 18_000, "Медленнее месяца: 54 %"),
        listOf("Здоровье", "medication", 6_100, 15_000, "Медленнее месяца: 41 %"),
    ).forEachIndexed { index, row ->
        val spent = row[2] as Int
        val plan = row[3] as Int
        PaceProgress(
            name = row[0] as String,
            avatar = RowAvatar(row[1] as String, listOf(CategoryColor.Green, CategoryColor.Ochre, CategoryColor.Blue, CategoryColor.Pink)[index]),
            spent = groupDigits(spent),
            allocated = groupDigits(plan),
            fraction = spent.toFloat() / plan,
            marker = 0.6f,
            note = row[4] as String,
            warning = spent.toFloat() / plan > 0.9f,
            onClick = {},
        )
    }
}

private fun groupDigits(value: Int): String = dram(value.toLong()).substringBefore(' ')

private fun cells(vararg percents: Int): List<BudgetMatrixCell?> = percents.mapIndexed { index, p ->
    BudgetMatrixCell("$p %", p / 100f, over = p > 100, partial = index == percents.lastIndex)
}

@Composable
internal fun BudgetMatrixSection() {
    Column(Modifier.padding(horizontal = Spacing.space4)) {
        BudgetMatrixHeader(listOf("авг", "сен", "окт", "ноя"))
        BudgetMatrixRow("Кафе", cells(112, 108, 113, 96), avatar = RowAvatar("restaurant", CategoryColor.Ochre), onClick = {})
        BudgetMatrixRow("Жильё", cells(96, 96, 96, 100), avatar = RowAvatar("home", CategoryColor.Terracotta), onClick = {})
        BudgetMatrixRow("Продукты", cells(97, 103, 92, 69), avatar = RowAvatar("shopping_cart", CategoryColor.Green), onClick = {})
        BudgetMatrixRow("Транспорт", cells(88, 84, 89, 54), avatar = RowAvatar("local_taxi", CategoryColor.Blue), onClick = {})
        BudgetMatrixRow(
            "Спорт",
            listOf(null, BudgetMatrixCell("75 %", 0.75f, over = false), BudgetMatrixCell("100 %", 1f, over = false), BudgetMatrixCell("50 %", 0.5f, over = false, partial = true)),
            avatar = RowAvatar("pool", CategoryColor.Teal),
        )
        BudgetMatrixRow("Всего", cells(94, 95, 94, 71), emphasized = true)
    }
}

@Composable
internal fun CalendarSection() {
    var selected by remember { mutableIntStateOf(18) }
    CalendarMonthHeatmap(novemberDays, leadingBlanks = 6, selectedDay = selected, onSelectDay = { selected = it })
    HeatScale(note = "в тысячах ֏")
    WeekdayBars(
        listOf("пн" to 5100L, "вт" to 6300L, "ср" to 7900L, "чт" to 5600L, "пт" to 8200L, "сб" to 9400L, "вс" to 6800L)
            .map { (label, value) -> WeekdayBar(label, value, dram(value), isMax = value == 9400L) },
    )
}

private val monthNames = listOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь", "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")
private val firstWeekday = listOf(3, 6, 6, 2, 4, 0, 2, 5, 1, 3, 6, 1)
private val monthLength = listOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)

@Composable
internal fun CalendarYearSection() {
    val months = monthNames.mapIndexed { m, name ->
        HeatMonth(
            name = name,
            levels = (1..monthLength[m]).map { d ->
                val r = (d * 37 + m * 11) % 17
                when {
                    d == 10 -> HeatLevel.MAX
                    r < 4 -> HeatLevel.L1
                    r < 9 -> HeatLevel.L2
                    r < 14 -> HeatLevel.L3
                    else -> HeatLevel.L4
                }
            },
            leadingBlanks = firstWeekday[m],
            futureFromDay = when {
                m == 10 -> 19
                m > 10 -> 1
                else -> null
            },
        )
    }
    var selected by remember { mutableIntStateOf(10) }
    CalendarYearHeatmap(months, selectedMonth = selected, onSelectMonth = { selected = it })
}
