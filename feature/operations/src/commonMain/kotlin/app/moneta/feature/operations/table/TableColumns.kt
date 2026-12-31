package app.moneta.feature.operations.table

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.WindowLayout
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.content.OperationMark
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.table.MtCellEdit
import app.moneta.core.designsystem.table.MtCellOutcome
import app.moneta.core.designsystem.table.MtCellScope
import app.moneta.core.designsystem.table.MtTableColumn
import app.moneta.core.designsystem.table.mtCheckColumn
import app.moneta.core.designsystem.theme.ExtendedColors
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.categoryId
import app.moneta.feature.operations.table.logic.EditAccess
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.AmountResult
import app.moneta.feature.operations.table.logic.EditField
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.TableRow
import kotlinx.datetime.LocalDate

internal object TableColumn {
    const val DATE = "date"
    const val PAYEE = "payee"
    const val CATEGORY = "category"
    const val ACCOUNT = "account"
    const val COMMENT = "comment"
    const val AUTHOR = "author"
    const val AMOUNT = "amount"
}

/** The tag the family's assistant puts on what it writes. */
internal const val ASSISTANT_TAG = "ai"

private const val REPEATED_DATE_ALPHA = 0.42f

/** The narrowest window with the comment column on [WideSize.Compact]. */
private val CommentFrom = 1024.dp

/** Which columns fit the window and how wide they are at least. */
internal class TableWidths(
    val date: Dp,
    val payee: Dp,
    val payeeWeight: Float,
    val category: Dp,
    val categoryWeight: Float,
    val account: Dp,
    /** `null` — no column: the tags go after the payee. */
    val comment: Dp?,
    val commentWeight: Float,
    val author: Dp?,
    val amount: Dp,
    val weekday: Boolean,
) {
    companion object {
        fun of(window: WindowLayout): TableWidths = when (window.size) {
            WideSize.Medium -> TableWidths(60.dp, 120.dp, 1.2f, 130.dp, 1.3f, 112.dp, null, 0f, null, 118.dp, weekday = false)
            WideSize.ExtraLarge -> TableWidths(78.dp, 180.dp, 1f, 230.dp, 1.2f, 170.dp, 200.dp, 1.3f, 64.dp, 150.dp, weekday = true)
            else -> TableWidths(
                60.dp, 130.dp, 1.1f, 150.dp, 1.2f, 124.dp, 90.dp.takeIf { window.width >= CommentFrom }, 0.9f, null, 122.dp, weekday = false,
            )
        }
    }
}

/** [content] is read while drawing: a new list of rows does not need new columns. */
internal class TableLook(
    val widths: TableWidths,
    val colors: ExtendedColors,
    val showAuthor: Boolean,
    /** Behind a sign that is not of a category. */
    val circle: Color,
    val content: () -> TableUiState.Content?,
)

