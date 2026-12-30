package app.moneta.feature.accounts.goals

import app.moneta.core.designsystem.component.MtLeaveQuestion
import app.moneta.core.designsystem.component.MtFormSheet
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.LinkField
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.TextInputField
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.account.goal.SavingsGoalId
import app.moneta.core.model.account.goal.SavingsGoalInput
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.accounts.card.ProgressBar
import app.moneta.feature.accounts.editor.GroupedAmountTransformation
import app.moneta.feature.accounts.logic.plainAmount

/** Which goal sheet is open over the account card. */
internal sealed interface GoalsSheet {
    data class Goal(val id: SavingsGoalId) : GoalsSheet
    /** [id] null — a new goal. */
    data class Form(val id: SavingsGoalId?) : GoalsSheet
    /** [source] null — «Разложить» the unassigned money; a goal — «Переложить» out of it. */
    data class Split(val source: SavingsGoalId?) : GoalsSheet
    /** «Убрать из целей»: more is laid out than the account holds. */
    data object TakeBack : GoalsSheet
}

private val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)
private const val CLOSED_ALPHA = 0.6f

/** «Цели» on the card of an account outside the budget: the goals, «Не разложено · N › Разложить», «+ Цель», closed ones. */
@Composable
internal fun GoalsBlock(ui: AccountGoalsUi, onOpen: (GoalsSheet) -> Unit) {
    val colors = MonetaTheme.colors
    val block = ui.block
    var closedShown by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(MtShapes.lg).background(colors.surfaceContainerLow).padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        Text("Цели", style = MonetaTheme.typography.titleSmall, color = colors.onSurface)
        if (block.open.isEmpty() && block.closed.isEmpty()) {
            Text(EMPTY_HINT, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        block.open.forEach { GoalRow(it) { onOpen(GoalsSheet.Goal(it.id)) } }
        if (block.open.isNotEmpty() || block.closed.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    withCurrencyGlyphs(block.unassigned),
                    style = MonetaTheme.typography.bodyMedium,
                    color = if (block.unassignedNegative) colors.error else colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (block.canSplit) {
                    MtButton("Разложить", { onOpen(GoalsSheet.Split(null)) }, variant = ButtonVariant.Text)
                }
                if (block.unassignedNegative) {
                    MtButton("Убрать из целей", { onOpen(GoalsSheet.TakeBack) }, variant = ButtonVariant.Text)
                }
            }
        }
        if (ui.canAdd) MtButton("Цель", { onOpen(GoalsSheet.Form(null)) }, variant = ButtonVariant.Text, icon = "add")
        if (block.closed.isNotEmpty()) {
            MtButton(
                "Закрытые (${block.closed.size})",
                { closedShown = !closedShown },
                variant = ButtonVariant.Text,
                icon = if (closedShown) "expand_less" else "expand_more",
            )
            if (closedShown) block.closed.forEach { GoalRow(it, Modifier.alpha(CLOSED_ALPHA)) { onOpen(GoalsSheet.Goal(it.id)) } }
        }
    }
}

