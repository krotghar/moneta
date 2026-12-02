package app.moneytracker.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneytracker.core.designsystem.icon.MtIcon
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.designsystem.theme.MoneyTrackerTheme
import app.moneytracker.core.designsystem.theme.MtShapes
import app.moneytracker.core.designsystem.theme.Spacing
import app.moneytracker.core.designsystem.theme.withCurrencyGlyphs
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth

/**
 * Summary widget: `surface-container-low`, `radius-lg`, padding 16, `title-small` [title] with `chevron_right`, the
 * whole card is one button. [placeholder] — dashed `outline-variant` border, no background and no chevron (not
 * enough history), [onClick] may then be null. [contentSpacing] — gap between the title and body items.
 */
@Composable
fun ReportCard(
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    placeholder: Boolean = false,
    contentSpacing: Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .then(
                if (placeholder) {
                    Modifier.dashedBorder(1.dp, colors.outlineVariant, MtShapes.lg)
                } else {
                    Modifier.background(colors.surfaceContainerLow)
                },
            )
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(contentSpacing),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MoneyTrackerTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.weight(1f))
            if (!placeholder && onClick != null) MtIcon("chevron_right", tint = colors.onSurfaceVariant)
        }
        content()
    }
}

/**
 * Period switcher 40 dp high: `‹` (40 dp text button), selected chip «calendar_month · [label] ▾» that calls
 * [onOpen], `›`. [nextEnabled] false — the current period, `›` at 0.38.
 */
@Composable
fun PeriodBar(
    label: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    previousEnabled: Boolean = true,
    nextEnabled: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().height(40.dp).padding(horizontal = Spacing.space1),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton("chevron_left", "Предыдущий период", previousEnabled, onPrevious)
        MtFilterChip(label, selected = true, onClick = onOpen, dropdown = true, leadingIcon = "calendar_month")
        RoundIconButton("chevron_right", "Следующий период", nextEnabled, onNext)
    }
}

@Composable
private fun RoundIconButton(icon: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(MtShapes.full)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = description, tint = MoneyTrackerTheme.colors.onSurfaceVariant)
    }
}

/** What the «Период» sheet picks; the feature maps it to its own period type. */
@Immutable
sealed interface PeriodPick {
    data class Month(val month: YearMonth) : PeriodPick
    data class Quarter(val year: Int, val quarter: Int) : PeriodPick
    data class Year(val year: Int) : PeriodPick
    data class Range(val from: LocalDate, val to: LocalDate) : PeriodPick
}

