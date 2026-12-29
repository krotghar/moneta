package app.moneta.feature.operations.table.line

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.moneta.core.budget.Envelope
import app.moneta.core.designsystem.component.LocalLeaveGuard
import app.moneta.core.designsystem.component.LocalTouchInput
import app.moneta.core.designsystem.component.MtLeaveGuard
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.MtTypedText
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.table.MtCellEdit
import app.moneta.core.designsystem.table.MtCellOutcome
import app.moneta.core.designsystem.table.MtCellScope
import app.moneta.core.designsystem.table.MtEntryLine
import app.moneta.core.designsystem.table.MtLineField
import app.moneta.core.designsystem.table.MtLineState
import app.moneta.core.designsystem.table.rememberMtLineState
import app.moneta.core.designsystem.theme.ExtendedColors
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.account.Account
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyMinorUnits
import app.moneta.core.model.payee.PayeeId
import app.moneta.feature.operations.entry.debt.DebtPrefill
import app.moneta.feature.operations.entry.logic.AmountExpression
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.CategoryRule
import app.moneta.feature.operations.entry.logic.EntryDraft
import app.moneta.feature.operations.entry.logic.EntryKind
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.table.TableBase
import app.moneta.feature.operations.table.TableHost
import app.moneta.feature.operations.table.TableUiState
import app.moneta.feature.operations.table.fitsDebt
import app.moneta.feature.operations.table.isRepeat
import app.moneta.feature.operations.table.logic.CategoryMenu
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val DEBT = "Долг…"
private const val IN_FORM = "В форме…"
private const val BY_AMOUNT = "По сумме"

/** Longer than the pause before a held key starts to repeat. */
private val REPEAT_GAP = 1.seconds

private val EntryKind.title: String
    get() = when (this) {
        EntryKind.Expense -> "Расход"
        EntryKind.Income -> "Доход"
        EntryKind.Transfer -> "Перевод"
    }

private val EntryKind.icon: String
    get() = when (this) {
        EntryKind.Expense -> "remove"
        EntryKind.Income -> "add"
        EntryKind.Transfer -> "sync_alt"
    }

/** How the desktop preview opens the line: [fill]ed, with [typed] in [field]. */
internal class LineStart(val field: String, val typed: String = "", val fill: (LineDraft, TableBase) -> LineDraft = { line, _ -> line })

/**
 * The entry line of the operations table: the draft of the view model under the fields of [state]. Everything a key does
 * is over when its call returns, so the next key of the same frame meets the next field or the next line.
 */
@Stable
internal class LineHost(private val host: TableHost, val state: MtLineState, private val guard: MtLeaveGuard?) {
    private val model get() = host.model
    private val edits get() = host.edits

    /** Under a finger a new operation is typed in the form: its keys of the amount are easier to hit. */
    var touch = false

    /** A new operation was asked for before the table was there. */
    var asked by mutableStateOf(false)
        private set

    /** What is left in the envelopes of the month of the line. */
    var envelopes: Map<CategoryId, Envelope> by mutableStateOf(emptyMap())

    val shown: Boolean get() = model.lineShown
    private var draft: LineDraft?
        get() = model.line?.let { line -> model.base.value?.let { line.on(it.refs.today) } ?: line }
        set(value) {
            model.line = value
        }

    private class Payees(val base: TableBase, val kind: EntryKind, val names: List<String>)

    private var payees: Payees? = null

    /** A new operation in the line, now or as soon as the table is there. */
    fun ask() {
        asked = !bound || model.state.value !is TableUiState.Content
        if (!asked) open()
    }

    /** The keys are for the line when this returns, unless a form in the card asks about its text first. */
    fun open() {
        host.cancelOpening()
        host.focusAsked = false
        val card = host.card
        if (card.shown != null && (host.cardOverlays || host.formOpen)) {
            // The focus leaves the card first, or the closing card would take it back from the line.
            if (hasTable) host.table.focus() else host.searchFocus.requestFocus()
            val move = {
                card.replace(null)
                show()
            }
            if (guard == null) move() else guard.leave(move)
            return
        }
        show()
    }

