package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.component.AmountFieldKind
import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.currencySymbol
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.IosAvatar
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.IosTrace
import app.moneta.core.designsystem.ios.LinkedColumn
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.NativeSegments
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.nativeKeyboard
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.AccountChipUi
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.BalanceUi
import app.moneta.feature.operations.entry.EntryUiMapper
import app.moneta.feature.operations.entry.EntryUiState
import app.moneta.feature.operations.entry.EntryViewModel
import app.moneta.feature.operations.entry.logic.AmountSlot
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.entry.logic.EntryKind
import kotlinx.coroutines.delay
import kotlin.uuid.Uuid

/** The steps of the sheet that open natively on top of the form. */
internal enum class EntryStep { Date, Categories, Payee, Tags }

private val kinds = listOf("Расход", "Доход", "Перевод")

/** `null` while no account is chosen: the field has no currency then. */
internal val AmountFieldUi.code: CurrencyCode? get() = currency.substringAfterLast(' ').takeIf { it.length == 3 }?.let(::CurrencyCode)

@Composable
internal fun EntryForm(link: ScrollLink, state: EntryUiState.Ready, model: EntryViewModel, onStep: (EntryStep) -> Unit, onDelete: () -> Unit) {
    LinkedColumn(link) {
        Column(Modifier.padding(bottom = 24.dp)) {
            if (state.post == null) {
                NativeSegments(kinds, state.kindIndex, { model.setKind(EntryKind.entries[it]) }, Modifier.padding(horizontal = IosMetrics.Margin))
            }
            Amount(state, model)
            if (state.kind == EntryKind.Transfer) {
                Caption("Откуда")
                Accounts(state.fromAccounts, model::selectAccount)
                Caption("Куда")
                Accounts(state.toAccounts, model::selectToAccount)
            } else {
                Accounts(state.fromAccounts, model::selectAccount, model::expandAccounts.takeIf { state.showMoreAccounts })
            }
            if (state.categoryMode != CategoryMode.None) {
                if (state.categoryMode == CategoryMode.TransferOptional) Caption("Из какого конверта")
                Tiles(state, model) { onStep(EntryStep.Categories) }
            }
            Fields(link, state, model, onStep)
            state.recorded?.let { IosText(it, IosTheme.type.subheadline, IosTheme.colors.secondary, Modifier.padding(start = 32.dp, end = 32.dp, top = 14.dp)) }
            if (state.isEdit) {
                Spacer(Modifier.size(16.dp))
                GroupCell(RowPlace.Single) { PressableRow(onDelete) { IosText("Удалить", IosTheme.type.body, IosTheme.colors.red) } }
            }
        }
    }
}

@Composable
private fun Caption(text: String) =
    IosText(text, IosTheme.type.subheadline, IosTheme.colors.secondary, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp))

@Composable
private fun Amount(state: EntryUiState.Ready, model: EntryViewModel) {
    val foreign = state.foreign
    val first = foreign?.original ?: state.from
    val second = foreign?.account ?: state.to
    val focus = LocalFocusManager.current
    val type = { slot: AmountSlot ->
        focus.clearFocus()
        model.focus(slot)
    }
    val large = IosTheme.type.large
    Column(Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // The chip takes the same room on both sides: the amount stays in the middle of the sheet.
            val room = if (state.currencyChip != null && !large) 74.dp else 0.dp
            AmountLine(first, state.keypadVisible && state.focused == AmountSlot.From, if (second != null) 36f else 46f, Modifier.padding(horizontal = room)) { type(AmountSlot.From) }
            if (!large) Box(Modifier.align(Alignment.CenterEnd)) { CurrencyMenu(state, model) }
        }
        if (large) CurrencyMenu(state, model)
        if (second != null) {
            AmountLine(second, state.keypadVisible && state.focused == AmountSlot.To, 28f, quiet = true) { type(AmountSlot.To) }
        }
        UnderAmount(state, first)
    }
}

@Composable
private fun CurrencyMenu(state: EntryUiState.Ready, model: EntryViewModel) {
    val chip = state.currencyChip ?: return
    val code = chip.label.substringAfterLast(' ')
    val choices = state.currencySheet.map { row -> MenuChoice("${row.code.value}, ${row.avatar}", row.selected) { model.selectCurrency(row.code) } }
    MenuAnchor("Валюта, $code", choices) {
        Row(
            Modifier.clip(CircleShape).background(IosTheme.colors.fill).heightIn(min = 36.dp).padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IosText(code, IosTheme.type.subheadline.copy(fontWeight = FontWeight.Medium), IosTheme.colors.label)
            SfSymbol("chevron.up.chevron.down", 9f, IosTheme.colors.secondary, bold = true)
        }
    }
}