/**
 * Bottom sheet «Период» (wraps `ModalBottomSheet`, `DialogSystemBars`, scrim token): segment Месяц / Квартал / Год /
 * Свой; month grid of a year with ‹ › (months after [today] disabled, no year after today's), quarter grid 2×2
 * (future disabled), grid of [years] (with data, 3 columns); «Свой» — fields «С» / «По» opening
 * [RuDatePickerDialog] (no dates after [today], «По» ≥ «С») and chips «Последние 30 дней», «90 дней», «С начала
 * года», «12 месяцев»; under «Свой» (and for Квартал / Год) the note «Темп месяца и тренды считаются по месяцам — для
 * …они берут его последний месяц.». Buttons «Отмена» / «Показать» → [onApply]. Opens on the kind of [initial].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodSheet(
    initial: PeriodPick,
    today: LocalDate,
    years: List<Int>,
    onApply: (PeriodPick) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = MtShapes.sheet,
        containerColor = colors.surfaceContainerLow,
        scrimColor = colors.scrim,
        dragHandle = {
            Box(Modifier.padding(top = Spacing.space2).size(32.dp, 4.dp).clip(MtShapes.full).background(colors.outline))
        },
    ) {
        DialogSystemBars()
        PeriodSheetContent(initial, today, years, onApply, onDismiss, Modifier.navigationBarsPadding())
    }
}

private val KIND_LABELS = listOf("Месяц", "Квартал", "Год", "Свой")
private val MONTH_LABELS = listOf("Янв", "Фев", "Мар", "Апр", "Май", "Июн", "Июл", "Авг", "Сен", "Окт", "Ноя", "Дек")
private val QUARTER_LABELS = listOf("I квартал", "II квартал", "III квартал", "IV квартал")

private enum class DateField { From, To }

/** Body of [PeriodSheet] without the sheet window, so the showcase can render it. */
@Composable
internal fun PeriodSheetContent(
    initial: PeriodPick,
    today: LocalDate,
    years: List<Int>,
    onApply: (PeriodPick) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val shownYears = remember(years, today) { years.filter { it <= today.year }.sorted() }
    var kind by remember { mutableStateOf(kindOf(initial)) }
    var month by remember { mutableStateOf((initial as? PeriodPick.Month)?.month ?: YearMonth(today.year, today.month)) }
    var quarter by remember { mutableStateOf(initial as? PeriodPick.Quarter ?: PeriodPick.Quarter(today.year, quarterOf(today))) }
    var year by remember { mutableStateOf((initial as? PeriodPick.Year)?.year ?: today.year) }
    var range by remember { mutableStateOf(initial as? PeriodPick.Range ?: quickRange(QuickRange.Last30Days, today)) }
    var gridYear by remember {
        mutableStateOf(
            when (initial) {
                is PeriodPick.Month -> initial.month.year
                is PeriodPick.Quarter -> initial.year
                else -> today.year
            },
        )
    }
    var editing by remember { mutableStateOf<DateField?>(null) }
    val minYear = shownYears.firstOrNull()?.coerceAtMost(gridYear) ?: gridYear

    Column(
        modifier.fillMaxWidth().padding(start = Spacing.space4, end = Spacing.space4, top = Spacing.space4, bottom = Spacing.space6),
        verticalArrangement = Arrangement.spacedBy(Spacing.space4),
    ) {
        Text("Период", style = typography.titleLarge, color = colors.onSurface)
        MtSegmentedButton(KIND_LABELS, kind, onSelect = { kind = it }, showCheck = false)
        when (kind) {
            0, 1 -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton("chevron_left", "Предыдущий год", gridYear > minYear) { gridYear-- }
                    Text(
                        gridYear.toString(),
                        style = typography.titleMedium,
                        color = colors.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    RoundIconButton("chevron_right", "Следующий год", gridYear < today.year) { gridYear++ }
                }
                if (kind == 0) {
                    PillGrid(
                        labels = MONTH_LABELS,
                        columns = 4,
                        selected = { month == YearMonth(gridYear, Month.entries[it]) },
                        enabled = { isMonthEnabled(YearMonth(gridYear, Month.entries[it]), today) },
                        onPick = { month = YearMonth(gridYear, Month.entries[it]) },
                    )
                } else {
                    PillGrid(
                        labels = QUARTER_LABELS,
                        columns = 2,
                        selected = { quarter == PeriodPick.Quarter(gridYear, it + 1) },
                        enabled = { isQuarterEnabled(gridYear, it + 1, today) },
                        onPick = { quarter = PeriodPick.Quarter(gridYear, it + 1) },
                    )
                    MonthlyNote("квартала")
                }
            }
            2 -> {
                Text("Годы с данными", style = typography.titleMedium, color = colors.onSurface)
                PillGrid(
                    labels = shownYears.map { it.toString() },
                    columns = 3,
                    selected = { shownYears[it] == year },
                    enabled = { true },
                    onPick = { year = shownYears[it] },
                )
                MonthlyNote("года")
            }
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3)) {
                    DateBox("С", range.from, editing == DateField.From, Modifier.weight(1f)) { editing = DateField.From }
                    DateBox("По", range.to, editing == DateField.To, Modifier.weight(1f)) { editing = DateField.To }
                }
                ChipRow {
                    QuickRange.entries.forEach { quick ->
                        val value = quickRange(quick, today)
                        MtFilterChip(quick.label, selected = range == value, onClick = { range = value }, compact = true)
                    }
                }
                MonthlyNote("своего диапазона")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.End)) {
            MtButton("Отмена", onClick = onDismiss, variant = ButtonVariant.Text)
            MtButton("Показать", onClick = {
                onApply(
                    when (kind) {
                        0 -> PeriodPick.Month(month)
                        1 -> quarter
                        2 -> PeriodPick.Year(year)
                        else -> range
                    },
                )
            })
        }
    }

    editing?.let { field ->
        RuDatePickerDialog(
            initial = if (field == DateField.From) range.from else range.to,
            onPick = { picked ->
                range = if (field == DateField.From) rangeWithFrom(range, picked, today) else rangeWithTo(range, picked, today)
            },
            onDismiss = { editing = null },
            maxDate = today,
        )
    }
}

