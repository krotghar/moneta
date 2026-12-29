package app.moneta.feature.budget.ios

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.moneta.core.designsystem.component.KeypadKey
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosKeypad
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.money.Money
import app.moneta.feature.budget.state.AllocateEditor
import app.moneta.feature.budget.state.AllocationInput
import app.moneta.feature.budget.state.AssignViewModel
import app.moneta.feature.budget.state.BudgetUiState
import app.moneta.feature.budget.state.EnvelopeEditFigures
import app.moneta.feature.budget.state.EnvelopeEditor
import app.moneta.feature.budget.state.EnvelopeMove
import app.moneta.feature.budget.state.EnvelopeMover
import app.moneta.feature.budget.state.EnvelopeRole
import app.moneta.feature.budget.state.EnvelopeUi
import app.moneta.feature.budget.state.MoveChipKind
import app.moneta.feature.budget.state.MoveEnd
import app.moneta.feature.budget.state.MoveEndUi
import app.moneta.feature.budget.state.QuickKind
import app.moneta.feature.budget.state.quickAmountsOf
import app.moneta.feature.budget.state.over
import app.moneta.feature.budget.ui.AmountExpression
import app.moneta.feature.budget.ui.RuDates
import app.moneta.feature.budget.ui.expectedSheetTitle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.datetime.YearMonth
import platform.UIKit.UIViewController

/** A breakdown over the month: «Свободно», the envelopes below zero or the expected incomes. */
internal class IosListPage(private val models: BudgetModels, private val place: IosBudgetPlace, private val host: IosBudgetNavigator) : IosBudgetPage() {
    init {
        scope.launch {
            models.month.state.collect { state ->
                val ready = state as? BudgetUiState.Ready ?: return@collect
                val gone = when (place) {
                    IosBudgetPlace.Overspent -> ready.overspent.isEmpty()
                    IosBudgetPlace.Expected -> ready.expected == null
                    else -> ready.free == null
                }
                if (gone) host.leave() else show(IosBudgetBar(title(ready)))
            }
        }
    }

    private fun title(state: BudgetUiState.Ready): String = when (place) {
        IosBudgetPlace.Overspent -> "Перерасход"
        IosBudgetPlace.Expected -> expectedSheetTitle(state.month)
        else -> "${state.free?.total?.let { FreeUi(it).label }.orEmpty()} · ${RuDates.nominative(state.month)}"
    }

    private val actions = detailsActions(models, host, inSheet = true)

    override val controller: UIViewController = content(sheet = true) {
        val state by models.month.state.collectAsState()
        val ready = state as? BudgetUiState.Ready ?: return@content
        val items = remember(ready) {
            when (place) {
                IosBudgetPlace.Overspent -> overspentItems(ready, host::open)
                IosBudgetPlace.Expected -> expectedItems(ready, actions)
                else -> freeItems(ready)
            }
        }
        BudgetList(link, items)
    }
}

private fun detailsActions(models: BudgetModels, host: IosBudgetNavigator, inSheet: Boolean) = DetailsActions(
    inSheet = inSheet,
    open = host::open,
    operation = host::openOperation,
    payment = { rule, date -> host.openPayment(rule, date.toString()) },
    release = { envelope -> models.writes.release(envelope.categoryId, envelope.name) },
)

/** «Подробнее»: an envelope or a group. */
internal class IosDetailsPage(private val models: BudgetModels, private val id: CategoryId, private val host: IosBudgetNavigator, private val inSheet: Boolean) : IosBudgetPage() {
    init {
        scope.launch {
            models.month.state.collect { state ->
                val ready = state as? BudgetUiState.Ready ?: return@collect
                val name = ready.names.categories[id]
                if (name == null) host.leave() else show(IosBudgetBar(name))
            }
        }
    }

    private val actions = detailsActions(models, host, inSheet)

    override val controller: UIViewController = content(sheet = inSheet) {
        val state by models.month.state.collectAsState()
        val current by models.current.collectAsState()
        val ready = state as? BudgetUiState.Ready ?: return@content
        BudgetList(link, remember(ready, current) { detailsItems(ready, id, current, actions) })
    }
}

/**
 * What is typed on the keypad of a form; [text] is `null` until the first key: the amount itself is shown. [fresh] — the next
 * digit replaces what is shown, as after a quick amount.
 */