/** The typed amount, as large as the width allows, with the caret of the keypad. */
@Composable
private fun AmountLine(field: AmountFieldUi, focused: Boolean, size: Float, modifier: Modifier = Modifier, quiet: Boolean = false, onTap: () -> Unit) {
    val colors = IosTheme.colors
    val empty = field.value.isEmpty() || field.value == "0"
    val value = field.value.ifEmpty { "0" }
    val symbol = field.code?.let(::currencySymbol).orEmpty()
    val expression = value.any { it == '+' || it == '\u2212' } && !value.startsWith("+")
    val text = if (expression || symbol.isEmpty()) value else "$value\u00A0$symbol"
    val caret = blinking(focused, value)
    val color = when {
        empty -> colors.tertiary
        field.kind == AmountFieldKind.Income -> colors.income
        quiet -> colors.secondary
        else -> colors.label
    }
    SideEffect { IosTrace.mark("amount $value") }
    val style = TextStyle(fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp, lineHeight = (size * 1.13f).sp, textAlign = TextAlign.Center).tabular()
    Row(
        modifier
            .clickable(interactionSource = null, indication = null, onClick = onTap)
            .clearAndSetSemantics {
                contentDescription = "${field.label}, ${spokenAmount("$value $symbol")}"
                role = Role.Button
                onClick { onTap(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text,
            Modifier.weight(1f, fill = false),
            style = style.copy(color = color),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 17.sp, maxFontSize = size.sp, stepSize = 1.sp),
        )
        // The room for the caret is always there: the amount does not move when it appears.
        Box(Modifier.size(2.dp, (size * 0.82f).dp).background(if (caret) colors.tint else Color.Transparent))
    }
}

@Composable
private fun blinking(on: Boolean, value: String): Boolean {
    var shown by remember { mutableStateOf(true) }
    // The caret is solid while something is typed.
    LaunchedEffect(on, value) {
        shown = true
        while (on) {
            delay(500)
            shown = !shown
        }
    }
    return on && shown
}

private const val BALANCE = "баланс "

/** One line under the amount: the result of an expression, the future date, the envelope or the account after saving. */
@Composable
private fun UnderAmount(state: EntryUiState.Ready, first: AmountFieldUi) {
    val colors = IosTheme.colors
    val type = IosTheme.type.subheadline.tabular()
    val sum = typedAmount(first.value, first.code).sum
    val envelope = state.from.envelope ?: state.to?.envelope ?: state.foreign?.account?.envelope
    val name = state.categoryItems.firstOrNull { it.key == state.selectedCategoryKey && it.key != EntryUiMapper.NO_CATEGORY_KEY }?.name
    val account = state.foreign?.account ?: state.from
    val balance = state.fromBalance ?: account.labelEnd?.takeIf { it.startsWith(BALANCE) }?.let { BalanceUi(it, account.labelEndNegative) }
    when {
        first.hint != null -> Line(first.hint, type)
        sum != null -> Line(sum, type.copy(fontWeight = FontWeight.SemiBold))
        state.futureNote != null -> Line("${state.dateChip}: будет ждать «Провести»", type, colors.orange)
        envelope != null -> Line(
            "${name ?: envelope.label.replaceFirstChar { it.uppercase() }}: ${envelope.amount}",
            type,
            if (envelope.negative) colors.red else colors.secondary,
        )
        balance != null -> Line("${state.fromAccountName}: ${balance.text.removePrefix(BALANCE)}", type, if (balance.negative) colors.red else colors.secondary)
    }
    state.foreign?.source?.let { Line(it.text, IosTheme.type.footnote) }
    state.rateText?.let { Line(it, IosTheme.type.footnote) }
}

@Composable
private fun Line(text: String, style: TextStyle, color: Color = IosTheme.colors.secondary) =
    IosText(text, style.copy(textAlign = TextAlign.Center), color, Modifier.clearAndSetSemantics { contentDescription = spokenAmount(text) })

@Composable
private fun Accounts(accounts: List<AccountChipUi>, onSelect: (app.moneta.core.model.account.AccountId) -> Unit, onMore: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = IosMetrics.Margin).padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        accounts.forEach { account -> Chip(account.name, sfSymbolOf(account.icon), account.selected) { onSelect(account.id) } }
        if (onMore != null) Chip("Ещё", "ellipsis", selected = false, onMore)
    }
}