    /**
     * «Новая операция»: the form of the card. The one already open stays with what is typed. What is typed in the line
     * waits for N. [again] — asks once more: the form being written closes first, and the next one is a new form.
     */
    fun openForm(again: () -> Unit) {
        host.cancelOpening()
        host.focusAsked = false
        host.leaveField()
        val card = host.card
        val form = FeedDetail.New.encode()
        if (card.shown == form && guard?.isWriting == true) return guard.leave(again)
        if (card.shown == form) {
            card.show(form)
            host.formAsked++
            return
        }
        hide()
        // Here too: the shell could not ask about an editor that another screen kept out of sight.
        val move = {
            card.replace(form)
            opening = form
        }
        if (guard == null) move() else guard.leave(move)
    }

    private fun show() {
        if (model.showLine()) state.open(firstField())
    }

    /** Without rows and without the line there is a text in the place of the table. */
    private val hasTable: Boolean get() = shown || (model.state.value as? TableUiState.Content)?.rows?.isNotEmpty() == true

    /** Asked before [TableHost.onShortcut]. */
    fun onShortcut(shortcut: MtShortcut): Boolean {
        if (isOpening && !shortcut.command) return true
        if (shortcut != MtShortcut(Key.N) || touch || host.formOpen) return false
        if (host.menu != null || host.bulkAsk != null || host.table.editing != null) return false
        open()
        return true
    }

    /** The card a key has just opened from the line, until it has the focus: the keys of the table are not for the table. */
    private var opening: String? = null
    private val isOpening: Boolean get() = opening != null && opening == host.card.shown

    /** One form of the card gives way to another. Under a finger the next one does not take the focus by itself. */
    fun changingForm() {
        if (!touch) opening = host.card.shown
    }

    fun opened() {
        opening = null
    }

    /** The Enter that led to the form is still down: its repeats must not save the form. */
    private var enterHeld = false
    private var enterDown: TimeMark? = null

    /** Every key of the section, before anyone takes it; `true` — it goes no further. */
    fun onAnyKey(event: KeyEvent): Boolean {
        val down = event.type == KeyEventType.KeyDown
        if (event.key == Key.Enter || event.key == Key.NumPadEnter) {
            val repeats = event.isRepeat ?: (isOpening || enterDown?.let { it.elapsedNow() < REPEAT_GAP } == true)
            enterDown = if (down) TimeSource.Monotonic.markNow() else null
            enterHeld = enterHeld && down && repeats
            if (enterHeld) return true
        }
        return isOpening && down && event.key != Key.Escape && !event.isCtrlPressed && !event.isMetaPressed
    }

    private var escapeReleaseDue = false

    /** Esc over the table hides the line the cursor has left. Its release is not «back». */
    fun onTableKey(event: KeyEvent): Boolean {
        if (event.key != Key.Escape) return false
        if (event.type == KeyEventType.KeyDown) {
            escapeReleaseDue = shown
            if (shown) hide()
            return escapeReleaseDue
        }
        return escapeReleaseDue.also { escapeReleaseDue = false }
    }

    /** What is typed waits for the next [open]; of a text that is not accepted a message tells. */
    fun hide() {
        if (!state.finish()) state.close()
        model.hideLine()
    }

    /** The form or the debt with this draft is in the database. */
    fun saved() {
        draft = null
        model.hideLine()
    }

    suspend fun preview(start: LineStart) {
        val base = model.base.filterNotNull().first()
        model.showLine()
        change { line, _ -> start.fill(line, base) }
        // A frame for the table to bind the line.
        while (!bound) withFrameNanos {}
        state.open(start.field, start.typed)
    }

    private fun firstField(): String = if (draft?.kind == EntryKind.Transfer) LineField.AMOUNT else LineField.PAYEE

    private fun enter(): String? {
        val line = draft ?: return null
        val base = model.base.value ?: return null
        return when (val check = line.check(base.refs, base.goalAccounts)) {
            is LineCheck.Ready -> {
                draft = line.next()
                edits.lines.add(line, base.refs, ::restore)
                firstField()
            }
            is LineCheck.Missing -> {
                check.message?.let(edits::tell)
                check.field
            }
            LineCheck.Form -> {
                toCard(FeedDetail.Drafted)
                null
            }
        }
    }