/** The columns by [look]; they hold no row of their own, so they are kept while the window and the theme are the same. */
internal fun tableColumns(look: TableLook, edits: OperationEdits, checkColor: Color): List<MtTableColumn<TableRow>> {
    val widths = look.widths
    val colors = look.colors

    fun access(row: TableRow, field: EditField): EditAccess = look.content()?.base?.access(row, field) ?: EditAccess.None(null)

    fun reason(row: TableRow, field: EditField): String? = when (val access = access(row, field)) {
        EditAccess.Allowed -> null
        is EditAccess.InForm -> access.reason
        is EditAccess.None -> access.reason
    }

    fun notWritten(row: TableRow): (MtCellOutcome, String) -> Unit = { outcome, text ->
        if (outcome == MtCellOutcome.NotWritten && text.isNotBlank()) edits.notWritten(text, row.title)
    }

    fun highlight(text: String): String = look.content()?.search?.highlightIn(text).orEmpty()

    fun hint(vararg parts: String?): String? = parts.filter { !it.isNullOrEmpty() }.joinToString(" · ").ifEmpty { null }

    fun MtCellScope.tags(tags: List<TagLabel>) = tags.forEach { tag(it.name, colors.tag(it.color), it.icon) }

    fun MtCellScope.tagsWidth(tags: List<TagLabel>): Dp = tags.fold(0.dp) { sum, tag -> sum + tagWidth(tag.name, tag.icon) }

    return listOfNotNull(
        mtCheckColumn(checkColor),
        MtTableColumn(
            TableColumn.DATE, "Дата", widths.date, sortable = true,
            hint = { row ->
                val base = look.content()?.base
                hint(fullDate(row.date), base?.dayTotal(row.date)?.let { "расходы за день $it" })
            },
        ) { row ->
            val content = look.content()
            val repeated = content != null && content.firstOfDay.isNotEmpty() && row.key !in content.firstOfDay
            val color = if (row.planned) colors.planned else muted
            text(
                row.dateText(widths.weekday),
                if (repeated) color.copy(alpha = REPEATED_DATE_ALPHA) else color,
            )
        },
        MtTableColumn(
            TableColumn.PAYEE, "Получатель", widths.payee, widths.payeeWeight,
            framed = { access(it, EditField.Payee) == EditAccess.Allowed },
            edit = { row -> MtCellEdit(row.payee, "Получатель", { text -> row.edit { edits.setPayee(it, text) } }, onClose = notWritten(row)) },
            editable = { access(it, EditField.Payee) == EditAccess.Allowed },
            hint = { hint(it.title, it.plannedNote(look.content()?.base?.refs?.today), reason(it, EditField.Payee)) },
        ) { row ->
            val color = if (row.planned) colors.planned else content
            if (widths.comment != null) {
                text(row.title, color, highlight = highlight(row.title))
            } else {
                val waits = row.occurrence != null && look.content()?.base?.refs?.today?.let { row.date <= it } == true
                val note = if (waits) tagWidth(WAITS) else 0.dp
                text(row.title, color, keep = note + tagsWidth(row.tags), highlight = highlight(row.title))
                if (waits) tag(WAITS, colors.planned)
                tags(row.tags)
            }
        },
        MtTableColumn(
            TableColumn.CATEGORY, "Категория", widths.category, widths.categoryWeight,
            framed = { access(it, EditField.Category) == EditAccess.Allowed },
            hint = { hint(it.category, reason(it, EditField.Category)) },
        ) { row ->
            val visual = row.visual
            when {
                row.uncategorized -> {
                    avatar(MtIcons.UNCATEGORIZED, muted, circle = look.circle)
                    text(SORT_OUT, colors.budgetWarn)
                }
                row.hasCategory && visual is OperationAvatar.Category -> {
                    if (row.planned) avatar(visual.icon, colors.planned, dashed = true) else avatar(visual.icon, colors.category(visual.color))
                    text(row.category, if (row.planned) colors.planned else content, highlight = highlight(row.category))
                }
                else -> {
                    val color = if (row.planned) colors.planned else muted
                    avatar(visual.iconName, color, dashed = row.planned, circle = look.circle)
                    text(row.category, color)
                }
            }
        },
        MtTableColumn(
            TableColumn.ACCOUNT, "Счёт", widths.account,
            hint = { hint(it.accountName, reason(it, EditField.Account)) },
        ) { row -> text(row.accountName, if (row.planned) colors.planned else muted, highlight = highlight(row.accountName)) },
        widths.comment?.let { min ->
            MtTableColumn(
                TableColumn.COMMENT, "Комментарий", min, widths.commentWeight,
                framed = { access(it, EditField.Comment) == EditAccess.Allowed },
                edit = { row ->
                    MtCellEdit(row.comment, "Комментарий", { text -> row.edit { edits.apply(it, FieldEdit.SetComment(text)) } }, onClose = notWritten(row))
                },
                editable = { access(it, EditField.Comment) == EditAccess.Allowed },
                hint = { hint(it.plannedNote(look.content()?.base?.refs?.today), it.comment) },
            ) { row ->
                val note = row.plannedNote(look.content()?.base?.refs?.today)
                if (note != null) text(note, colors.planned)
                tags(row.tags)
                when (row.mark) {
                    OperationMark.Refund -> icon(MtIcons.REFUND, muted, 16.dp)
                    OperationMark.Recurring -> icon(MtIcons.PLANNED, muted, 16.dp)
                    null -> Unit
                }
                text(row.comment, if (row.planned) colors.planned else muted, highlight = highlight(row.comment))
            }
        },
        widths.author?.takeIf { look.showAuthor }?.let { min ->
            MtTableColumn(TableColumn.AUTHOR, "Кто", min, hint = { it.author }) { row -> text(row.author.orEmpty(), muted) }
        },
        MtTableColumn(
            TableColumn.AMOUNT, "Сумма", widths.amount, end = true, sortable = true,
            framed = { access(it, EditField.Amount) == EditAccess.Allowed },
            edit = { row ->
                MtCellEdit(
                    row.amountInput(), "Сумма",
                    { text -> row.amountOf(text)?.let { minor -> row.edit { edits.apply(it, FieldEdit.SetAmount(minor)) } } ?: false },
                    keyboardType = KeyboardType.Decimal,
                    end = true,
                    onClose = notWritten(row),
                )
            },
            editable = { access(it, EditField.Amount) == EditAccess.Allowed },
            hint = { row -> hint(row.secondaryText(), look.content()?.base?.let { row.mainText(it) }, reason(row, EditField.Amount)) },
        ) { row ->
            val color = when {
                row.planned -> colors.planned
                row.amountKind == AmountKind.Income -> colors.amountIncome
                row.amountKind == AmountKind.Transfer && !row.leavesBudget(look.content()?.base) -> muted
                else -> content
            }
            val main = look.content()?.base?.let { row.mainText(it) }
            if (main == null) {
                text(row.amountText, color, highlight = highlight(row.amountText))
            } else {
                lines(row.amountText, main, color, highlight = highlight(row.amountText))
            }
        },
    )
}