internal data class Typing(val text: String? = null, val fresh: Boolean = true, val saving: Boolean = false) {
    fun press(key: KeypadKey, amount: Money): Typing {
        val digits = CurrencyMinorUnits.of(amount.currency)
        return copy(text = AllocateEditor.press(text ?: AllocateEditor.seed(amount, digits), key, fresh, digits), fresh = false)
    }

    fun clear(): Typing = copy(text = "", fresh = false)

    fun offer(amount: Money): Typing = copy(text = AllocateEditor.seed(amount, CurrencyMinorUnits.of(amount.currency)), fresh = true)
}

/** The amount of an envelope, right on the keypad, as on Android. */
internal class IosEnvelopePage(private val models: BudgetModels, private val id: CategoryId, private val host: IosBudgetNavigator) : IosBudgetPage() {
    private val typing = MutableStateFlow(Typing())
    private val month: YearMonth? = models.ready?.month

    init {
        scope.launch {
            combine(models.month.state, typing) { state, typing -> state to typing }.collect { (state, typing) ->
                val ready = state as? BudgetUiState.Ready ?: return@collect
                val envelope = envelopeOf(ready)
                if (envelope == null || ready.free == null || ready.month != month) return@collect host.leave()
                show(IosBudgetBar(envelopeName(envelope), edited(envelope, typing), canSave = true, typing.saving, keypadVisible = true))
            }
        }
    }

    private fun envelopeOf(state: BudgetUiState.Ready): EnvelopeUi? = state.envelopes.firstOrNull { it.categoryId == id }

    private fun edited(envelope: EnvelopeUi, typing: Typing): Boolean = typing.text?.let { EnvelopeEditor.typed(it, envelope.allocated.total) } == true

    private fun type(change: Typing.(amount: Money) -> Typing) {
        val envelope = models.ready?.let(::envelopeOf) ?: return
        if (!typing.value.saving) typing.value = typing.value.change(envelope.allocated.total)
    }

    override fun save() {
        val envelope = models.ready?.let(::envelopeOf) ?: return
        val now = typing.value
        if (now.saving) return
        val text = now.text
        if (text == null || !edited(envelope, now)) return host.close()
        val minor = AllocateEditor.valueToSave(text, CurrencyMinorUnits.of(envelope.allocated.total.currency)) ?: return
        typing.value = now.copy(saving = true)
        models.writes.write(id, envelopeName(envelope), month ?: return, AllocationInput.Set(minor)) { written -> finish(written, typing, host) }
    }

    private fun form(state: BudgetUiState.Ready, envelope: EnvelopeUi, typing: Typing, current: YearMonth): EnvelopeFormUi {
        val free = requireNotNull(state.free).total
        val digits = CurrencyMinorUnits.of(free.currency)
        val uncovered = state.groups.firstOrNull { it.categoryId == id }?.uncoveredTotal ?: Money.zero(free.currency)
        val figures = EnvelopeEditFigures.of(envelope, free, lastMonthSpent = null, childrenUncovered = uncovered)
        val text = typing.text ?: AllocateEditor.seed(figures.was, digits)
        val minor = AllocateEditor.valueToSave(text, digits) ?: figures.was.amountMinor
        val after = EnvelopeEditor.availableAfter(figures, minor)
        val over = after.amountMinor < 0
        val left = after.shown()
        return EnvelopeFormUi(
            caption = "Распределено на ${RuDates.nominative(state.month)}",
            amount = TypedUi(AmountExpression(text, digits).display(), free.currency),
            free = FreeUi(EnvelopeEditor.freeEffect(figures, minor).after),
            chips = quickAmountsOf(state, id, current).mapNotNull { quick ->
                val label = when (quick.kind) {
                    QuickKind.Cover -> "Покрыть"
                    QuickKind.LastAllocated -> quick.label
                    QuickKind.CloseFreeMinus -> "Закрыть нехватку"
                    QuickKind.LastSpent, QuickKind.Usual, QuickKind.ReturnRest -> return@mapNotNull null
                }
                val value = quick.input.over(figures.was, free.currency)
                if (value.amountMinor == minor) return@mapNotNull null
                ChipUi("$label: ${AllocateEditor.plain(quick.amount)}") {
                    type { offer(value) }
                    Haptics.selection()
                }
            },
            left = LineUi(
                "Останется в конверте",
                left,
                phrase(if (over) "Перерасход в конверте ${(-after).shown()}" else "Останется в конверте $left"),
                valueTone = if (over) Tone.Over else Tone.Plain,
                valueBold = true,
                alarm = over,
                chevron = true,
                onClick = { host.open(IosBudgetStep.details(id)) },
            ),
            buttons = listOfNotNull(
                ButtonUi("Перевести") { host.open(IosBudgetStep.move(id)) }.takeIf { canMove(envelope) },
                ButtonUi("Записать трату") { host.newExpense(id.value.toString()) }.takeIf { state.month == current && !envelope.archived },
            ),
        )
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by models.month.state.collectAsState()
        val current by models.current.collectAsState()
        val now by typing.collectAsState()
        val ready = state as? BudgetUiState.Ready ?: return@content
        val envelope = envelopeOf(ready) ?: return@content
        if (ready.free == null) return@content
        EnvelopeForm(link, form(ready, envelope, now, current))
    }