    /** A line that was not written comes back, unless the next one is being typed: the message tells of it then. */
    private fun restore(line: LineDraft) {
        if (draft?.hasText == true || state.edited) return
        val open = state.open != null
        state.close()
        draft = line
        if (open) state.open(firstField())
    }

    /** The draft stays here until the form is saved. */
    private fun toCard(detail: FeedDetail) {
        hide()
        host.card.show(detail.encode())
        opening = detail.encode()
        enterHeld = true
    }

    private fun existing(line: LineDraft, base: TableBase): PayeeId? {
        val name = line.payee.trim()
        return base.refs.names.payees.values.firstOrNull { it.name.trim().equals(name, ignoreCase = true) }?.id
    }

    fun entryDraft(base: TableBase): EntryDraft? = draft?.toEntry(base.refs)

    fun debtPayee(base: TableBase): String? = draft?.let { existing(it, base) }?.value?.toString()

    fun debtPrefill(base: TableBase): DebtPrefill? = draft?.let { line ->
        DebtPrefill(
            amount = line.amount,
            date = line.date,
            accountId = base.refs.accounts.firstOrNull { it.id == line.accountId && !it.archived }?.id?.value?.toString(),
            person = if (existing(line, base) == null) line.payee.trim() else "",
            comment = line.comment.trim(),
            categoryId = line.categoryId?.takeIf { line.categoryChosen && base.fitsDebt(it, line.accountId) }?.value?.toString(),
            onWritten = ::saved,
        )
    }

    private fun change(transform: (LineDraft, TableBase) -> LineDraft): Boolean {
        val base = model.base.value ?: return false
        draft = transform(draft ?: return false, base)
        return true
    }

    private fun account(line: LineDraft?): Account? = line?.let { model.base.value?.refs?.names?.accounts?.get(it.accountId) }

    private fun target(line: LineDraft?): Account? = line?.let { model.base.value?.refs?.names?.accounts?.get(it.toAccountId) }

    private fun category(line: LineDraft?): Category? = line?.categoryId?.let { model.base.value?.refs?.names?.categories?.get(it) }

    private val isTransfer: Boolean get() = draft?.kind == EntryKind.Transfer

    private fun commitDate(text: String): Boolean {
        if (!state.edited) return true
        val today = model.base.value?.refs?.today ?: return false
        val date = LineDate.parse(text, today) ?: return false
        return change { line, _ -> line.copy(date = date, dateChosen = true) }
    }

    private fun commitCategory(text: String): Boolean = when {
        isTransfer -> text == target(draft)?.name.orEmpty()
        text.isBlank() -> change { line, _ -> if (line.categoryId == null) line else LineOptions.withCategory(line, null) }
        else -> text == category(draft)?.name
    }

    private fun commitAmount(text: String): Boolean {
        val currency = account(draft)?.currency
        val read = text.isBlank() || currency == null || AmountExpression.parse(text, CurrencyMinorUnits.of(currency), currency) != null
        return read && change { line, _ -> line.copy(amount = text.trim()) }
    }

    private fun kinds(): List<MtMenuEntry> = EntryKind.entries.map { kind ->
        MtMenuEntry.Item(kind.title, icon = kind.icon, selected = draft?.kind == kind) {
            change { line, base -> LineOptions.withKind(line, kind, base.refs, base.allOperations) }
        }
    } + listOf(
        MtMenuEntry.Divider,
        MtMenuEntry.Item(DEBT, icon = "handshake") { toCard(FeedDetail.Debt) },
        MtMenuEntry.Item(IN_FORM, icon = "edit") { toCard(FeedDetail.Drafted) },
    )

