package app.moneta.feature.accounts.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtCardForm
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtDateFormField
import app.moneta.core.designsystem.component.MtFormState
import app.moneta.core.designsystem.component.MtTextFormField
import app.moneta.core.designsystem.component.formField
import app.moneta.core.designsystem.component.formatShortDate
import app.moneta.core.designsystem.component.parseShortDate
import app.moneta.core.designsystem.component.rememberMtFormState
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.plan.monthlyContributionMinor
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.card.ProgressBar
import app.moneta.feature.accounts.editor.HoldUndo
import app.moneta.feature.accounts.list.AccountsDetail
import app.moneta.feature.accounts.logic.goalStepMinor
import app.moneta.feature.accounts.logic.plainAmount
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private const val NOT_A_SUM = "Не похоже на сумму, например 1500,50"
private const val NOTHING_TYPED = "Введите сумму хотя бы для одной цели"

@Composable
private fun goalsViewModel(accountId: String): AccountGoalsViewModel {
    val id = remember(accountId) { AccountId(Uuid.parse(accountId)) }
    return koinViewModel<AccountGoalsViewModel> { parametersOf(id) }
}

private fun goalId(text: String) = SavingsGoalId(Uuid.parse(text))

/** A card of the goals: its messages, the hold of Ctrl/Cmd+Z and closing itself when [gone] becomes true. */
@Composable
private fun GoalScaffold(viewModel: AccountGoalsViewModel, gone: Boolean, onClose: () -> Unit, content: @Composable () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(viewModel) { viewModel.messages.collect { launch { snackbar.showSnackbar(it) } } }
    LaunchedEffect(gone) { if (gone) close() }
    HoldUndo { viewModel.writing }
    Box(Modifier.fillMaxSize()) {
        content()
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 60.dp))
    }
}

/** Answers the «Сохранить» of a goal form. */
@Composable
private fun AnswerForm(viewModel: AccountGoalsViewModel, formState: MtFormState, onSaved: () -> Unit) {
    val saved by rememberUpdatedState(onSaved)
    LaunchedEffect(viewModel) {
        viewModel.results.collect { written -> if (written) formState.saved { saved() } else formState.failed() }
    }
}

/** A goal with its history and the rare actions; after one of them the card of the account comes back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GoalCard(accountId: String, goalId: String, onShow: (AccountsDetail) -> Unit, onClose: () -> Unit) {
    val viewModel = goalsViewModel(accountId)
    val state by viewModel.state.collectAsState()
    val id = goalId(goalId)
    val ui = state
    val goal = ui?.goals?.goals?.firstOrNull { it.goal.id == id }
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(viewModel) { viewModel.results.collect { written -> if (written) close() } }
    GoalScaffold(viewModel, gone = ui != null && goal == null, onClose) {
        Column(Modifier.fillMaxSize()) {
            MtCardHeader(goal?.goal?.name ?: "Цель", onClose)
            if (ui == null || goal == null) return@Column
            val colors = MonetaTheme.colors
            val currency = ui.account.currency
            val row = GoalTexts.row(goal, currency, ui.today)
            val closed = goal.goal.closedAt != null
            val hasMoves = ui.moves.any { it.goalId == id }
            val history = GoalTexts.history(ui.moves, ui.operations, goal, currency)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { ProgressBar(row.percent / 100f) }
                    Text(row.percentText, style = MonetaTheme.typography.labelLarge, color = colors.onSurface)
                }
                Text(withCurrencyGlyphs(row.line), style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!closed && goal.savedMinor > 0) {
                        MtButton("Переложить", { onShow(AccountsDetail.Split(accountId, goalId)) }, variant = ButtonVariant.Tonal)
                    }
                    if (!closed) MtButton("Изменить", { onShow(AccountsDetail.GoalForm(accountId, goalId)) }, variant = ButtonVariant.Text)
                    when {
                        closed -> MtButton("Открыть снова", { viewModel.submit(GoalWrite.Close(id, false)) }, variant = ButtonVariant.Text)
                        goal.savedMinor <= 0L && hasMoves -> MtButton(
                            if (goal.savedMinor == 0L) "Цель достигнута — закрыть" else "Закрыть цель",
                            { viewModel.submit(GoalWrite.Close(id, true)) },
                            variant = ButtonVariant.Text,
                        )
                        !hasMoves -> MtButton(
                            "Удалить цель",
                            { viewModel.submit(GoalWrite.Delete(id)) },
                            variant = ButtonVariant.Text,
                            contentColor = colors.error,
                        )
                    }
                }
                Text("Движения", style = MonetaTheme.typography.titleSmall, color = colors.onSurface)
                if (history.isEmpty()) {
                    Text("Пока ничего не положено", style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                history.forEach { line ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(line.title, style = MonetaTheme.typography.bodyMedium, color = colors.onSurface)
                            Text(line.date, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        Text(withCurrencyGlyphs(line.amount), style = MonetaTheme.amountTypography.small, color = colors.onSurface)
                    }
                }
            }
        }
    }
}

/** What the goal form shows: [this] typed over [opened], the rest as the goal is now. */
internal fun GoalForm.over(opened: GoalForm, current: GoalForm) = GoalForm(
    name = if (name != opened.name) name else current.name,
    amount = if (amount != opened.amount) amount else current.amount,
    date = if (date != opened.date) date else current.date,
)

