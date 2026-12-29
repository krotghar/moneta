package app.moneta.feature.budget.ios

import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.RowAction
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.mapping.CategoryVisual
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.money.Money

/** What a text says besides its words. */
internal enum class Tone { Plain, Quiet, Over, Todo, Income, Tint }

/** The sign at the start of a row: of a category in a circle, or a plain one of [tone]. */
internal data class RowSign(val symbol: String, val color: CategoryColor? = null, val tone: Tone = Tone.Plain)

internal fun CategoryVisual.sign() = RowSign(sfSymbolOf(icon), color)

/** A row of the budget lists. [spoken] — the whole of it in one phrase. */
internal data class LineUi(
    val title: String,
    val value: String = "",
    val spoken: String,
    val subtitle: String = "",
    /** What the row is for, over its title. */
    val overline: String = "",
    val sign: RowSign? = null,
    val titleTone: Tone = Tone.Plain,
    val subtitleTone: Tone = Tone.Quiet,
    val valueTone: Tone = Tone.Quiet,
    val valueBold: Boolean = false,
    /** Minus is shown with a sign too, not with the colour alone. */
    val alarm: Boolean = false,
    val chevron: Boolean = false,
    val checked: Boolean = false,
    /** What is left of the envelope, of one; `null` — no bar. */
    val level: Float? = null,
    /** A capsule at the end of the row, instead of the value. */
    val button: RowAction? = null,
    val actions: List<RowAction> = emptyList(),
    val onClick: (() -> Unit)? = null,
)

internal class ButtonUi(val title: String, val prominent: Boolean = false, val run: () -> Unit)

/** A line of the budget screens. */
internal sealed interface BudgetItem : LinkedItem {
    data class Line(override val key: String, val ui: LineUi, val place: RowPlace) : BudgetItem {
        override val height = 52f
    }

    /** A row with a bar under it: apart from [Line], as its height is another one. */
    data class Envelope(override val key: String, val ui: LineUi, val place: RowPlace) : BudgetItem {
        override val height = 66f
    }

    data class Header(override val key: String, val title: String, val total: String?, val onClick: (() -> Unit)? = null) : BudgetItem {
        override val height = 51f
    }

    data class Gap(override val key: String, override val height: Float) : BudgetItem

    data class Free(override val key: String, val label: String, val amount: String, val short: Boolean, val button: ButtonUi, val onClick: () -> Unit) : BudgetItem {
        override val height = 78f
    }

    data class Totals(override val key: String, val totals: List<Pair<String, String>>) : BudgetItem {
        override val height = 62f
    }

    data class Hero(override val key: String, val label: String?, val amount: String, val over: Boolean, val level: Float?) : BudgetItem {
        override val height = 92f
    }

    data class Buttons(override val key: String, val buttons: List<ButtonUi>) : BudgetItem {
        override val height = 66f
    }

    data class Toggle(override val key: String, val title: String, val open: Boolean, val onClick: () -> Unit) : BudgetItem {
        override val height = 60f
    }

    data class Note(override val key: String, val text: String) : BudgetItem {
        override val height = 40f
    }

    data class Empty(override val key: String, val symbol: String, val title: String, val button: ButtonUi?) : BudgetItem {
        override val height = 440f
    }
}

/** Rows as one card: a row with a bar is an [BudgetItem.Envelope]. */
internal fun card(rows: List<Pair<String, LineUi>>): List<BudgetItem> = rows.mapIndexed { index, (key, ui) ->
    val place = RowPlace.of(index, rows.size)
    if (ui.level != null) BudgetItem.Envelope(key, ui, place) else BudgetItem.Line(key, ui, place)
}

internal fun Money.shown(sign: AmountSign = AmountSign.Auto): String = formatAmount(this, sign)

internal fun phrase(vararg parts: String?): String = parts.filterNot { it.isNullOrEmpty() }.joinToString(", ") { spokenAmount(it!!) }

/** «Свободно 42 000 ֏», or «Не хватает 11 190 ֏» without a minus when more is allocated than there is. */
internal class FreeUi(free: Money) {
    val short: Boolean = free.amountMinor < 0
    val label: String = if (short) "Не хватает" else "Свободно"
    val amount: String = (if (short) -free else free).shown()
}