private fun kindOf(pick: PeriodPick): Int = when (pick) {
    is PeriodPick.Month -> 0
    is PeriodPick.Quarter -> 1
    is PeriodPick.Year -> 2
    is PeriodPick.Range -> 3
}

@Composable
private fun MonthlyNote(of: String) {
    Text(
        "Темп месяца и тренды считаются по месяцам — для $of они берут его последний месяц.",
        style = MoneyTrackerTheme.typography.bodySmall,
        color = MoneyTrackerTheme.colors.onSurfaceVariant,
    )
}

@Composable
private fun PillGrid(
    labels: List<String>,
    columns: Int,
    selected: (Int) -> Boolean,
    enabled: (Int) -> Boolean,
    onPick: (Int) -> Unit,
) {
    val colors = MoneyTrackerTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        labels.indices.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                row.forEach { index ->
                    val on = selected(index)
                    val active = enabled(index)
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(MtShapes.full)
                            .background(if (on) colors.primary else Color.Transparent)
                            .selectable(selected = on, enabled = active, role = Role.RadioButton) { onPick(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            labels[index],
                            style = MoneyTrackerTheme.typography.labelLarge,
                            color = when {
                                on -> colors.onPrimary
                                active -> colors.onSurface
                                else -> colors.onSurface.copy(alpha = 0.38f)
                            },
                            maxLines = 1,
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DateBox(label: String, date: LocalDate, focused: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MoneyTrackerTheme.colors
    Column(
        modifier
            .clip(MtShapes.sm)
            .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.outline, MtShapes.sm)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.space3, vertical = Spacing.space2),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Text(label, style = MoneyTrackerTheme.typography.labelMedium, color = if (focused) colors.primary else colors.onSurfaceVariant)
        Text(fullDate(date), style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Full-width row: [title] (`body-large`), optional [subtitle] (`body-small`, variant) and a switch on the right. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(withCurrencyGlyphs(title), style = MoneyTrackerTheme.typography.bodyLarge, color = colors.onSurface)
            if (subtitle != null) {
                Text(withCurrencyGlyphs(subtitle), style = MoneyTrackerTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Change against a base, as the reports show it. Texts are formatted by the caller («+8 700», «−1 200 ֏ (−4 %)»). */
@Immutable
sealed interface DeltaValue {
    /** [up] — arrow_upward, else arrow_downward; neutral `on-surface`, never red. */
    data class Change(val text: String, val up: Boolean) : DeltaValue
    /** «как было», `remove` icon, `on-surface-variant`. */
    data object Same : DeltaValue
    /** «новая», `fiber_new` icon. */
    data object New : DeltaValue
}

/** Arrow (14 dp) + text in `body-small` by default, tabular figures, no wrap. */
@Composable
fun DeltaLabel(delta: DeltaValue, modifier: Modifier = Modifier) {
    val colors = MoneyTrackerTheme.colors
    val (icon, text) = when (delta) {
        is DeltaValue.Change -> (if (delta.up) "arrow_upward" else "arrow_downward") to delta.text
        DeltaValue.Same -> "remove" to "как было"
        DeltaValue.New -> "fiber_new" to "новая"
    }
    val color = if (delta == DeltaValue.Same) colors.onSurfaceVariant else colors.onSurface
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        MtIcon(icon, size = 14.dp, tint = color)
        Text(
            withCurrencyGlyphs(text),
            style = MoneyTrackerTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Avatar of a [ShareBarRow] / [PaceProgress] / matrix row: category icon on its `cat-N` circle. */
@Immutable
data class RowAvatar(val icon: String, val color: CategoryColor)

private val BarShape = RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp)

/**
 * Category share row of the reports: grid «avatar 32 | name · [share] | [amount] (fixed [amountWidth], right)» over
 * «bar of [fraction] (of the maximum, `chart-expense` on `surface-container-highest`, 6 dp, right end rounded) |
 * [delta]». [compact] — summary widget: no avatar, row 1 «name | amount», row 2 «bar | share» (share on the right,
 * `on-surface-variant`). [onClick] null — not clickable.
 */
@Composable
fun ShareBarRow(
    name: String,
    amount: String,
    fraction: Float,
    modifier: Modifier = Modifier,
    share: String? = null,
    avatar: RowAvatar? = null,
    delta: DeltaValue? = null,
    compact: Boolean = false,
    amountWidth: Dp = 92.dp,
    onClick: (() -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    val clickModifier = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
    if (compact) {
        Column(modifier.fillMaxWidth().then(clickModifier), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = typography.bodyMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                AmountText(amount, MoneyTrackerTheme.amountTypography.medium.copy(fontSize = 14.sp, lineHeight = 20.sp), colors.onSurface)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
                ShareBar(fraction, Modifier.weight(1f))
                if (share != null) {
                    Text(
                        share,
                        style = typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        modifier = Modifier.defaultMinSize(minWidth = 32.dp),
                    )
                }
            }
        }
        return
    }
    Row(
        modifier.fillMaxWidth().then(clickModifier).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (avatar != null) CategoryAvatar(avatar.icon, avatar.color, size = 32.dp, iconSize = 18.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildAnnotatedString {
                        append(name)
                        if (share != null) {
                            withStyle(SpanStyle(fontSize = 12.sp, color = colors.onSurfaceVariant)) { append(" · $share") }
                        }
                    },
                    style = typography.bodyLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(amountWidth), contentAlignment = Alignment.CenterEnd) {
                    AmountText(amount, MoneyTrackerTheme.amountTypography.medium.copy(fontSize = 15.sp, lineHeight = 22.sp), colors.onSurface)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
                ShareBar(fraction, Modifier.weight(1f))
                Box(Modifier.width(amountWidth), contentAlignment = Alignment.CenterEnd) {
                    if (delta != null) DeltaLabel(delta)
                }
            }
        }
    }
}

@Composable
private fun ShareBar(fraction: Float, modifier: Modifier) {
    Box(modifier.height(6.dp).clip(BarShape).background(MoneyTrackerTheme.colors.surfaceContainerHighest)) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0.015f, 1f))
                .fillMaxHeight()
                .clip(BarShape)
                .background(MoneyTrackerTheme.extendedColors.chartExpense),
        )
    }
}

/**
 * Envelope pace (`mt-bp` with a marker): head «avatar | [name] | [spent] из [allocated]», track with the spent
 * [fraction] (clamped to 1, `budget-ok`; [warning] — `budget-warn` fill and spent text) and a 2 dp `on-surface`
 * vertical [marker] at the share of the month passed; foot [note].
 */
@Composable
fun PaceProgress(
    name: String,
    avatar: RowAvatar,
    spent: String,
    allocated: String,
    fraction: Float,
    marker: Float,
    note: String,
    modifier: Modifier = Modifier,
    warning: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    val accent = if (warning) extended.budgetWarn else extended.budgetOk
    Column(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.md)
            .background(colors.surfaceContainerLow)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.space3, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryAvatar(avatar.icon, avatar.color, size = 32.dp, iconSize = 18.dp)
            Text(
                name,
                style = MoneyTrackerTheme.typography.titleMedium.copy(fontSize = 15.sp),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                withCurrencyGlyphs("$spent ") + buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = colors.onSurfaceVariant)) { append("из $allocated") }
                },
                style = MoneyTrackerTheme.amountTypography.medium.copy(fontSize = 15.sp),
                color = if (warning) extended.budgetWarn else colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(8.dp)) {
            Box(Modifier.fillMaxWidth().height(8.dp).clip(MtShapes.xs).background(colors.surfaceContainerHighest)) {
                Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(accent))
            }
            Box(
                Modifier
                    .offset(x = maxWidth * marker.coerceIn(0f, 1f) - 1.dp)
                    .requiredSize(2.dp, 14.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(colors.onSurface),
            )
        }
        Text(
            withCurrencyGlyphs(note),
            style = MoneyTrackerTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = colors.onSurfaceVariant,
        )
    }
}

