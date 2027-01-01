package app.moneta.feature.budget.state

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.core.model.money.sum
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
    val lastMonth: LastMonth = LastMonth(),
    val role: EnvelopeRole = EnvelopeRole.Plain,
    /** Group coverage as the sheet shows it: plus for a subcategory, minus for the group's own envelope. */
    val covered: Money = Money.zero(was.currency),
    /** Subcategory: what is left in the group's own envelope after coverage. */
    val reserve: Money = Money.zero(was.currency),
    /** The group's own envelope: the overspending of the subcategories it could not cover. */
    val childrenUncovered: Money = Money.zero(was.currency),
) {
    companion object {
        fun of(
            envelope: EnvelopeUi,
            free: Money,
            lastMonth: LastMonth = LastMonth(),
            childrenUncovered: Money = Money.zero(free.currency),
        ): EnvelopeEditFigures {
            val currency = free.currency
            val activity = envelope.activity.lines.map { it.amount }
            return EnvelopeEditFigures(
                was = envelope.allocated.total,
                available = envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total),
                carryover = envelope.carryover?.total ?: Money.zero(currency),
                spent = -activity.filter { it.amountMinor < 0 }.sum(currency),
                refunds = activity.filter { it.amountMinor > 0 }.sum(currency),
                free = free,
                lastMonth = lastMonth,
                role = envelope.role,
                covered = envelope.covered?.total ?: Money.zero(currency),
                reserve = envelope.groupReserve ?: Money.zero(currency),
                childrenUncovered = childrenUncovered.takeIf { envelope.role == EnvelopeRole.Pool } ?: Money.zero(currency),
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

internal enum class EditChipKind { CoverOverspending, CoverChildren, LastMonth, LastSpent, ReturnRest, CloseFreeMinus, AsWas }

/** A quick amount: [label] for the chip, [value] for the field. */
internal data class EditChip(val kind: EditChipKind, val label: String, val value: Money)

/** Rules of the envelope amount edit sheet (2.18), apart from the UI. */
internal object EnvelopeEditor {

    /** Closing the sheet would lose [text]: it says another amount than the envelope [was] given. */
    fun typed(text: String, was: Money): Boolean = AllocateEditor.valueToSave(text, CurrencyMinorUnits.of(was.currency)) != was.amountMinor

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

    /**
     * What «Доступно» becomes with the typed amount. For a group the cover is approximate: how the queue of
     * subcategories shifts is not modelled, the exact figure comes after saving.
     */
    fun availableAfter(figures: EnvelopeEditFigures, newMinor: Long): Money {
        val delta = Money(newMinor, figures.was.currency) - figures.was
        val raw = figures.available - figures.covered + delta
        return when (figures.role) {
            EnvelopeRole.Child -> {
                val cover = minOf(maxOf(0L, -raw.amountMinor), (figures.covered + figures.reserve).amountMinor)
                raw + Money(cover, raw.currency)
            }
            EnvelopeRole.Pool -> {
                val give = minOf((-figures.covered + figures.childrenUncovered).amountMinor, maxOf(0L, raw.amountMinor))
                raw - Money(give, raw.currency)
            }
            EnvelopeRole.Plain -> raw
        }
    }

    /**
     * «осталось с ноября 180 000 + распределено 20 000 − потрачено 37 500 + возвраты 1 200»; zero terms are left out,
     * except the allocation, a negative allocation is «распределено −5 000».
     */
    fun formula(figures: EnvelopeEditFigures, newMinor: Long, previousMonth: YearMonth): String {
        val allocated = Money(newMinor, figures.was.currency)
        val terms = buildList {
            if (!figures.carryover.isZero) add(signed("осталось с ${RuDates.genitive(previousMonth)}", figures.carryover))
            add("+ распределено ${AllocateEditor.plain(allocated)}")
            if (!figures.spent.isZero) add("− потрачено ${AllocateEditor.plain(figures.spent)}")
            if (!figures.refunds.isZero) add("+ возвраты ${AllocateEditor.plain(figures.refunds)}")
            if (figures.role == EnvelopeRole.Child && figures.covered.amountMinor > 0) {
                add("+ покрыто родителем ${AllocateEditor.plain(figures.covered)}")
            }
            if (figures.role == EnvelopeRole.Pool && figures.covered.amountMinor < 0) {
                add("− покрыл перерасход ${AllocateEditor.plain(-figures.covered)}")
            }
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
            if (figures.role == EnvelopeRole.Pool && figures.childrenUncovered.amountMinor > 0) {
                val cover = figures.childrenUncovered + Money(maxOf(0L, -available), was.currency)
                add(EditChip(EditChipKind.CoverChildren, "покрыть перерасход подкатегорий · ${AllocateEditor.plain(cover)}", was + cover))
            } else if (available < 0) {
                val cover = Money(-available, was.currency)
                add(EditChip(EditChipKind.CoverOverspending, "покрыть перерасход · ${AllocateEditor.plain(cover)}", was + cover))
            }
            val month = RuDates.prepositional(previousMonth)
            figures.lastMonth.allocated?.let { add(EditChip(EditChipKind.LastMonth, "как в $month · ${AllocateEditor.plain(it)}", it)) }
            figures.lastMonth.spent?.let { add(EditChip(EditChipKind.LastSpent, "потрачено в $month · ${AllocateEditor.plain(it)}", it)) }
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