@Composable
internal fun GoalFormCard(accountId: String, goalId: String?, onClose: () -> Unit) {
    val viewModel = goalsViewModel(accountId)
    val state by viewModel.state.collectAsState()
    val id = goalId?.let(::goalId)
    val ui = state
    val goal = ui?.goalOf(id)
    val input = viewModel.sheetInput
    val formState = rememberMtFormState()
    val title = if (id == null) "Новая цель" else "Изменить цель"
    LaunchedEffect(ui != null) { if (ui != null) viewModel.openSheet(GoalsSheet.Form(id)) }
    AnswerForm(viewModel, formState, onClose)
    GoalScaffold(viewModel, gone = ui != null && id != null && goal == null && !viewModel.writing, onClose) {
        if (ui == null || (id != null && goal == null)) {
            MtCardHeader(title, onClose)
            return@GoalScaffold
        }
        val currency = ui.account.currency
        val current = goal?.let { GoalForm.of(it, currency) } ?: GoalForm()
        // Read anew by every change and by «Сохранить»: both may come before the frame that follows the typing.
        fun typed() = input.form.value.over(input.opened.value, current)
        val form = typed()
        fun set(change: GoalForm.() -> GoalForm) {
            input.form.value = typed().change()
            input.opened.value = current
            input.refused.value = null
        }
        val allowed = { date: kotlinx.datetime.LocalDate -> date >= ui.today || date == current.date }
        fun dateTextOf(form: GoalForm) = input.dateText.value?.takeIf { text ->
            val read = parseShortDate(text, ui.today, allowed)
            read == null || read == form.date
        } ?: form.date?.let(::formatShortDate).orEmpty()
        fun unread(form: GoalForm) = dateTextOf(form).let { it.isNotBlank() && parseShortDate(it, ui.today, allowed) == null }
        val dateText = dateTextOf(form)
        fun error(field: String) = input.refused.value?.takeIf { it.first == field }?.second
        fun refuse(field: String, text: String) {
            input.refused.value = field to text
            formState.failed(field)
        }
        MtCardForm(
            title = title,
            dirty = form != current || unread(form),
            onSave = {
                val form = typed()
                when (val result = form.validate(currency)) {
                    is GoalForm.Result.Invalid -> refuse(if (form.name.isBlank()) "name" else "amount", result.text)
                    is GoalForm.Result.Valid -> if (unread(form)) {
                        refuse("date", "Не похоже на дату, например 24.12")
                    } else {
                        viewModel.submit(if (id == null) GoalWrite.Create(result.input) else GoalWrite.Update(id, result.input))
                    }
                }
            },
            onClose = {
                viewModel.openSheet(null)
                onClose()
            },
            state = formState,
        ) {
            MtTextFormField(
                "Название",
                form.name,
                { set { copy(name = it) } },
                Modifier.formField(formState, "name", first = true),
                placeholder = "Например, Отпуск",
                error = error("name"),
            )
            MtTextFormField(
                "Сколько нужно, ${currencySymbol(currency)}",
                form.amount,
                { set { copy(amount = it) } },
                Modifier.formField(formState, "amount"),
                placeholder = "0",
                error = error("amount"),
                keyboardType = KeyboardType.Decimal,
            )
            MtDateFormField(
                "К дате",
                dateText,
                { text, date ->
                    set { if (date != null || text.isBlank()) copy(date = date) else this }
                    input.dateText.value = text
                },
                ui.today,
                Modifier.formField(formState, "date"),
                allowed = allowed,
                placeholder = "Без срока",
                error = error("date"),
                clearLabel = "Без срока",
            )
            val target = form.amountMinor(currency)
            val date = form.date
            if (target != null && date != null && date >= ui.today) {
                val saved = ui.goals.goals.firstOrNull { it.goal.id == id }?.savedMinor?.coerceAtLeast(0) ?: 0L
                val need = if (target > saved) {
                    monthlyContributionMinor(saved, AccountGoal(target, date), ui.today, null, goalStepMinor(currency))
                } else {
                    null
                }
                if (need != null && need > 0) {
                    Text(
                        withCurrencyGlyphs("Откладывать в месяц · ${plainAmount(need, currency)} ${currencySymbol(currency)}"),
                        style = MonetaTheme.typography.bodySmall,
                        color = MonetaTheme.colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun fieldName(id: SavingsGoalId?) = "split:${id?.value ?: "free"}"

internal fun parseAll(texts: Map<SavingsGoalId?, String>, currency: CurrencyCode): Map<SavingsGoalId?, Long> =
    texts.mapNotNull { (key, text) -> GoalForm.parseMinor(text, currency)?.let { key to it } }.toMap()

internal fun parseTakeBack(texts: Map<SavingsGoalId, String>, currency: CurrencyCode): Map<SavingsGoalId, Long> =
    texts.mapNotNull { (key, text) -> GoalForm.parseMinor(text, currency)?.let { key to it } }.toMap()

/** The first field whose text is not an amount: such a text must not be left out of a write. */
internal fun unreadKey(texts: Map<SavingsGoalId?, String>, currency: CurrencyCode): Map.Entry<SavingsGoalId?, String>? =
    texts.entries.firstOrNull { it.value.isNotBlank() && GoalForm.parseMinor(it.value, currency) == null }

internal fun goalAmountText(minor: Long, currency: CurrencyCode): String =
    Money(minor, currency).toDecimalString().replace('.', ',').removeSuffix(",00")

/** An amount of one goal in «Разложить», «Переложить» and «Убрать из целей». */
@Composable
private fun AmountRow(
    name: String,
    held: String?,
    text: String,
    onText: (String) -> Unit,
    error: String?,
    modifier: Modifier,
    fillText: String,
    onFill: (() -> Unit)?,
) {
    Column {
        MtTextFormField(
            name,
            text,
            onText,
            modifier,
            placeholder = "0",
            error = error,
            trailing = held,
            keyboardType = KeyboardType.Decimal,
        )
        if (onFill != null) MtButton(fillText, onFill, variant = ButtonVariant.Text)
    }
}

@Composable
private fun LeftAmount(label: String, minor: Long, currency: CurrencyCode, negative: Boolean, sign: AmountSign) {
    Column {
        Text(label, style = MonetaTheme.typography.labelMedium, color = MonetaTheme.colors.onSurfaceVariant)
        Text(
            withCurrencyGlyphs(formatAmount(Money(minor, currency), sign)),
            style = MonetaTheme.amountTypography.large,
            color = if (negative) MonetaTheme.colors.error else MonetaTheme.colors.onSurface,
        )
    }
}

@Composable
private fun FormError(text: String?) {
    if (text != null) Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.bodySmall, color = MonetaTheme.colors.error)
}

/** «Разложить» the unassigned money ([source] `null`) or «Переложить» out of a goal. */
@Composable
internal fun GoalSplitCard(accountId: String, source: String?, onClose: () -> Unit) {
    val viewModel = goalsViewModel(accountId)
    val state by viewModel.state.collectAsState()
    val from = source?.let(::goalId)
    val ui = state
    val formState = rememberMtFormState()
    val title = if (from == null) "Разложить по целям" else "Переложить"
    AnswerForm(viewModel, formState, onClose)
    val gone = ui != null && from != null && ui.goalOf(from) == null
    GoalScaffold(viewModel, gone, onClose) {
        if (ui == null || gone) {
            MtCardHeader(title, onClose)
            return@GoalScaffold
        }
        val texts = viewModel.sheetInput.splitTexts
        var refused by viewModel.sheetInput.refused
        val currency = ui.account.currency
        val goals = ui.goals
        val typed = parseAll(texts, currency)
        val left = GoalSplit.leftMinor(goals, from, typed)
        val destinations = goals.open.filter { it.goal.id != from }.map { it.goal.id to it.goal.name } +
            if (from != null) listOf<Pair<SavingsGoalId?, String>>(null to "Не разложено") else emptyList()
        fun put(key: SavingsGoalId?, text: String) {
            texts[key] = text
            refused = null
        }
        MtCardForm(
            title = title,
            dirty = texts.values.any { it.isNotBlank() },
            onSave = {
                val typed = parseAll(texts, currency)
                val unread = unreadKey(texts, currency)
                val rejection = GoalSplit.error(goals, from, typed, currency)
                val moves = GoalSplit.moves(from, typed)
                when {
                    unread != null -> {
                        refused = fieldName(unread.key) to NOT_A_SUM
                        formState.failed(fieldName(unread.key))
                    }
                    rejection != null || moves.isEmpty() -> {
                        refused = "" to (rejection ?: NOTHING_TYPED)
                        formState.failed()
                    }
                    else -> viewModel.submit(
                        GoalWrite.Move(if (from == null) "Разложено по целям" else "Переложено", moves) {
                            GoalSplit.error(it, from, typed, currency)
                        },
                    )
                }
            },
            onClose = {
                texts.clear()
                refused = null
                onClose()
            },
            state = formState,
        ) {
            val sourceName = goals.goals.firstOrNull { it.goal.id == from }?.goal?.name
            LeftAmount(
                if (sourceName == null) "Не разложено на «${ui.account.name}»" else "Осталось в «$sourceName»",
                left,
                currency,
                left < 0,
                AmountSign.Auto,
            )
            destinations.forEachIndexed { index, (key, name) ->
                val held = goals.goals.firstOrNull { it.goal.id == key }
                    ?.let { "${plainAmount(it.savedMinor, currency)} из ${plainAmount(it.goal.targetMinor, currency)}" }
                val rest = left + (typed[key] ?: 0L)
                AmountRow(
                    name,
                    held,
                    texts[key].orEmpty(),
                    { put(key, it) },
                    refused?.takeIf { it.first == fieldName(key) }?.second,
                    Modifier.formField(formState, fieldName(key), first = index == 0),
                    "Всё сюда",
                    if (rest > 0) ({ put(key, goalAmountText(rest, currency)) }) else null,
                )
            }
            FormError(GoalSplit.error(goals, from, typed, currency) ?: refused?.takeIf { it.first == "" }?.second)
        }
    }
}

/** «Убрать из целей»: more is laid out than the account holds. */
@Composable
internal fun GoalTakeBackCard(accountId: String, onClose: () -> Unit) {
    val viewModel = goalsViewModel(accountId)
    val state by viewModel.state.collectAsState()
    val ui = state
    val formState = rememberMtFormState()
    val title = "Убрать из целей"
    AnswerForm(viewModel, formState, onClose)
    GoalScaffold(viewModel, gone = false, onClose) {
        if (ui == null) {
            MtCardHeader(title, onClose)
            return@GoalScaffold
        }
        val texts = viewModel.sheetInput.takeBackTexts
        var refused by viewModel.sheetInput.refused
        val currency = ui.account.currency
        val goals = ui.goals
        val typed = parseTakeBack(texts, currency)
        val over = GoalSplit.overMinor(goals, typed)
        fun put(key: SavingsGoalId, text: String) {
            texts[key] = text
            refused = null
        }
        MtCardForm(
            title = title,
            dirty = texts.values.any { it.isNotBlank() },
            onSave = {
                val typed = parseTakeBack(texts, currency)
                val unread = texts.entries.firstOrNull { it.value.isNotBlank() && GoalForm.parseMinor(it.value, currency) == null }
                val rejection = GoalSplit.takeBackError(goals, typed, currency)
                val moves = GoalSplit.takeBackMoves(typed)
                when {
                    unread != null -> {
                        refused = fieldName(unread.key) to NOT_A_SUM
                        formState.failed(fieldName(unread.key))
                    }
                    rejection != null || moves.isEmpty() -> {
                        refused = "" to (rejection ?: NOTHING_TYPED)
                        formState.failed()
                    }
                    else -> viewModel.submit(
                        GoalWrite.Move("Убрано из целей", moves) { GoalSplit.takeBackError(it, typed, currency) },
                    )
                }
            },
            onClose = {
                texts.clear()
                refused = null
                onClose()
            },
            state = formState,
        ) {
            LeftAmount("Разложено больше, чем на счёте, на", over, currency, over > 0, AmountSign.None)
            goals.open.filter { it.savedMinor > 0 }.forEachIndexed { index, held ->
                val key = held.goal.id
                val take = minOf(held.savedMinor, over + (typed[key] ?: 0L))
                AmountRow(
                    held.goal.name,
                    "в цели ${plainAmount(held.savedMinor, currency)}",
                    texts[key].orEmpty(),
                    { put(key, it) },
                    refused?.takeIf { it.first == fieldName(key) }?.second,
                    Modifier.formField(formState, fieldName(key), first = index == 0),
                    "Убрать отсюда",
                    if (take > 0) ({ put(key, goalAmountText(take, currency)) }) else null,
                )
            }
            FormError(GoalSplit.takeBackError(goals, typed, currency) ?: refused?.takeIf { it.first == "" }?.second)
        }
    }
}