    override val keypad: UIViewController = keys {
        val now by typing.collectAsState()
        IosKeypad(
            onKey = { key -> type { press(key, it) } },
            onDone = ::save,
            onClear = { type { clear() } },
            doneEnabled = !now.saving,
            doneLabel = "Сохранить",
        )
    }
}

private fun finish(written: Boolean, typing: MutableStateFlow<Typing>, host: IosBudgetNavigator) {
    if (written) {
        Haptics.success()
        host.close()
    } else {
        typing.value = typing.value.copy(saving = false)
    }
}

/** «Перевод» between envelopes and «Свободно»; the ends are chosen on a list pushed over it. */
internal class IosMovePage(private val models: BudgetModels, id: CategoryId, private val host: IosBudgetNavigator) : IosBudgetPage() {
    private val month: YearMonth? = models.ready?.month
    private val move = MutableStateFlow(models.ready?.let { openedMove(it, id) })
    private val typing = MutableStateFlow(Typing())

    init {
        scope.launch {
            combine(models.month.state, move, typing) { state, move, typing -> Triple(state, move, typing) }.collect { (state, move, typing) ->
                val ready = state as? BudgetUiState.Ready ?: return@collect
                if (move == null || ready.month != month) return@collect host.leave()
                show(
                    IosBudgetBar(
                        "Перевод",
                        edited = EnvelopeMover.typed(move, ready.mainCurrency),
                        canSave = canSave(ready, move),
                        saving = typing.saving,
                        keypadVisible = true,
                    ),
                )
            }
        }
    }

    private fun change(change: (EnvelopeMove) -> EnvelopeMove) {
        if (!typing.value.saving) move.value = move.value?.let(change)
    }

    override fun save() {
        val state = models.ready ?: return
        val now = move.value ?: return
        val amount = EnvelopeMover.amountOf(now.text, state.mainCurrency)
        if (typing.value.saving || amount == null || !canSave(state, now)) return
        val ends = EnvelopeMover.ends(state)
        val (from, to) = listOf(now.from, now.to).map { EnvelopeMover.find(ends, it) }
        if (from == null || to == null) return
        typing.value = Typing(saving = true)
        val text = "${nameOf(from)} → ${nameOf(to)}: ${AllocateEditor.plain(amount)}"
        models.writes.move(from.envelope?.categoryId, to.envelope?.categoryId, now.month, amount, text) { written -> finish(written, typing, host) }
    }

    private fun form(state: BudgetUiState.Ready, now: EnvelopeMove): MoveFormUi {
        val currency = state.mainCurrency
        val digits = CurrencyMinorUnits.of(currency)
        val ends = EnvelopeMover.ends(state)
        val from = EnvelopeMover.find(ends, now.from)
        val to = EnvelopeMover.find(ends, now.to)
        val amount = EnvelopeMover.amountOf(now.text, currency) ?: Money.zero(currency)
        return MoveFormUi(
            amount = TypedUi(AmountExpression(now.text, digits).display(), currency),
            chips = EnvelopeMover.chips(from, to).filter { it.value != amount }.map { chip ->
                val label = if (chip.kind == MoveChipKind.CoverOverspending) "Перерасход" else "Всё"
                ChipUi("$label: ${AllocateEditor.plain(chip.value)}") {
                    change { it.copy(text = AllocateEditor.seed(chip.value, digits), fresh = true) }
                    Haptics.selection()
                }
            },
            from = side("Откуда", from, from?.let { it.available - amount }, IosBudgetPlace.MoveFrom),
            to = side("Куда", to, to?.let { EnvelopeMover.receiverAfter(it, amount) }, IosBudgetPlace.MoveTo),
            swap = {
                change { it.copy(from = it.to, to = it.from) }
                Haptics.selection()
            },
        )
    }