    private fun payees(typed: String): List<MtMenuEntry> {
        val line = draft ?: return emptyList()
        val base = model.base.value ?: return emptyList()
        val known = payees?.takeIf { it.base === base && it.kind == line.kind }
            ?: Payees(base, line.kind, LineOptions.rankedPayees(line.kind, base.refs, base.allOperations)).also { payees = it }
        return LineOptions.payees(typed, known.names).map { choice ->
            MtMenuEntry.Item(if (choice.new) "Новый получатель „${choice.name}“" else choice.name, icon = "add".takeIf { choice.new }) {
                setPayee(choice.name)
            }
        }
    }

    private fun setPayee(name: String): Boolean =
        change { line, base -> LineOptions.withPayee(line, name.trim(), base.refs, base.allOperations) }

    private fun accounts(transferTarget: Boolean): List<MtMenuEntry> {
        val line = draft ?: return emptyList()
        val base = model.base.value ?: return emptyList()
        return LineOptions.accounts(base.refs, base.allOperations, except = line.accountId.takeIf { transferTarget }).map { account ->
            MtMenuEntry.Item(
                account.name,
                trailing = currencySymbol(account.currency),
                selected = account.id == if (transferTarget) line.toAccountId else line.accountId,
            ) {
                change { now, latest ->
                    if (transferTarget) now.copy(toAccountId = account.id) else LineOptions.withAccount(now, account.id, latest.refs, latest.allOperations)
                }
            }
        }
    }

    private fun categories(typed: String, colors: ExtendedColors): List<MtMenuEntry> {
        val line = draft ?: return emptyList()
        val base = model.base.value ?: return emptyList()
        fun pick(id: CategoryId?) {
            change { now, _ -> LineOptions.withCategory(now, id) }
        }
        val likely = if (typed.isBlank()) LineOptions.byAmount(line, base.refs, base.allOperations) else emptyList()
        val byId = base.refs.names.categories
        val byAmount = likely.map { category ->
            val visual = categoryVisualOf(category, byId)
            MtMenuEntry.Item(category.name, icon = visual.icon, avatar = colors.category(visual.color)) { pick(category.id) }
        }
        val all = CategoryMenu.entries(
            mode = CategoryRule.modeFor(line.kind, account(line), null),
            categories = base.refs.categories,
            current = line.categoryId,
            guess = LineOptions.usualCategory(line, base.refs, base.allOperations),
            envelopes = envelopes.mapValues { it.value.available.total },
            colorOf = { colors.category(it) },
            onPick = ::pick,
        )
        return if (byAmount.isEmpty()) all else listOf(MtMenuEntry.Header(BY_AMOUNT)) + byAmount + MtMenuEntry.Divider + all
    }

    private fun field(
        key: String,
        description: () -> String,
        initial: (LineDraft) -> String,
        commit: (String) -> Boolean,
        options: ((String) -> List<MtMenuEntry>)? = null,
        ranked: Boolean = false,
        quiet: Boolean = false,
        menu: Boolean = false,
        end: Boolean = false,
        enabled: () -> Boolean = { true },
        isAction: (MtMenuEntry.Item) -> Boolean = { false },
        draw: MtCellScope.(LineDraft) -> Unit,
    ) = MtLineField(
        key = key,
        edit = {
            MtCellEdit(
                draft?.let(initial).orEmpty(), description(), commit,
                keyboardType = if (end) KeyboardType.Decimal else KeyboardType.Text,
                end = end,
                onClose = { outcome, text -> if (outcome == MtCellOutcome.NotWritten && text.isNotBlank()) edits.notWritten(text, description()) },
            )
        },
        options = options,
        ranked = ranked,
        quiet = quiet,
        menu = menu,
        enabled = enabled,
        isAction = isAction,
        draw = { draft?.let { draw(it) } },
    )

