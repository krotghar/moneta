package app.moneytracker.feature.budget.state

import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.money.sum
import app.moneytracker.feature.budget.ui.RuDates
import kotlinx.datetime.YearMonth

/** Figures of one envelope the amount edit sheet starts from; all in the main currency. */
internal data class EnvelopeEditFigures(
    val was: Money,
    val available: Money,
    val carryover: Money,
    /** Spending of the month as a positive amount; refunds are apart. */
    val spent: Money,
    val refunds: Money,
    val free: Money,
    val lastMonthSpent: Money?,
) {
    companion object {
        fun of(envelope: EnvelopeUi, free: Money, lastMonthSpent: Money?): EnvelopeEditFigures {
            val currency = free.currency
            val activity = envelope.activity.lines.map { it.amount }
            return EnvelopeEditFigures(
                was = envelope.allocated.total,
                available = envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total),
                carryover = envelope.carryover?.total ?: Money.zero(currency),
                spent = -activity.filter { it.amountMinor < 0 }.sum(currency),
                refunds = activity.filter { it.amountMinor > 0 }.sum(currency),
                free = free,
                lastMonthSpent = lastMonthSpent,
            )
        }
    }
}

/** What the typed amount does to «Свободные». */
internal sealed interface FreeEffect {
    val before: Money
    val after: Money

    data class Unchanged(override val before: Money) : FreeEffect {
        override val after: Money get() = before
    }

    /** [amount] goes from the free money into the envelope. */
    data class Take(val amount: Money, override val before: Money, override val after: Money) : FreeEffect

    /** [amount] comes back to the free money. */
    data class Return(val amount: Money, override val before: Money, override val after: Money) : FreeEffect

    /** The increase leaves the free money below zero by [missing]; saving is still allowed. */
    data class Short(val missing: Money, override val before: Money, override val after: Money) : FreeEffect
}

internal enum class EditChipKind { CoverOverspending, LastMonth, ReturnRest, CloseFreeMinus, AsWas }

/** A quick amount: [label] for the chip, [value] for the field. */
internal data class EditChip(val kind: EditChipKind, val label: String, val value: Money)

/** Rules of the envelope amount edit sheet (2.18), apart from the UI. */
internal object EnvelopeEditor {

    fun freeEffect(figures: EnvelopeEditFigures, newMinor: Long): FreeEffect {
        val delta = Money(newMinor, figures.was.currency) - figures.was
        val before = figures.free
        val after = before - delta
        return when {
            delta.isZero -> FreeEffect.Unchanged(before)
            delta.amountMinor < 0 -> FreeEffect.Return(-delta, before, after)
            after.amountMinor < 0 -> FreeEffect.Short(-after, before, after)
            else -> FreeEffect.Take(delta, before, after)
        }
    }

    fun availableAfter(figures: EnvelopeEditFigures, newMinor: Long): Money =
        figures.available + Money(newMinor, figures.was.currency) - figures.was

    /**
     * «перенос 180 000 + распределено 20 000 − расход 37 500 + возвраты 1 200»; zero terms are left out, except the
     * allocation, a negative allocation is «распределено −5 000».
     */
    fun formula(figures: EnvelopeEditFigures, newMinor: Long): String {
        val allocated = Money(newMinor, figures.was.currency)
        val terms = buildList {
            if (!figures.carryover.isZero) add(signed("перенос", figures.carryover))
            add("+ распределено ${AllocateEditor.plain(allocated)}")
            if (!figures.spent.isZero) add("− расход ${AllocateEditor.plain(figures.spent)}")
            if (!figures.refunds.isZero) add("+ возвраты ${AllocateEditor.plain(figures.refunds)}")
        }
        return terms.joinToString(" ").removePrefix("+ ")
    }

    /**
     * Quick amounts in the order of the sheet; a chip whose value is already in the field ([currentMinor]) is left out.
     * «вернуть остаток» never takes the allocation below zero; while the free money is negative it becomes
     * «закрыть минус Свободных».
     */
    fun chips(figures: EnvelopeEditFigures, previousMonth: YearMonth, currentMinor: Long?): List<EditChip> {
        val was = figures.was
        val available = figures.available.amountMinor
        val chips = buildList {
            if (available < 0) {
                val cover = Money(-available, was.currency)
                add(EditChip(EditChipKind.CoverOverspending, "покрыть перерасход · ${AllocateEditor.plain(cover)}", was + cover))
            }
            figures.lastMonthSpent?.let {
                add(EditChip(EditChipKind.LastMonth, "как в ${RuDates.prepositional(previousMonth)} · ${AllocateEditor.plain(it)}", it))
            }
            if (available > 0 && was.amountMinor > 0) {
                val free = figures.free.amountMinor
                if (free < 0) {
                    val close = Money(minOf(-free, available, was.amountMinor), was.currency)
                    add(EditChip(EditChipKind.CloseFreeMinus, "закрыть минус Свободных · ${AllocateEditor.plain(close)}", was - close))
                } else {
                    val rest = Money(minOf(available, was.amountMinor), was.currency)
                    add(EditChip(EditChipKind.ReturnRest, "вернуть остаток · ${AllocateEditor.plain(rest)}", was - rest))
                }
            }
            add(EditChip(EditChipKind.AsWas, "как было · ${AllocateEditor.plain(was)}", was))
        }
        return chips.filter { it.value.amountMinor != currentMinor }
    }

    private fun signed(label: String, amount: Money): String =
        if (amount.amountMinor < 0) "− $label ${AllocateEditor.plain(-amount)}" else "+ $label ${AllocateEditor.plain(amount)}"
}
