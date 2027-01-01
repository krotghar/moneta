package app.moneta.feature.budget.ios

import app.moneta.core.designsystem.content.EnvelopeNote
import app.moneta.core.designsystem.content.EnvelopeRowUi
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.content.PlannedRowUiContent
import app.moneta.core.designsystem.content.SumLine
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.ExpectedIncomeUi

/** What a text says besides its words. */
internal enum class Tone { Plain, Quiet, Over, Tint, Good }

/** The sign at the start of a row: of a category in a circle, or a plain one of [tone]. */
internal data class RowSign(val symbol: String, val color: CategoryColor? = null, val tone: Tone = Tone.Plain)

internal fun CategoryVisual.sign() = RowSign(icon, color)

/** A row of the budget lists. [spoken] — the whole of it in one phrase. */
internal data class LineUi(
    val title: String,
    val value: String = "",
    val spoken: String,
    val sign: RowSign? = null,
    val titleTone: Tone = Tone.Plain,
    val valueTone: Tone = Tone.Quiet,
    val checked: Boolean = false,
    val onClick: (() -> Unit)? = null,
)

internal class ButtonUi(val title: String, val prominent: Boolean = false, val run: () -> Unit)

/** What a row of an envelope stands for in its card. */
internal enum class EnvelopeKind { Plain, Group, Child }

/** A line of the budget screens. */
internal sealed interface BudgetItem : LinkedItem {
    data class Line(override val key: String, val ui: LineUi, val place: RowPlace) : BudgetItem {
        override val height = 52f
    }

    /** [expanded] — of a group with subcategories to fold, `null` for the rest. */
    data class Envelope(
        override val key: String,
        val row: EnvelopeRowUi,
        val kind: EnvelopeKind,
        val place: RowPlace,
        val chevron: Boolean,
        val expanded: Boolean?,
        val spoken: String,
        val actions: List<RowAction>,
        val onToggle: () -> Unit,
        val onClick: () -> Unit,
    ) : BudgetItem {
        override val height = if (row.caption.isEmpty() && row.note == null) 52f else 70f
    }

    /** A plate over the month; [over] — red. [button] stands instead of the arrow, without [onClick] it only tells. */
    data class Alert(
        override val key: String,
        val title: String,
        val subtitle: String?,
        val over: Boolean,
        val icon: String,
        val spoken: String,
        val singleLine: Boolean = false,
        val button: RowAction? = null,
        val onClick: (() -> Unit)? = null,
    ) : BudgetItem {
        override val height = 60f
    }

    data class Expected(override val key: String, val expected: ExpectedIncomeUi, val onClick: () -> Unit) : BudgetItem {
        override val height = 70f
    }

    /** A link in a card of links. */
    data class Link(override val key: String, val symbol: String?, val title: String, val place: RowPlace, val onClick: () -> Unit) : BudgetItem {
        override val height = 44f
    }

    /** [planned] — over what is awaited. */
    data class Header(override val key: String, val title: String, val total: String?, val planned: Boolean = false) : BudgetItem {
        override val height = 51f
    }

    /** What a figure is made of, on a card; [over] — the figure is below zero, [planned] — it is awaited. */
    data class Sums(
        override val key: String,
        val lines: List<SumLine>,
        val total: SumLine,
        val over: Boolean = false,
        val planned: Boolean = false,
    ) : BudgetItem {
        override val height = 24f + 28f * (lines.size + 1)
    }

    data class Operation(override val key: String, val row: OperationRowUi, val place: RowPlace, val onClick: (() -> Unit)?) : BudgetItem {
        override val height = 60f
    }

    data class Planned(override val key: String, val row: PlannedRowUiContent, val place: RowPlace, val onClick: (() -> Unit)?) : BudgetItem {
        override val height = 60f
    }

    /** The note of an envelope or a group as a line of its own. */
    data class Noted(override val key: String, val note: EnvelopeNote) : BudgetItem {
        override val height = 34f
    }

    data class Gap(override val key: String, override val height: Float) : BudgetItem

    data class Free(override val key: String, val amount: Money, val action: ButtonUi?, val onClick: () -> Unit) : BudgetItem {
        override val height = 126f
    }

    data class Totals(override val key: String, val totals: List<Pair<String, String>>) : BudgetItem {
        override val height = 66f
    }

    data class Hero(override val key: String, val label: String?, val amount: String, val tone: Tone) : BudgetItem {
        override val height = 92f
    }

    data class Buttons(override val key: String, val buttons: List<ButtonUi>) : BudgetItem {
        override val height = 66f
    }

    data class Toggle(override val key: String, val title: String, val open: Boolean, val onClick: () -> Unit) : BudgetItem {
        override val height = 51f
    }

    data class Note(override val key: String, val text: String) : BudgetItem {
        override val height = 40f
    }

    data class Empty(override val key: String, val symbol: String, val title: String, val button: ButtonUi?) : BudgetItem {
        override val height = 440f
    }
}

/** Rows as one card. */
internal fun card(rows: List<Pair<String, LineUi>>): List<BudgetItem> = rows.mapIndexed { index, (key, ui) ->
    BudgetItem.Line(key, ui, RowPlace.of(index, rows.size))
}

internal fun Money.shown(sign: AmountSign = AmountSign.Auto): String = formatAmount(this, sign)

internal fun phrase(vararg parts: String?): String = parts.filterNot { it.isNullOrEmpty() }.joinToString(", ") { spokenAmount(it!!) }