private fun TableRow.edit(write: (OperationId) -> Unit): Boolean {
    write(operation?.id ?: return false)
    return true
}

private fun TableRow.amountInput(): String = AmountExpression.ofMinor(amount.amountMinor, CurrencyMinorUnits.of(amount.currency)).operands.single()

/** What is typed, in minor units of the account; `null` — not a positive amount. */
private fun TableRow.amountOf(text: String): Long? {
    val digits = CurrencyMinorUnits.of(amount.currency)
    return (AmountExpression.parse(text, digits, amount.currency)?.evaluate(digits) as? AmountResult.Value)?.minor
}

private const val WAITS = "ждёт"
private const val SORT_OUT = "Разнести"

private val TagLabel.icon: String? get() = "smart_toy".takeIf { name == ASSISTANT_TAG }

/** «28 января 2027, чт». */
private fun fullDate(date: LocalDate): String = "${RuDates.dayMonth(date)} ${date.year}, ${RuDates.weekdayShort(date.dayOfWeek)}"

internal val TableRow.details: OperationDetails? get() = operation?.details ?: occurrence?.rule?.details

internal val TableRow.hasCategory: Boolean get() = details?.categoryId() != null

/** «ждёт с 28 ноя», «ждёт сегодня», «по плану»; `null` for what has happened. */
internal fun TableRow.plannedNote(today: LocalDate?): String? = when {
    !planned || today == null -> null
    occurrence == null || date > today -> "по плану"
    date == today -> "ждёт сегодня"
    else -> "ждёт с ${RuDates.dayMonthShort(date, today)}"
}

/** A transfer out of the budget is spending of the budget: it is written in full strength. */
private fun TableRow.leavesBudget(base: TableBase?): Boolean {
    val transfer = details as? OperationDetails.Transfer ?: return false
    return base?.refs?.names?.accounts?.get(transfer.toAccountId)?.inBudget == false
}

/** What a foreign purchase cost there, or what a transfer between currencies brings. */
internal fun TableRow.secondaryText(): String? = secondary?.let {
    "${if (details is OperationDetails.Transfer) "→" else "исходная сумма"} ${formatAmount(it, AmountSign.None)}"
}

/** «≈ 7 800 ֏» for an account in another currency than the main one. */
internal fun TableRow.mainText(base: TableBase): String? {
    val main = base.refs.mainCurrency ?: return null
    if (amount.currency == main) return null
    return mainMinor?.let { "≈ ${formatAmount(Money(it, main), AmountSign.None, wholeUnits = true)}" }
}

/** What a screen reader says of the row. */
internal fun TableRow.description(today: LocalDate): String = listOfNotNull(
    RuDates.dayMonth(date),
    title,
    category.takeIf { it != title },
    accountName,
    plannedNote(today),
    comment.ifEmpty { null },
    tags.takeIf { it.isNotEmpty() }?.joinToString { it.name },
    amountText,
).joinToString(", ")