    /** [withComment] — the table has the column. */
    fun fields(withComment: Boolean, colors: ExtendedColors): List<MtLineField> = listOfNotNull(
        field(
            LineField.KIND, { "Тип операции" }, { it.kind.title }, { it == draft?.kind?.title },
            options = { kinds() }, menu = true, isAction = { it.text == DEBT || it.text == IN_FORM },
        ) { icon(it.kind.icon, content, size = 16.dp) },
        field(LineField.DATE, { "Дата" }, ::dateText, ::commitDate) { text(dateText(it)) },
        field(
            LineField.PAYEE, { "Кому или от кого" }, { it.payee }, ::setPayee,
            options = ::payees, ranked = true, quiet = true, enabled = { !isTransfer },
        ) { line ->
            when {
                // Without the column the comment of a transfer is seen here.
                line.kind == EntryKind.Transfer -> if (!withComment) text(line.comment, muted)
                line.payee.isEmpty() -> text("Кому или от кого", muted)
                else -> {
                    if (model.base.value?.let { existing(line, it) } == null) icon("add")
                    text(line.payee)
                }
            }
        },
        field(
            LineField.CATEGORY, { if (isTransfer) "На счёт" else "Категория" },
            { (if (it.kind == EntryKind.Transfer) target(it)?.name else category(it)?.name).orEmpty() },
            ::commitCategory,
            options = { typed -> if (isTransfer) accounts(transferTarget = true) else categories(typed, colors) },
        ) { line -> if (line.kind == EntryKind.Transfer) targetOf(line) else categoryOf(line, colors) },
        field(LineField.ACCOUNT, { "Счёт" }, { account(it)?.name.orEmpty() }, { it.isNotEmpty() && it == account(draft)?.name }, options = { accounts(transferTarget = false) }) {
            text(account(it)?.name ?: "Счёт", if (account(it) == null) muted else content)
        },
        if (withComment) {
            field(LineField.COMMENT, { "Комментарий" }, { it.comment }, { text -> change { line, _ -> line.copy(comment = text.trim()) } }) {
                if (it.comment.isEmpty()) text("Комментарий", muted) else text(it.comment)
            }
        } else {
            null
        },
        field(LineField.AMOUNT, { "Сумма" }, { it.amount }, ::commitAmount, end = true) {
            if (it.amount.isEmpty()) text("Сумма, Enter", muted) else text(it.amount)
        },
    )

    private fun dateText(line: LineDraft): String = LineDate.text(line.date, model.base.value?.refs?.today ?: line.date)

    private fun MtCellScope.targetOf(line: LineDraft) {
        val target = target(line)
        icon("arrow_forward")
        text(target?.name ?: "На счёт", if (target == null) muted else content)
    }

    /** One the line has put itself is paler than a chosen one. */
    private fun MtCellScope.categoryOf(line: LineDraft, colors: ExtendedColors) {
        val category = category(line) ?: return text("Категория", muted)
        val visual = categoryVisualOf(category, model.base.value?.refs?.names?.categories.orEmpty())
        avatar(visual.icon, colors.category(visual.color))
        text(category.name, if (line.categoryChosen) content else muted)
    }

    fun line(fields: List<MtLineField>) = MtEntryLine(
        state = state,
        fields = fields,
        onEnter = ::enter,
        onEscape = ::hide,
        hasText = { draft?.hasText == true },
    )

    /** The fields are known: the line can be opened. */
    var bound = false
        private set

    /** The line as the table is to show it, or `null` while it is hidden. Bound in any case: N opens it before a frame. */
    @Composable
    fun shownLine(withComment: Boolean, today: LocalDate): MtEntryLine? {
        // For the closed fields to show the date that Enter writes.
        LaunchedEffect(today) { draft = draft }
        val colors = MonetaTheme.extendedColors
        val line = remember(this, withComment, colors) { line(fields(withComment, colors)) }
        SideEffect {
            state.bind(line)
            bound = true
        }
        MtTypedText { draft?.hasText == true || state.edited }
        if (!shown) return null
        val month = draft?.date?.yearMonth
        val left by remember(month) { month?.let(model::envelopes) ?: emptyFlow() }.collectAsState(emptyMap())
        SideEffect { envelopes = left }
        return line
    }
}

@Composable
internal fun rememberLineHost(host: TableHost): LineHost {
    val state = rememberMtLineState(host.table)
    val touch = LocalTouchInput.current
    val guard = LocalLeaveGuard.current
    return remember(host, state, guard) { LineHost(host, state, guard) }.also { SideEffect { it.touch = touch } }
}