@Composable
private fun GoalRow(row: GoalRowUi, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        modifier.fillMaxWidth().clip(MtShapes.sm).clickable(role = Role.Button, onClick = onClick).padding(vertical = Spacing.space1),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(row.name, style = MonetaTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, modifier = Modifier.weight(1f))
            Text(row.percentText, style = MonetaTheme.typography.labelLarge, color = colors.onSurface)
        }
        ProgressBar(row.percent / 100f)
        Text(withCurrencyGlyphs(row.line), style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/**
 * The open goal sheet over the card; [onDismiss] closes it, [onOpen] switches to another one. What is typed in it lives
 * in [input] (the card's view model): crossing the window width moves the content to another window.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalsSheetHost(
    ui: AccountGoalsUi,
    sheet: GoalsSheet,
    input: GoalsSheetInput,
    onOpen: (GoalsSheet) -> Unit,
    onDismiss: () -> Unit,
    actions: GoalsActions,
) {
    val existing = ui.goalOf((sheet as? GoalsSheet.Form)?.id)
    // A move from outside the app takes the card with its sheet away.
    MtLeaveQuestion(input.typed, onDiscard = onDismiss)
    MtFormSheet(dirty = { input.typed }, onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = Spacing.space4, end = Spacing.space4, bottom = Spacing.space6),
            verticalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            when (sheet) {
                is GoalsSheet.Goal -> GoalContent(ui, sheet.id, onOpen, onDismiss, actions)
                is GoalsSheet.Form -> FormContent(ui, existing, input.form, input.formError, onDismiss, actions)
                is GoalsSheet.Split -> SplitContent(ui, sheet.source, input.splitTexts, onDismiss, actions)
                GoalsSheet.TakeBack -> TakeBackContent(ui, input.takeBackTexts, onDismiss, actions)
            }
        }
    }
}

/** What the sheets write; the card's [AccountGoalsViewModel]. */
internal interface GoalsActions {
    fun create(input: SavingsGoalInput)
    fun update(id: SavingsGoalId, input: SavingsGoalInput)
    fun setClosed(id: SavingsGoalId, closed: Boolean)
    fun delete(id: SavingsGoalId)
    fun move(amounts: Map<SavingsGoalId, Long>)
}

@Composable
private fun GoalContent(ui: AccountGoalsUi, id: SavingsGoalId, onOpen: (GoalsSheet) -> Unit, onDismiss: () -> Unit, actions: GoalsActions) {
    val colors = MonetaTheme.colors
    val state = ui.goals.goals.firstOrNull { it.goal.id == id } ?: return
    val currency = ui.account.currency
    val row = GoalTexts.row(state, currency, ui.today)
    val closed = state.goal.closedAt != null
    val history = GoalTexts.history(ui.moves, ui.operations, state, currency)
    val hasMoves = ui.moves.any { it.goalId == id }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(state.goal.name, style = MonetaTheme.typography.titleLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
        Text(row.percentText, style = MonetaTheme.typography.labelLarge, color = colors.onSurface)
    }
    ProgressBar(row.percent / 100f)
    Text(withCurrencyGlyphs(row.line), style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        if (!closed && state.savedMinor > 0) MtButton("Переложить", { onOpen(GoalsSheet.Split(id)) }, variant = ButtonVariant.Tonal)
        if (!closed) MtButton("Изменить", { onOpen(GoalsSheet.Form(id)) }, variant = ButtonVariant.Text)
    }
    when {
        closed -> MtButton("Открыть снова", { actions.setClosed(id, false); onDismiss() }, variant = ButtonVariant.Text)
        state.savedMinor <= 0L && hasMoves -> MtButton(if (state.savedMinor == 0L) "Цель достигнута — закрыть" else "Закрыть цель", { actions.setClosed(id, true); onDismiss() }, variant = ButtonVariant.Text)
        !hasMoves -> MtButton("Удалить цель", { actions.delete(id); onDismiss() }, variant = ButtonVariant.Text, contentColor = colors.error)
    }
    Text("Движения", style = MonetaTheme.typography.titleSmall, color = colors.onSurface, modifier = Modifier.padding(top = Spacing.space2))
    if (history.isEmpty()) Text("Пока ничего не положено", style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    history.forEach { line ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.title, style = MonetaTheme.typography.bodyLarge, color = colors.onSurface)
                Text(line.date, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(withCurrencyGlyphs(line.amount), style = MonetaTheme.amountTypography.small, color = colors.onSurface)
        }
    }
}

@Composable
private fun FormContent(
    ui: AccountGoalsUi,
    existing: SavingsGoal?,
    formState: MutableState<GoalForm>,
    errorState: MutableState<String?>,
    onDismiss: () -> Unit,
    actions: GoalsActions,
) {
    val colors = MonetaTheme.colors
    val currency = ui.account.currency
    var form by formState
    var error by errorState
    var datePicker by remember { mutableStateOf(false) }
    Text(if (existing == null) "Новая цель" else "Изменить цель", style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
    TextInputField("flag", form.name, { form = form.copy(name = it); error = null }, placeholder = "Название, например «Отпуск»")
    TextInputField(
        "payments",
        form.amount,
        { form = form.copy(amount = it); error = null },
        placeholder = "Сколько нужно",
        visualTransformation = GroupedAmountTransformation,
        keyboardOptions = decimal,
        isError = error != null,
    )
    LinkField("event", form.date?.let(RuDates::dayMonthYear).orEmpty(), { datePicker = true }, placeholder = "Без срока")
    if (form.date != null) MtButton("Убрать срок", { form = form.copy(date = null) }, variant = ButtonVariant.Text)
    error?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.error) }
    MtButton(
        "Сохранить",
        {
            when (val result = form.validate(currency)) {
                is GoalForm.Result.Invalid -> error = result.text
                is GoalForm.Result.Valid -> {
                    if (existing == null) actions.create(result.input) else actions.update(existing.id, result.input)
                    onDismiss()
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    if (datePicker) {
        RuDatePickerDialog(
            initial = form.date ?: ui.today,
            onPick = { form = form.copy(date = it); datePicker = false },
            onDismiss = { datePicker = false },
            confirmLabel = "Выбрать",
        )
    }
}

@Composable
private fun SplitContent(
    ui: AccountGoalsUi,
    source: SavingsGoalId?,
    texts: MutableMap<SavingsGoalId?, String>,
    onDismiss: () -> Unit,
    actions: GoalsActions,
) {
    val colors = MonetaTheme.colors
    val currency = ui.account.currency
    val goals = ui.goals
    val typed: Map<SavingsGoalId?, Long> = texts.mapNotNull { (key, text) -> GoalForm.parseMinor(text, currency)?.let { key to it } }.toMap()
    val left = GoalSplit.leftMinor(goals, source, typed)
    val error = GoalSplit.error(goals, source, typed, currency)
    val moves = GoalSplit.moves(source, typed)
    val sourceName = goals.goals.firstOrNull { it.goal.id == source }?.goal?.name
    Text(if (sourceName == null) "Разложить" else "Переложить", style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
    Text(
        if (sourceName == null) "Не разложено на «${ui.account.name}»" else "Осталось в «$sourceName»",
        style = MonetaTheme.typography.labelMedium,
        color = colors.onSurfaceVariant,
    )
    Text(
        withCurrencyGlyphs(formatAmount(Money(left, currency), AmountSign.Auto)),
        style = MonetaTheme.amountTypography.large,
        color = if (left < 0) colors.error else colors.onSurface,
    )
    val destinations: List<Pair<SavingsGoalId?, String>> = goals.open.filter { it.goal.id != source }.map { it.goal.id to it.goal.name } +
        if (source != null) listOf(null to "Не разложено") else emptyList()
    destinations.forEach { (key, name) ->
        val state = goals.goals.firstOrNull { it.goal.id == key }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
                    if (state != null) {
                        Text(
                            "${plainAmount(state.savedMinor, currency)} из ${plainAmount(state.goal.targetMinor, currency)}",
                            style = MonetaTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                val rest = left + (typed[key] ?: 0L)
                if (rest > 0) {
                    MtButton("Всё сюда", { texts[key] = decimalText(rest, currency) }, variant = ButtonVariant.Text)
                }
            }
            TextInputField(
                "add",
                texts[key].orEmpty(),
                { texts[key] = it },
                placeholder = "0",
                visualTransformation = GroupedAmountTransformation,
                keyboardOptions = decimal,
            )
        }
    }
    error?.let { Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodySmall, color = colors.error) }
    MtButton(
        "Готово",
        { actions.move(moves); onDismiss() },
        modifier = Modifier.fillMaxWidth(),
        enabled = error == null && moves.isNotEmpty(),
    )
}

@Composable
private fun TakeBackContent(ui: AccountGoalsUi, texts: MutableMap<SavingsGoalId, String>, onDismiss: () -> Unit, actions: GoalsActions) {
    val colors = MonetaTheme.colors
    val currency = ui.account.currency
    val goals = ui.goals
    val typed: Map<SavingsGoalId, Long> = texts.mapNotNull { (key, text) -> GoalForm.parseMinor(text, currency)?.let { key to it } }.toMap()
    val over = GoalSplit.overMinor(goals, typed)
    val error = GoalSplit.takeBackError(goals, typed, currency)
    val moves = GoalSplit.takeBackMoves(typed)
    Text("Убрать из целей", style = MonetaTheme.typography.titleLarge, color = colors.onSurface)
    Text("Разложено больше, чем на счёте, на", style = MonetaTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    Text(
        withCurrencyGlyphs(formatAmount(Money(over, currency), AmountSign.None)),
        style = MonetaTheme.amountTypography.large,
        color = if (over > 0) colors.error else colors.onSurface,
    )
    goals.open.filter { it.savedMinor > 0 }.forEach { state ->
        val key = state.goal.id
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(state.goal.name, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
                    Text(
                        "в цели ${plainAmount(state.savedMinor, currency)}",
                        style = MonetaTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                val take = minOf(state.savedMinor, over + (typed[key] ?: 0L))
                if (take > 0) MtButton("Убрать отсюда", { texts[key] = decimalText(take, currency) }, variant = ButtonVariant.Text)
            }
            TextInputField(
                "remove",
                texts[key].orEmpty(),
                { texts[key] = it },
                placeholder = "0",
                visualTransformation = GroupedAmountTransformation,
                keyboardOptions = decimal,
            )
        }
    }
    error?.let { Text(withCurrencyGlyphs(it), style = MonetaTheme.typography.bodySmall, color = colors.error) }
    MtButton(
        "Готово",
        { actions.move(moves); onDismiss() },
        modifier = Modifier.fillMaxWidth(),
        enabled = error == null && moves.isNotEmpty(),
    )
}

private fun decimalText(minor: Long, currency: CurrencyCode): String =
    Money(minor, currency).toDecimalString().replace('.', ',').removeSuffix(",00")

private const val EMPTY_HINT = "Разделите деньги счёта на несколько целей: отпуск, ремонт, подушка. Остальное — «не разложено»."