    private fun side(label: String, end: MoveEndUi?, after: Money?, place: IosBudgetPlace): LineUi {
        val over = after != null && after.amountMinor < 0
        val name = end?.let(::nameOf) ?: "Выбрать"
        val value = after?.shown().orEmpty()
        return LineUi(
            title = name,
            value = value,
            spoken = phrase("$label: $name", if (value.isEmpty()) null else "станет $value"),
            overline = label,
            sign = end?.let(::signOf) ?: RowSign("questionmark.circle", tone = Tone.Tint),
            titleTone = if (end == null) Tone.Tint else Tone.Plain,
            valueTone = if (over) Tone.Over else Tone.Quiet,
            alarm = over,
            chevron = true,
            onClick = { host.open(IosBudgetStep(place)) },
        )
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by models.month.state.collectAsState()
        val now by move.collectAsState()
        val ready = state as? BudgetUiState.Ready ?: return@content
        MoveForm(link, form(ready, now ?: return@content))
    }

    override val keypad: UIViewController = keys {
        val state by models.month.state.collectAsState()
        val now by move.collectAsState()
        val saving by typing.collectAsState()
        val ready = state as? BudgetUiState.Ready ?: return@keys
        val shown = now ?: return@keys
        val digits = CurrencyMinorUnits.of(ready.mainCurrency)
        IosKeypad(
            onKey = { key -> change { it.copy(text = AllocateEditor.press(it.text, key, it.fresh, digits), fresh = false) } },
            onDone = ::save,
            onClear = { change { it.copy(text = "", fresh = false) } },
            doneEnabled = !saving.saving && canSave(ready, shown),
            doneLabel = "Перевести",
        )
    }

    override fun pick(place: IosBudgetPlace, onPicked: () -> Unit): IosBudgetPage = IosMovePickPage(place == IosBudgetPlace.MoveFrom, onPicked)

    private inner class IosMovePickPage(private val from: Boolean, private val onPicked: () -> Unit) : IosBudgetPage() {
        init {
            show(IosBudgetBar(if (from) "Откуда" else "Куда"))
        }

        private fun items(state: BudgetUiState.Ready, now: EnvelopeMove): List<BudgetItem> {
            val chosen = if (from) now.from else now.to
            val choices = EnvelopeMover.choices(EnvelopeMover.ends(state), if (from) now.to else now.from)
            val rows = choices.associateWith { choice ->
                // The title of the group stands over the row.
                val name = if (choice.envelope?.role == EnvelopeRole.Pool) OWN_MONEY else nameOf(choice)
                val value = choice.available.shown()
                val over = choice.available.amountMinor < 0
                LineUi(
                    title = name,
                    value = value,
                    spoken = phrase(nameOf(choice), value, "выбрано".takeIf { choice.end == chosen }),
                    sign = signOf(choice),
                    valueTone = if (over) Tone.Over else Tone.Quiet,
                    alarm = over,
                    checked = choice.end == chosen,
                    onClick = {
                        change { if (from) it.copy(from = choice.end) else it.copy(to = choice.end) }
                        Haptics.selection()
                        onPicked()
                    },
                )
            }
            val free = choices.filter { it.end == MoveEnd.Free }.map { "free" to rows.getValue(it) }
            val groups = choices.filter { it.envelope != null }.groupBy { it.envelope!!.parentId ?: it.envelope.categoryId }
            return buildList {
                addAll(card(free))
                var plain = mutableListOf<Pair<String, LineUi>>()
                fun flush() {
                    if (plain.isEmpty()) return
                    add(BudgetItem.Gap("gap-${plain.first().first}", 22f))
                    addAll(card(plain))
                    plain = mutableListOf()
                }
                groups.values.forEach { members ->
                    val keyed = members.map { "end-${it.envelope!!.categoryId.value}" to rows.getValue(it) }
                    val group = members.first().envelope!!.groupName
                    if (group == null) {
                        plain += keyed
                    } else {
                        flush()
                        add(BudgetItem.Header("group-${keyed.first().first}", group, null))
                        addAll(card(keyed))
                    }
                }
                flush()
                add(BudgetItem.Gap("end", 24f))
            }
        }

        override val controller: UIViewController = content(sheet = true) {
            val state by models.month.state.collectAsState()
            val now by move.collectAsState()
            val ready = state as? BudgetUiState.Ready ?: return@content
            val shown = now ?: return@content
            BudgetList(link, remember(ready, shown) { items(ready, shown) })
        }
    }
}