/** Cell of the plan/fact matrix: «96 %» and a mini bar of [fraction]; [over] (>100 %) — `budget-over`, bold text. */
@Immutable
data class BudgetMatrixCell(val text: String, val fraction: Float, val over: Boolean, val partial: Boolean = false)

private val MatrixColumn = 52.dp
private val MatrixGap = 6.dp

/**
 * Header of the matrix: [nameLabel] over the name column and month [columns] («авг», «ноя»), `label-medium` variant;
 * the last (current) month in `on-surface`. A divider under it.
 */
@Composable
fun BudgetMatrixHeader(columns: List<String>, modifier: Modifier = Modifier, nameLabel: String = "Конверт") {
    val colors = MoneyTrackerTheme.colors
    val style = MoneyTrackerTheme.typography.labelMedium
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(MatrixGap), verticalAlignment = Alignment.Bottom) {
            Text(nameLabel, style = style, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1)
            columns.forEachIndexed { index, label ->
                Text(
                    label,
                    style = style,
                    color = if (index == columns.lastIndex) colors.onSurface else colors.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(MatrixColumn),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
    }
}

/**
 * Envelope row of the matrix: avatar 28 + [name] (or no avatar for «Всего», [emphasized] bold: a divider above and
 * texts only) and one cell per column; `null` — «—». Bars of partial (current month) cells at 0.6 alpha.
 */
@Composable
fun BudgetMatrixRow(
    name: String,
    cells: List<BudgetMatrixCell?>,
    modifier: Modifier = Modifier,
    avatar: RowAvatar? = null,
    emphasized: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = MoneyTrackerTheme.colors
    val typography = MoneyTrackerTheme.typography
    Column(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)) {
        if (emphasized) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outlineVariant))
        Row(
            Modifier.padding(vertical = if (emphasized) Spacing.space2 else 7.dp),
            horizontalArrangement = Arrangement.spacedBy(MatrixGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = Alignment.CenterVertically) {
                if (avatar != null) CategoryAvatar(avatar.icon, avatar.color, size = 28.dp, iconSize = 16.dp)
                Text(
                    name,
                    style = if (emphasized) typography.bodySmall.copy(fontWeight = FontWeight.SemiBold) else typography.bodyMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            cells.forEach { cell -> MatrixCell(cell, emphasized) }
        }
    }
}

@Composable
private fun MatrixCell(cell: BudgetMatrixCell?, emphasized: Boolean) {
    val colors = MoneyTrackerTheme.colors
    val extended = MoneyTrackerTheme.extendedColors
    val textStyle = MoneyTrackerTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    Column(Modifier.width(MatrixColumn), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (cell == null) {
            Text("—", style = textStyle, color = colors.onSurfaceVariant)
            return@Column
        }
        Text(
            cell.text,
            style = textStyle.copy(fontWeight = if (cell.over || emphasized) FontWeight.SemiBold else FontWeight.Normal),
            color = if (cell.over) extended.budgetOver else colors.onSurface,
            maxLines = 1,
            softWrap = false,
        )
        if (!emphasized) {
            val fill = when {
                cell.over -> extended.budgetOver
                cell.partial && cell.fraction >= 0.95f -> extended.budgetWarn
                else -> extended.budgetOk
            }
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.surfaceContainerHighest)) {
                Box(
                    Modifier
                        .fillMaxWidth(cell.fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .alpha(if (cell.partial) 0.6f else 1f)
                        .background(fill),
                )
            }
        }
    }
}
