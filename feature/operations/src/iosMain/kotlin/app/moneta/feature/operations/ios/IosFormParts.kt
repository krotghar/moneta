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
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.ui.text.input.KeyboardType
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
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.SwitchRow
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.designsystem.ios.nativeKeyboard
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.feature.operations.entry.AccountChipUi
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.EntryUiMapper
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay

/** The steps of the sheet that open natively on top of the form. */
internal enum class EntryStep { Date, Categories, Payee, Tags, NewPerson }

/** `null` while no account is chosen: the field has no currency then. */
internal val AmountFieldUi.code: CurrencyCode? get() = currency.substringAfterLast(' ').takeIf { it.length == 3 }?.let(::CurrencyCode)

@Composable
internal fun Caption(text: String) =
    IosText(text, IosTheme.type.subheadline, IosTheme.colors.secondary, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp))

/** The typed amount, as large as the width allows, with the caret of the keypad. */
@Composable
internal fun AmountLine(field: AmountFieldUi, focused: Boolean, size: Float, modifier: Modifier = Modifier, quiet: Boolean = false, onTap: () -> Unit) {
    val colors = IosTheme.colors
    val empty = field.value.isEmpty() || field.value == "0"
    val value = field.value.ifEmpty { "0" }
    val symbol = field.code?.let(::currencySymbol).orEmpty()
    val expression = value.any { it == '+' || it == '\u2212' } && !value.startsWith("+")
    val text = if (expression || symbol.isEmpty()) value else "$value\u00A0$symbol"
    val caret = blinking(focused, value)
    // Never smaller than the text around it, whatever its size.
    val size = maxOf(size, IosTheme.type.body.fontSize.value * 1.1f)
    val color = when {
        empty -> colors.tertiary
        field.kind == AmountFieldKind.Income -> colors.income
        quiet -> colors.secondary
        else -> colors.label
    }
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

@Composable
internal fun Line(text: String, style: TextStyle, color: Color = IosTheme.colors.secondary) =
    IosText(text, style.copy(textAlign = TextAlign.Center), color, Modifier.clearAndSetSemantics { contentDescription = spokenAmount(text) })

@Composable
internal fun ChipRow(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = IosMetrics.Margin).padding(bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    content = content,
)

@Composable
internal fun Accounts(accounts: List<AccountChipUi>, onSelect: (AccountId) -> Unit, onMore: (() -> Unit)? = null) {
    ChipRow {
        accounts.forEach { account -> Chip(account.name, sfSymbolOf(account.icon), account.selected) { onSelect(account.id) } }
        if (onMore != null) Chip("Ещё", "ellipsis", selected = false, onMore)
    }
}

@Composable
internal fun Chip(name: String, symbol: String, selected: Boolean, onClick: () -> Unit) {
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
internal fun Tiles(items: List<CategoryPickerItem>, selectedKey: String?, left: Map<String, Money>, onPick: (CategoryId?) -> Unit, onAll: () -> Unit) {
    if (IosTheme.type.huge) return TileRows(items, selectedKey, left, onPick, onAll)
    val columns = if (IosTheme.type.large) 3 else 4
    val shown: List<CategoryPickerItem?> = items + null
    Column(Modifier.padding(horizontal = IosMetrics.Margin), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.chunked(columns).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                line.forEach { item ->
                    if (item == null) {
                        Tile(Modifier.weight(1f), "Все", "ellipsis", null, null, selected = false, onAll)
                    } else {
                        Tile(Modifier.weight(1f), item.name, sfSymbolOf(item.icon), item, left[item.key], item.key == selectedKey) {
                            onPick(if (item.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(item.key)))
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
            maxLines = if (IosTheme.type.large || ' ' in name) 2 else 1,
            keepsWords = true,
        )
        if (amount != null) IosText(amount, IosTheme.type.caption.tabular(), if (negative) colors.red else colors.secondary, maxLines = 1)
    }
}

/** At the accessibility sizes the tiles are rows. */
@Composable
private fun TileRows(items: List<CategoryPickerItem>, selectedKey: String?, left: Map<String, Money>, onPick: (CategoryId?) -> Unit, onAll: () -> Unit) {
    items.forEachIndexed { index, item ->
        val amount = left[item.key]
        val text = amount?.let { formatAmount(it, AmountSign.Auto) }
        val on = item.key == selectedKey
        val pick = { onPick(if (item.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(item.key))) }
        GroupCell(RowPlace(first = index == 0, last = false)) {
            val spoken = listOfNotNull(item.name, text?.let { "осталось ${spokenAmount(it)}" }, "выбрано".takeIf { on }).joinToString(", ")
            PressableRow(pick, Modifier.spokenRow(spoken, onClick = pick)) {
                Column(Modifier.weight(1f)) {
                    IosText(item.name, IosTheme.type.body, IosTheme.colors.label)
                    if (text != null) {
                        IosText(text, IosTheme.type.subheadline.tabular(), if (amount.amountMinor < 0) IosTheme.colors.red else IosTheme.colors.secondary, maxLines = 1, whole = true)
                    }
                }
                SfSymbol("checkmark", 18f, if (on) IosTheme.colors.tint else Color.Transparent, bold = true)
            }
        }
    }
    GroupCell(RowPlace(first = items.isEmpty(), last = true)) {
        PressableRow(onAll, Modifier.spokenRow("Все", onClick = onAll)) {
            IosText("Все", IosTheme.type.body, IosTheme.colors.label, Modifier.weight(1f))
            SfSymbol("chevron.right", 15f, IosTheme.colors.tertiary, bold = true)
        }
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

/** [onDone] — the return key: a new operation is written with the key of the keypad, which comes back. */
internal class CommentField(val text: String, val onText: (String) -> Unit, val onFocus: (Boolean) -> Unit, val onDone: () -> Unit)

/** The rows of the form and the comment under them. */
internal class FormField(val title: String, val value: String, val step: EntryStep)

@Composable
internal fun Fields(link: ScrollLink, fields: List<FormField>, comment: CommentField, onStep: (EntryStep) -> Unit) {
    Column(Modifier.padding(top = 12.dp)) {
        fields.forEachIndexed { index, field ->
            GroupCell(RowPlace(first = index == 0, last = false)) { LinkRow(field.title, field.value) { onStep(field.step) } }
        }
        GroupCell(RowPlace(first = fields.isEmpty(), last = true)) {
            TextRow(
                "Комментарий",
                comment.text,
                comment.onText,
                onFocus = {
                    link.revealsEnd = it
                    comment.onFocus(it)
                },
                onDone = comment.onDone,
            )
        }
    }
}

/**
 * What the field shows. The model answers a letter later than the next one is typed: its answers to what is typed here
 * are passed by, and only a text of its own replaces the field.
 */
private class Typed(text: String) {
    var shown by mutableStateOf(text)
        private set
    private val unanswered = mutableListOf<String>()

    fun type(text: String) {
        shown = text
        unanswered += text
    }

    fun answer(text: String) {
        if (text == shown) unanswered.clear() else if (text !in unanswered) shown = text
    }
}

@Composable
private fun rememberTyped(text: String): Typed {
    val typed = remember { Typed(text) }
    LaunchedEffect(text) { typed.answer(text) }
    return typed
}

/** A row with a text field: a touch anywhere in it starts the typing. */
@Composable
internal fun TextRow(
    title: String,
    text: String,
    onText: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text,
    placeholder: String = "",
    takesFocus: () -> Boolean = { false },
    onFocus: (Boolean) -> Unit = {},
    onDone: () -> Unit = {},
) {
    val colors = IosTheme.colors
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(requester) { if (takesFocus()) requester.requestFocus() }
    val stacked = IosTheme.type.large
    val style = IosTheme.type.body.copy(textAlign = if (stacked) TextAlign.Start else TextAlign.End)
    val place = Modifier
        .fillMaxWidth()
        // VoiceOver goes to the field itself.
        .pointerInput(requester) { detectTapGestures { requester.requestFocus() } }
        .heightIn(min = IosMetrics.RowHeight)
        .padding(horizontal = IosMetrics.Margin, vertical = if (stacked) 8.dp else 0.dp)
    val name = @Composable { IosText(title, IosTheme.type.body, colors.label, Modifier.clearAndSetSemantics {}) }
    val typed = rememberTyped(text)
    val field = @Composable { width: Modifier ->
        BasicTextField(
            typed.shown,
            {
                typed.type(it)
                onText(it)
            },
            width.focusRequester(requester).semantics { contentDescription = title }.onFocusChanged { onFocus(it.hasFocus) },
            textStyle = style.copy(color = colors.secondary),
            singleLine = true,
            cursorBrush = SolidColor(colors.tint),
            keyboardOptions = nativeKeyboard(ImeAction.Done).copy(keyboardType = keyboard),
            keyboardActions = KeyboardActions(onDone = {
                focus.clearFocus()
                onDone()
            }),
            decorationBox = { input ->
                Box(propagateMinConstraints = true) {
                    if (typed.shown.isEmpty() && placeholder.isNotEmpty()) IosText(placeholder, style, colors.tertiary, Modifier.fillMaxWidth().clearAndSetSemantics {}, maxLines = 1)
                    input()
                }
            },
        )
    }
    if (stacked) {
        Column(place) {
            name()
            field(Modifier.fillMaxWidth())
        }
    } else {
        Row(place, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            name()
            field(Modifier.weight(1f))
        }
    }
}

/** The last row of an edit. */
@Composable
internal fun DeleteRow(onDelete: () -> Unit) {
    Spacer(Modifier.size(16.dp))
    GroupCell(RowPlace.Single) { PressableRow(onDelete) { IosText("Удалить", IosTheme.type.body, IosTheme.colors.red) } }
}

@Composable
internal fun Recorded(text: String) =
    IosText(text, IosTheme.type.subheadline, IosTheme.colors.secondary, Modifier.padding(start = 32.dp, end = 32.dp, top = 14.dp))

/** «Запомнить сумму» while the typed amount differs from the one of the rule. */
@Composable
internal fun RememberAmount(on: Boolean, onChange: (Boolean) -> Unit) =
    GroupCell(RowPlace.Single, Modifier.padding(bottom = 12.dp)) { SwitchRow("Запомнить сумму", on, onChange) }

@Composable
internal fun LinkRow(title: String, value: String, onClick: () -> Unit) = ValueRow(title, value, onClick = onClick)