@Composable
private fun Chip(name: String, symbol: String, selected: Boolean, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val height = if (IosTheme.type.large) 44.dp else 36.dp
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (selected) colors.tint else colors.cell)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .heightIn(min = height)
            .padding(horizontal = 13.dp)
            .clearAndSetSemantics {
                contentDescription = name
                role = Role.Button
                this.selected = selected
                onClick { onClick(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SfSymbol(symbol, 12f, if (selected) colors.onTint else colors.secondary)
        IosText(name, IosTheme.type.subheadline, if (selected) colors.onTint else colors.label, maxLines = 1)
    }
}

@Composable
private fun Tiles(state: EntryUiState.Ready, model: EntryViewModel, onAll: () -> Unit) {
    val columns = if (IosTheme.type.large) 3 else 4
    val shown: List<CategoryPickerItem?> = state.categoryItems + null
    Column(Modifier.padding(horizontal = IosMetrics.Margin), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.chunked(columns).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                line.forEach { item ->
                    if (item == null) {
                        Tile(Modifier.weight(1f), "Все", "ellipsis", null, null, selected = false, onAll)
                    } else {
                        Tile(Modifier.weight(1f), item.name, sfSymbolOf(item.icon), item, state.envelopes[item.key], item.key == state.selectedCategoryKey) {
                            model.toggleCategory(if (item.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(item.key)))
                        }
                    }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tile(modifier: Modifier, name: String, symbol: String, item: CategoryPickerItem?, left: Money?, selected: Boolean, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val color = if (item == null) colors.category(app.moneta.core.designsystem.theme.CategoryColor.Graphite) else colors.category(item.color)
    val amount = left?.let(::tileAmount)
    val negative = left != null && left.amountMinor < 0
    Column(
        modifier
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(vertical = 3.dp)
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(name, amount?.let { "осталось ${spokenAmount(it)}" }).joinToString(", ")
                role = Role.Button
                this.selected = selected
                onClick { onClick(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            IosAvatar(symbol, color, 46.dp)
            if (selected) Box(Modifier.size(56.dp).border(2.5.dp, colors.tint, CircleShape))
        }
        val type = IosTheme.type.footnote
        IosText(
            name,
            type.copy(textAlign = TextAlign.Center, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            colors.label,
            maxLines = if (IosTheme.type.large) 2 else 1,
        )
        if (amount != null) IosText(amount, IosTheme.type.caption.tabular(), if (negative) colors.red else colors.secondary, maxLines = 1)
    }
}

/** Whole units: a tile is narrow; from a million on — «1,2 млн». */
private fun tileAmount(money: Money): String {
    val text = formatAmount(money, AmountSign.Auto, wholeUnits = true)
    val units = kotlin.math.abs(money.amountMinor) / 100
    if (money.currency.value != "AMD" || units < 1_000_000) return text
    val tenths = (units + 50_000) / 100_000
    return "${if (money.amountMinor < 0) "\u2212" else ""}${tenths / 10},${tenths % 10}\u00A0млн"
}

@Composable
private fun Fields(link: ScrollLink, state: EntryUiState.Ready, model: EntryViewModel, onStep: (EntryStep) -> Unit) {
    val rows = buildList {
        if (state.isEdit) add(EntryStep.Date)
        if (state.showPayee) add(EntryStep.Payee)
        if (state.showTags) add(EntryStep.Tags)
    }
    Column(Modifier.padding(top = 12.dp)) {
        rows.forEachIndexed { index, step ->
            GroupCell(RowPlace(first = index == 0, last = false)) {
                when (step) {
                    EntryStep.Date -> LinkRow("Дата", state.dateChip) { onStep(step) }
                    EntryStep.Payee -> LinkRow("Получатель", state.payeeName) { onStep(step) }
                    EntryStep.Tags -> LinkRow("Метки", state.tagLabels.joinToString(" ") { "#${it.name}" }) { onStep(step) }
                    EntryStep.Categories -> Unit
                }
            }
        }
        GroupCell(RowPlace(first = rows.isEmpty(), last = true)) {
            val focus = LocalFocusManager.current
            val requester = remember { FocusRequester() }
            Row(
                Modifier
                    .fillMaxWidth()
                    // A touch anywhere in the row; VoiceOver goes to the field itself.
                    .pointerInput(requester) { detectTapGestures { requester.requestFocus() } }
                    .heightIn(min = IosMetrics.RowHeight)
                    .padding(horizontal = IosMetrics.Margin),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IosText("Комментарий", IosTheme.type.body, IosTheme.colors.label, Modifier.clearAndSetSemantics {})
                BasicTextField(
                    state.comment,
                    model::setComment,
                    Modifier
                        .weight(1f)
                        .focusRequester(requester)
                        .semantics { contentDescription = "Комментарий" }
                        .onFocusChanged {
                            link.revealsEnd = it.hasFocus
                            model.onCommentFocus(it.hasFocus)
                        },
                    textStyle = IosTheme.type.body.copy(color = IosTheme.colors.secondary, textAlign = TextAlign.End),
                    singleLine = true,
                    cursorBrush = SolidColor(IosTheme.colors.tint),
                    keyboardOptions = nativeKeyboard(ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        focus.clearFocus()
                        // A new operation is written with the key of the keypad.
                        if (!state.isEdit) model.openKeypad()
                    }),
                )
            }
        }
    }
}

@Composable
private fun LinkRow(title: String, value: String, onClick: () -> Unit) {
    PressableRow(onClick, Modifier.spokenRow(listOf(title, value).filter { it.isNotEmpty() }.joinToString(", "), onClick = onClick)) {
        IosText(title, IosTheme.type.body, IosTheme.colors.label)
        IosText(value, IosTheme.type.body.copy(textAlign = TextAlign.End), IosTheme.colors.secondary, Modifier.weight(1f), maxLines = 1)
        SfSymbol("chevron.right", 13f, IosTheme.colors.tertiary, bold = true)
    }
}