/** An envelope in the red gets what it lacks, from «Свободно» if there is enough; another one is the source, if it can be. */
internal fun openedMove(state: BudgetUiState.Ready, id: CategoryId): EnvelopeMove {
    val end = EnvelopeMover.find(EnvelopeMover.ends(state), MoveEnd.Envelope(id))
    val need = end?.let(EnvelopeMover::overspending)?.takeIf { it.amountMinor > 0 }
    val free = state.free?.total?.amountMinor ?: 0
    val opened = EnvelopeMover.open(state, id, need)
    val from = if (need != null) MoveEnd.Free.takeIf { free >= need.amountMinor } else end?.end
    return opened.copy(from = from, picking = null)
}

/** Both ends are still there and the amount is typed. */
internal fun canSave(state: BudgetUiState.Ready, move: EnvelopeMove): Boolean {
    val ends = EnvelopeMover.ends(state)
    return EnvelopeMover.canSave(
        EnvelopeMover.find(ends, move.from)?.end, EnvelopeMover.find(ends, move.to)?.end, EnvelopeMover.amountOf(move.text, state.mainCurrency),
    )
}

private fun nameOf(end: MoveEndUi): String = end.envelope?.let(::envelopeName) ?: "Свободно"

private fun signOf(end: MoveEndUi): RowSign = end.envelope?.visual?.sign() ?: RowSign("wallet.bifold.fill", CategoryColor.entries.first())

/** «Распределить»: nothing is written before ✓. The free money over the list is native. */
internal class IosAssignPage(private val models: BudgetModels, private val host: IosBudgetNavigator) : IosBudgetPage() {
    private val month: YearMonth = requireNotNull(models.ready).month
    private val form = keep("assign", AssignViewModel(models.koin.get(), models.koin.get(), month))
    private val typing = MutableStateFlow(Typing())

    init {
        link.onDragStart = form::hideKeypad
        scope.launch { form.messages.collect(host::showMessage) }
        scope.launch {
            combine(form.state, typing) { state, typing -> state to typing }.collect { (state, typing) ->
                val free = state?.budget?.free?.let(::FreeUi)
                show(
                    IosBudgetBar(
                        "Распределить",
                        edited = state?.changed == true,
                        canSave = state != null,
                        saving = typing.saving,
                        keypadVisible = state?.keypadShown != false,
                        free = free?.let { IosFreeBar(it.label, it.amount, it.short, phrase("${it.label} ${it.amount}")) },
                    ),
                )
            }
        }
    }

    override fun save() {
        if (typing.value.saving) return
        val typed = form.typed()
        if (typed.isEmpty()) return host.close()
        typing.value = Typing(saving = true)
        models.writes.assign(month, typed) { written -> finish(written, typing, host) }
    }

    private val actions = AssignActions(
        focus = { row -> edit { focus(row.categoryId) } },
        lastMonth = { edit { fillAsLastMonth() } },
        cover = { edit { coverAll() } },
    )

    /** What is typed while the form is being written would be lost with it. */
    private fun edit(change: AssignViewModel.() -> Unit) {
        if (!typing.value.saving) form.change()
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by form.state.collectAsState()
        AssignList(link, state ?: return@content, actions)
    }

    override val keypad: UIViewController = keys {
        val state by form.state.collectAsState()
        IosKeypad(
            onKey = { key -> edit { press(key) } },
            onDone = { edit { next() } },
            onClear = { edit { clear() } },
            doneEnabled = state != null,
            doneLabel = if (state?.isLast == true) "Скрыть клавиатуру" else "Дальше",
        )
    }
}
