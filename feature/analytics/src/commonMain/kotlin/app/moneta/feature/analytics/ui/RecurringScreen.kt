package app.moneta.feature.analytics.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.moneta.core.analytics.report.RecurringPattern
import app.moneta.core.analytics.report.RecurringReport
import app.moneta.core.analytics.report.recurring
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.MtAdaptiveSheet
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.nearAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.text.ReportName
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.money.Money
import app.moneta.core.model.recurring.RecurringPatternKey
import app.moneta.core.navigation.OperationEditorRoute
import app.moneta.core.navigation.RecurringFormRoute
import app.moneta.feature.analytics.navigation.ReportNav
import app.moneta.feature.analytics.navigation.reportViewModel
import app.moneta.feature.analytics.state.AnalyticsRefs
import app.moneta.feature.analytics.state.ReportData
import app.moneta.feature.analytics.state.ReportState
import kotlinx.datetime.LocalDate

private const val SHOWN_PAYMENTS = 4

@Composable
internal fun RecurringScreen(nav: ReportNav) {
    val viewModel = reportViewModel("recurring", Unit) { book, _, _ -> book.recurring() }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openKey by remember { mutableStateOf<RecurringPatternKey?>(null) }
    ReportScaffold(
        title = ReportName.Recurring.title,
        state = state,
        onBack = nav.back,
        onPeriodChange = null,
    ) { data ->
        val report = data.report
        if (data.book.isEmpty) {
            item { NoOperationsNote(nav) }
            return@ReportScaffold
        }
        if (report.patterns.isEmpty()) {
            item {
                CenteredNote(
                    icon = "event_repeat",
                    title = "Пока не видно повторов",
                    text = noRecurringText(data.book.fullMonthsOfHistory),
                )
            }
        } else {
            item(key = "head") { RecurringHead(data) }
            groupRecurring(report.patterns).forEach { (group, patterns) ->
                item(key = "group-${group.name}") {
                    ReportSectionHeader(
                        "${group.title} · ${patterns.size}",
                        icon = group.icon,
                    )
                }
                patterns.forEach { pattern ->
                    item(key = pattern.key.value + pattern.firstDate) { PatternRow(pattern, data) { openKey = pattern.key } }
                }
            }
        }
        if (report.hidden.isNotEmpty()) {
            item(key = "hidden") {
                ReportSectionHeader(countLabel(Words.HIDDEN, report.hidden.size), icon = "visibility_off")
            }
            report.hidden.forEach { pattern ->
                item(key = "hidden-" + pattern.key.value + pattern.firstDate) {
                    HiddenRow(pattern, data.refs) { viewModel.unhidePattern(pattern.key) }
                }
            }
        }
    }
    val ready = state as? ReportState.Ready<RecurringReport>
    val pattern = ready?.data?.report?.patterns?.firstOrNull { it.key == openKey }
    if (ready != null && pattern != null) {
        PatternSheet(
            pattern = pattern,
            data = ready.data,
            onDismiss = { openKey = null },
            onOpenOperation = { id ->
                openKey = null
                nav.open(OperationEditorRoute(id))
            },
            onHide = {
                openKey = null
                viewModel.hidePattern(pattern.key)
            },
            onMakeRegular = {
                openKey = null
                nav.open(makeRegularRoute(pattern))
            },
        )
    }
}

/** The rule form prefilled from the latest payment, repeating at the pattern's period. */
internal fun makeRegularRoute(pattern: RecurringPattern): RecurringFormRoute = RecurringFormRoute(
    fromOperationId = pattern.occurrences.maxBy { it.date }.operationId.value.toString(),
    unit = pattern.prefill.rule.unit.name,
    step = 1,
)

/** «Подписки / Музыка» (a subcategory path) or, with a comment or else a payee, «Подписки / Spotify». */
internal fun patternTitle(pattern: RecurringPattern, refs: AnalyticsRefs): String {
    val name = refs.categoryName(pattern.categoryId)
    val detail = listOfNotNull(pattern.comment, refs.payeeName(pattern.payeeId)).firstOrNull { !it.equals(name, ignoreCase = true) }
        ?: return refs.categoryPathName(pattern.categoryId)
    return "$name / $detail"
}

@Composable
private fun RecurringHead(data: ReportData<RecurringReport>) {
    val patterns = data.report.patterns
    val notRegular = patterns.filter { !it.isRegular }
    val main = data.book.mainCurrency
    fun annual(list: List<RecurringPattern>) = Money(list.sumOf { it.annualCost?.amountMinor ?: 0L }, main)
    val since = data.report.historyStart?.let { " · по истории с ${monthSinceText(it, data.today)}" }.orEmpty()
    val total = "Всего повторяющихся ${patterns.size} · ${annual(patterns).text()} в год$since"
    if (notRegular.isEmpty()) {
        MoneyHero("Все заведены регулярными · ${patterns.size}", annual(patterns).text(), since.removePrefix(" · ").ifEmpty { null }, suffix = "в год")
    } else {
        MoneyHero("Не заведены регулярными · ${notRegular.size}", annual(notRegular).text(), total, suffix = "в год")
    }
}

