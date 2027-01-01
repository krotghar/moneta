package app.moneta.feature.budget.state

import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.ui.GROUP_CAPTION
import kotlinx.datetime.YearMonth

/**
 * What a move was opened for: [Cover] — what the envelope lacks comes to it, from «Свободные» if there is enough;
 * [Take] — money comes to it from an end to be chosen; [Give] — it is the source.
 */
enum class MoveIntent { Cover, Take, Give }

/** One end of a move between envelopes: «Свободные» or an envelope of the month. */
internal sealed interface MoveEnd {
    data object Free : MoveEnd
    data class Envelope(val categoryId: CategoryId) : MoveEnd
}

internal enum class MoveSide { From, To }

/**
 * The open move sheet: the ends (null — not chosen yet), what is typed, and the end being chosen ([picking]);
 * [fresh] — the next digit replaces the seeded amount.
 */
internal data class EnvelopeMove(
    val month: YearMonth,
    val from: MoveEnd?,
    val to: MoveEnd?,
    val text: String,
    val fresh: Boolean = true,
    val picking: MoveSide? = null,
    /** ✓ was pressed without an amount: the field shows the error until one is typed. */
    val attempted: Boolean = false,
    /** The amount the sheet was opened with. */
    val seed: String = "",
)

/**
 * A choosable end of the move with what it has now. [childrenUncovered] — the parent's own money: the overspending of
 * the subcategories it could not cover; money moved in goes to them first.
 */
internal data class MoveEndUi(
    val end: MoveEnd,
    val name: String,
    val caption: String?,
    val available: Money,
    val envelope: EnvelopeUi?,
    val childrenUncovered: Money = Money.zero(available.currency),
)

internal enum class MoveChipKind { CoverOverspending, All }

internal data class MoveChip(val kind: MoveChipKind, val label: String, val value: Money)

/** What the source has after the move when it goes below zero. */
internal sealed interface MoveWarning {
    data class EnvelopeMinus(val name: String, val after: Money) : MoveWarning
    data class FreeMinus(val after: Money) : MoveWarning
}

/** Rules of the move sheet (8.2): ends, default amount, chips, figures after the move. */
internal object EnvelopeMover {
    /** The move as it opens from a card or a plate of [categoryId]; [fromFree] — «Свободные» are the source anyway. */
    fun open(state: BudgetUiState.Ready, categoryId: CategoryId, intent: MoveIntent, fromFree: Boolean = false): EnvelopeMove {
        val envelope = MoveEnd.Envelope(categoryId)
        if (intent == MoveIntent.Give) return EnvelopeMove(state.month, from = envelope, to = null, text = "", picking = MoveSide.To)
        val need = find(ends(state), envelope)?.let(::overspending)?.takeIf { it.amountMinor > 0 }
        val text = need?.let { AllocateEditor.seed(it, CurrencyMinorUnits.of(it.currency)) }.orEmpty()
        val free = state.free?.total?.amountMinor ?: 0
        val from = MoveEnd.Free.takeIf { fromFree || intent == MoveIntent.Cover && need != null && free >= need.amountMinor }
        return EnvelopeMove(state.month, from, envelope, text, picking = MoveSide.From.takeIf { from == null }, seed = text)
    }

    /**
     * Every end of the month in the order of the list: «Свободные», then envelopes by group; archived ones only with money
     * or with a minus of a subcategory to take for.
     */
    fun ends(state: BudgetUiState.Ready): List<MoveEndUi> {
        val currency = state.mainCurrency
        val free = state.free?.total ?: Money.zero(currency)
        val ordered = state.groups.flatMap { group -> listOfNotNull(group.own) + group.envelopes }
        val rest = state.envelopes.filter { envelope -> ordered.none { it.categoryId == envelope.categoryId } }
        val envelopes = (ordered + rest)
            .distinctBy { it.categoryId }
            .filter { !it.archived || availableOf(it).amountMinor != 0L || !uncoveredOf(state, it).isZero }
            .filter { it.isListed }
            .map { envelope ->
                val caption = if (envelope.role == EnvelopeRole.Pool) GROUP_CAPTION else envelope.groupName.takeIf { envelope.role == EnvelopeRole.Child }
                val uncovered = uncoveredOf(state, envelope)
                MoveEndUi(MoveEnd.Envelope(envelope.categoryId), envelope.name, caption, availableOf(envelope), envelope, uncovered)
            }
        return listOf(MoveEndUi(MoveEnd.Free, "Свободные", null, free, null)) + envelopes
    }

    private fun uncoveredOf(state: BudgetUiState.Ready, envelope: EnvelopeUi): Money =
        state.groups.firstOrNull { it.categoryId == envelope.categoryId }?.uncoveredTotal?.takeIf { envelope.role == EnvelopeRole.Pool }
            ?: Money.zero(state.mainCurrency)

    fun find(ends: List<MoveEndUi>, end: MoveEnd?): MoveEndUi? = end?.let { e -> ends.firstOrNull { it.end == e } }

    /** Ends offered for one side: everything but the [other] end, and never «Свободные» on both sides. */
    fun choices(ends: List<MoveEndUi>, other: MoveEnd?): List<MoveEndUi> =
        ends.filter { it.end != other && !(it.end == MoveEnd.Free && other == MoveEnd.Free) }

    /** What closes the receiver's overspending: its own minus and, for the parent's own money, its subcategories' one. */
    fun overspending(to: MoveEndUi): Money =
        Money(maxOf(0L, -to.available.amountMinor), to.available.currency) + to.childrenUncovered

    /** «Доступно» of the receiver after the move: the parent's own money first covers its subcategories. */
    fun receiverAfter(to: MoveEndUi, amount: Money): Money =
        to.available + amount - Money(minOf(amount.amountMinor, to.childrenUncovered.amountMinor), amount.currency)

    /** «перерасход · N» when the receiver is in minus, «всё · M» when the source has money. */
    fun chips(from: MoveEndUi?, to: MoveEndUi?): List<MoveChip> = buildList {
        val need = to?.let(::overspending)
        if (need != null && need.amountMinor > 0) {
            add(MoveChip(MoveChipKind.CoverOverspending, "перерасход · ${AllocateEditor.plain(need)}", need))
        }
        if (from != null && from.available.amountMinor > 0) {
            add(MoveChip(MoveChipKind.All, "всё · ${AllocateEditor.plain(from.available)}", from.available))
        }
    }

    /** Closing the sheet would lose an amount typed or chosen in it. */
    fun typed(move: EnvelopeMove, currency: CurrencyCode): Boolean = move.text != move.seed && amountOf(move.text, currency) != null

    /** Positive amount typed, or null. */
    fun amountOf(text: String, currency: CurrencyCode): Money? {
        val minor = AllocateEditor.valueToSave(text, CurrencyMinorUnits.of(currency)) ?: return null
        return Money(minor, currency).takeIf { minor > 0 }
    }

    fun canSave(from: MoveEnd?, to: MoveEnd?, amount: Money?): Boolean =
        from != null && to != null && from != to && amount != null && amount.amountMinor > 0

    fun warning(from: MoveEndUi?, amount: Money?): MoveWarning? {
        if (from == null || amount == null) return null
        val after = from.available - amount
        if (after.amountMinor >= 0) return null
        return if (from.end == MoveEnd.Free) MoveWarning.FreeMinus(after) else MoveWarning.EnvelopeMinus(from.name, after)
    }

    private fun availableOf(envelope: EnvelopeUi): Money =
        envelope.available?.total ?: (envelope.allocated.total + envelope.activity.total)
}
