package app.moneta.feature.operations.table.card

import app.moneta.core.budget.Envelope
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.rates.Conversion
import app.moneta.feature.operations.entry.logic.recordedText
import app.moneta.feature.operations.table.ASSISTANT_TAG
import app.moneta.feature.operations.table.TableBase
import app.moneta.feature.operations.table.logic.TableRefs
import app.moneta.feature.operations.table.logic.TableRow
import kotlinx.datetime.yearMonth

/** The parts of the operation card that the row of the table does not have. */
internal data class OperationCardUi(
    /** Under the amount: the same in the main currency, the original amount of a purchase, what a transfer brings. */
    val amountNote: String?,
    /** «Куда» of a transfer. */
    val toAccount: String?,
    /** «Внёс» and the name, or «Записано» and the moment when there is no family. */
    val authorLabel: String,
    val author: String,
    /** The envelope to show; `null` when the operation does not move one. */
    val envelopeTitle: String?,
)

/** «потрачено 32 000 ֏ из 50 000 ֏», «осталось 18 000 ֏» and the filled share of the bar. */
internal data class EnvelopeUi(val spent: String, val left: String, val overspent: Boolean, val share: Float)

internal object OperationCardMapper {

    fun map(row: TableRow, operation: Operation, refs: TableRefs): OperationCardUi {
        val details = operation.details
        val assistant = if (operation.tagIds.any { refs.names.tags[it]?.name == ASSISTANT_TAG }) ", через помощника" else ""
        val name = refs.authors[operation.meta.authorId]
        val recorded = recordedText(operation.meta.createdAt, null, refs.today)
        return OperationCardUi(
            amountNote = amountNote(row, details, refs),
            toAccount = (details as? OperationDetails.Transfer)?.let { refs.names.accounts[it.toAccountId]?.name },
            authorLabel = if (name != null) "Внёс" else recorded.substringBefore(' '),
            author = (name ?: recorded.substringAfter(' ')) + assistant,
            envelopeTitle = envelopeTitle(operation, refs),
        )
    }

    fun envelope(envelope: Envelope): EnvelopeUi {
        val left = envelope.available.total
        val spent = Money(-envelope.activity.total.amountMinor, left.currency)
        val given = Money(left.amountMinor + spent.amountMinor, left.currency)
        val overspent = left.amountMinor < 0
        return EnvelopeUi(
            spent = "потрачено ${formatAmount(spent, AmountSign.Auto)} из ${formatAmount(given, AmountSign.Auto)}",
            left = if (overspent) "перерасход ${formatAmount(-left, AmountSign.None)}" else "осталось ${formatAmount(left, AmountSign.None)}",
            overspent = overspent,
            share = if (overspent) 1f else if (given.amountMinor <= 0) 0f else (spent.amountMinor.toFloat() / given.amountMinor).coerceIn(0f, 1f),
        )
    }

    /** The other operations of the payee, the latest first. */
    fun others(operation: Operation, base: TableBase, limit: Int): List<TableRow> {
        val payee = operation.details.payeeId() ?: return emptyList()
        return base.operations.rows
            .filter { !it.planned && it.operation?.id != operation.id && it.operation?.details?.payeeId() == payee }
            .sortedByDescending { it.date }
            .take(limit)
    }

    private fun envelopeTitle(operation: Operation, refs: TableRefs): String? {
        val category = operation.details.categoryId()?.let(refs.names.categories::get)?.takeIf { it.kind != CategoryKind.INCOME } ?: return null
        if (refs.names.accounts[operation.details.primaryAccountId()]?.inBudget != true) return null
        val month = operation.date.yearMonth
        val whenText = if (month == refs.today.yearMonth) "" else " ${RuDates.inMonth(month, refs.today.year)}"
        return "Конверт «${category.name}»$whenText"
    }

    private fun amountNote(row: TableRow, details: OperationDetails, refs: TableRefs): String? {
        val secondary = row.secondary
        if (secondary != null) {
            val label = if (details is OperationDetails.Transfer) "Зачислено" else "Исходная сумма"
            return "$label ${formatAmount(secondary, AmountSign.None)}"
        }
        val main = refs.mainCurrency ?: return null
        val converted = row.mainMinor
        if (row.amount.currency == main || converted == null) return null
        val about = "≈ ${formatAmount(Money(converted, main), AmountSign.None, wholeUnits = true)}"
        var unit = 1L
        repeat(CurrencyMinorUnits.of(row.amount.currency)) { unit *= 10 }
        val rate = (refs.rates?.invoke(Money(unit, row.amount.currency), main, row.date) as? Conversion.Converted)?.result ?: return about
        return "$about по курсу ${formatAmount(rate, AmountSign.None)}"
    }
}