@Composable
private fun PatternRow(pattern: RecurringPattern, data: ReportData<RecurringReport>, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val avatar = data.refs.avatar(pattern.categoryId)
    val note = recurringNoteText(pattern, data.book.mainCurrency, data.today)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryAvatar(avatar.icon, avatar.color, size = 36.dp, iconSize = 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    patternTitle(pattern, data.refs),
                    style = typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    withCurrencyGlyphs(pattern.annualCost?.let { nearAmount(it) } ?: "—"),
                    style = MonetaTheme.amountTypography.medium.copy(fontSize = 15.sp, lineHeight = 22.sp),
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        withCurrencyGlyphs(recurrenceAmountText(pattern)),
                        style = typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (pattern.isRegular) {
                        MtIcon(MtIcons.PLANNED, size = 14.dp, tint = MonetaTheme.extendedColors.planned, contentDescription = "уже регулярная")
                    }
                }
                if (note != null) {
                    val strong = pattern.priceChange != null
                    Text(
                        withCurrencyGlyphs(note),
                        style = typography.bodySmall.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (strong) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

@Composable
private fun HiddenRow(pattern: RecurringPattern, refs: AnalyticsRefs, onRestore: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(patternTitle(pattern, refs), style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(withCurrencyGlyphs(recurrenceAmountText(pattern)), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        MtButton("Вернуть", onClick = onRestore, variant = ButtonVariant.Text)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PatternSheet(
    pattern: RecurringPattern,
    data: ReportData<RecurringReport>,
    onDismiss: () -> Unit,
    onOpenOperation: (String) -> Unit,
    onHide: () -> Unit,
    onMakeRegular: () -> Unit,
) {
    MtAdaptiveSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(
            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PatternContent(pattern, data, SHOWN_PAYMENTS, onOpenOperation) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MtButton("Не повторяется", onClick = onHide, variant = ButtonVariant.Text)
                    if (!pattern.isRegular) {
                        MtButton("Сделать регулярной", onClick = onMakeRegular, icon = "event_repeat")
                    }
                }
            }
        }
    }
}

/** What is known of a pattern, [actions] last; [payments] — how many of its payments are listed. */
@Composable
internal fun PatternContent(
    pattern: RecurringPattern,
    data: ReportData<*>,
    payments: Int,
    onOpenOperation: (String) -> Unit,
    actions: @Composable () -> Unit,
) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val refs = data.refs
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
        val avatar = refs.avatar(pattern.categoryId)
        CategoryAvatar(avatar.icon, avatar.color, size = 40.dp, iconSize = 24.dp)
        Column(Modifier.weight(1f)) {
            Text(refs.categoryPathName(pattern.categoryId), style = typography.titleMedium, color = colors.onSurface)
            val subtitle = listOfNotNull(
                recurrenceDetailText(pattern),
                refs.accountName(pattern.accountId),
                refs.payeeName(pattern.payeeId),
                pattern.comment?.let { "«$it»" },
            ).joinToString(" · ")
            Text(subtitle, style = typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        Tile("платёж", formatAmount(pattern.lastAmount, AmountSign.None), Modifier.weight(1f))
        Tile("в год", pattern.annualCost?.let { nearAmount(it) } ?: "нет курса", Modifier.weight(1f))
        pattern.priceChange?.let { Tile("подорожала", signedPercentText(it.ratio), Modifier.weight(1f)) }
    }
    Payments(pattern, data.today, payments, onOpenOperation)
    Text(recurringHowText(pattern.period, pattern.comment != null, pattern.byPayee), style = typography.bodySmall, color = colors.onSurfaceVariant)
    actions()
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    val colors = MonetaTheme.colors
    Column(
        modifier.background(colors.surfaceContainerHigh, MtShapes.md).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Text(withCurrencyGlyphs(value), style = MonetaTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Payments(pattern: RecurringPattern, today: LocalDate, shown: Int, onOpen: (String) -> Unit) {
    val colors = MonetaTheme.colors
    val typography = MonetaTheme.typography
    val newestFirst = pattern.occurrences.sortedByDescending { it.date }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Платежи", style = typography.labelMedium, color = colors.onSurfaceVariant)
        newestFirst.take(shown).forEachIndexed { index, payment ->
            val older = newestFirst.getOrNull(index + 1)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(payment.operationId.value.toString()) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(dayText(payment.date, today), style = typography.bodyMedium, color = colors.onSurface, modifier = Modifier.weight(1f))
                if (older != null && older.amount != payment.amount) {
                    Text(
                        "было ${older.amount.exactNumber()} ",
                        style = typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Text(
                    withCurrencyGlyphs(formatAmount(payment.amount, AmountSign.Minus)),
                    style = typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        val more = newestFirst.size - shown
        if (more > 0) {
            Text(
                "и ещё $more с ${monthSinceText(pattern.firstDate, today)}",
                style = typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}
