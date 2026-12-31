package app.moneta.core.designsystem.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlin.math.roundToInt
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.VisualTransformation
import app.moneta.core.designsystem.format.toInputAmountText
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs

/** Colour of the value in [AmountField]. */
enum class AmountFieldKind { Expense, Income, Neutral }

/** The fill of [AmountField] where its usual one is the fill of what it stands on. */
val LocalAmountFieldColor = staticCompositionLocalOf { Color.Unspecified }

/**
 * Amount field of quick entry, filled only from [Keypad] — the system keyboard never opens. [value] is the
 * already formatted amount or expression result («18 400»), [currency] — the account currency label («֏ AMD»):
 * the currency is not switched here, another currency means another account. [compact] — the two 32/40 fields
 * of a transfer between currencies. [focused] — the field the keypad types into when there are two of them.
 * Outline: none when idle, 2 `primary` when [focused], 2 `error` on [error].
 * [labelContent] replaces the [label] text, e.g. with an account chooser chip. [currencyContent] replaces the currency
 * text at the right of the value, e.g. with a currency chooser chip. [labelEndNegative] paints [labelEnd] `error`, like a
 * negative balance. [footer] and [footerEnd] — a last row under the value, e.g. the envelope after saving;
 * [footerNegative] paints it `error`. [caret] — the position of the caret in [value], `null` — after the last character;
 * [onCaret] — a tap on the amount, with the nearest position in [value] (it may fall next to a thousands separator).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AmountField(
    value: String,
    currency: String,
    label: String,
    modifier: Modifier = Modifier,
    labelEnd: String? = null,
    labelEndNegative: Boolean = false,
    kind: AmountFieldKind = AmountFieldKind.Neutral,
    compact: Boolean = false,
    showCaret: Boolean = true,
    focused: Boolean = false,
    error: Boolean = false,
    hint: String? = null,
    footer: String? = null,
    footerEnd: String? = null,
    footerNegative: Boolean = false,
    footerWraps: Boolean = false,
    labelContent: (@Composable RowScope.() -> Unit)? = null,
    currencyContent: (@Composable () -> Unit)? = null,
    caret: Int? = null,
    onCaret: ((Int) -> Unit)? = null,
) {
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val outlineWidth = when {
        error || focused -> 2.dp
        else -> 0.dp
    }
    val outline = when {
        error -> colors.error
        focused -> colors.primary
        else -> Color.Transparent
    }
    val hero = MonetaTheme.amountTypography.hero
    val proportional = hero.copy(fontFeatureSettings = "pnum")
    val valueStyle = if (compact) proportional.copy(fontSize = 32.sp, lineHeight = 40.sp) else proportional
    val valueColor = when (kind) {
        AmountFieldKind.Expense -> extended.amountExpense
        AmountFieldKind.Income -> extended.amountIncome
        AmountFieldKind.Neutral -> colors.onSurface
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .background(LocalAmountFieldColor.current.takeOrElse { colors.surfaceContainerLow })
            .border(outlineWidth, outline, MtShapes.lg)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space3),
        verticalArrangement = Arrangement.spacedBy(Spacing.space1),
    ) {
        val labelStyle = MonetaTheme.typography.labelMedium
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                if (labelContent != null) {
                    labelContent()
                } else {
                    Text(withCurrencyGlyphs(label), style = labelStyle, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (labelEnd != null) {
                val labelEndColor = if (labelEndNegative) colors.error else colors.onSurfaceVariant
                Text(withCurrencyGlyphs(labelEnd), style = labelStyle, color = labelEndColor, maxLines = 1, softWrap = false)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2), verticalAlignment = if (currencyContent != null) Alignment.CenterVertically else Alignment.Top) {
            val caretHeight = with(LocalDensity.current) { (valueStyle.fontSize * 0.9f).toDp() }
            // A caret inside the value is drawn over the text; the box after it stays, unpainted, so nothing shifts.
            val inner = caret?.takeIf { it >= 0 && it < value.length }?.let { toShownPosition(value, it) }
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            val currentValue by rememberUpdatedState(value)
            val currentOnCaret by rememberUpdatedState(onCaret)
            val tap = if (onCaret == null) {
                Modifier
            } else {
                Modifier.pointerInput(Unit) {
                    detectTapGestures { offset ->
                        layout?.let { currentOnCaret?.invoke(toValuePosition(currentValue, it.getOffsetForPosition(offset))) }
                    }
                }
            }
            val innerCaret = if (!showCaret || inner == null) {
                Modifier
            } else {
                Modifier.drawWithContent {
                    drawContent()
                    val measured = layout ?: return@drawWithContent
                    val x = measured.getHorizontalPosition(inner.coerceAtMost(measured.layoutInput.text.length), usePrimaryDirection = true)
                    val height = caretHeight.toPx()
                    drawRect(colors.primary, Offset(x - 1.dp.toPx(), (size.height - height) / 2), Size(2.dp.toPx(), height))
                }
            }
            AmountText(
                toInputAmountText(value),
                valueStyle,
                valueColor,
                (if (currencyContent != null) Modifier else Modifier.alignByBaseline()).then(tap).then(innerCaret),
                onTextLayout = { layout = it },
            )
            if (showCaret) {
                Box(Modifier.align(Alignment.CenterVertically).width(2.dp).height(caretHeight).background(if (inner == null) colors.primary else Color.Transparent))
            }
            Spacer(Modifier.weight(1f))
            if (currencyContent != null) {
                currencyContent()
            } else {
                Text(
                    withCurrencyGlyphs(currency),
                    style = MonetaTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline().padding(horizontal = Spacing.space1),
                )
            }
        }
        if (hint != null) {
            Text(
                withCurrencyGlyphs(hint),
                style = MonetaTheme.amountTypography.small,
                color = if (error) colors.error else colors.onSurfaceVariant,
            )
        }
        if (footer != null) {
            val footerStyle = MonetaTheme.amountTypography.small
            val footerColor = if (footerNegative) colors.error else colors.onSurfaceVariant
            // With money on both sides nothing is cut and the pair stands in two lines; a name is cut, so the card keeps its height.
            if (footerWraps) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                    Text(withCurrencyGlyphs(footer), style = footerStyle, color = footerColor)
                    if (footerEnd != null) {
                        Text(withCurrencyGlyphs(footerEnd), Modifier.weight(1f).width(IntrinsicSize.Max), style = footerStyle, color = footerColor, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                    Text(withCurrencyGlyphs(footer), Modifier.weight(1f), style = footerStyle, color = footerColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (footerEnd != null) {
                        Text(withCurrencyGlyphs(footerEnd), style = footerStyle, color = footerColor, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** Position in the text on the screen of the position [position] in the value of [AmountField]. */
internal fun toShownPosition(value: String, position: Int): Int = toInputAmountText(value.substring(0, position)).length

/** Position in the value of [AmountField] of the position [shown] in the text on the screen. */
internal fun toValuePosition(value: String, shown: Int): Int =
    (0..value.length).firstOrNull { toShownPosition(value, it) >= shown } ?: value.length

/** Rate between the two fields of a transfer between currencies; the button swaps the accounts. */
@Composable
fun RateLine(
    text: String,
    onSwap: () -> Unit,
    modifier: Modifier = Modifier,
    swapContentDescription: String = "Поменять счета местами",
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space2, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(MtShapes.full).clickable(role = Role.Button, onClick = onSwap),
            contentAlignment = Alignment.Center,
        ) { MtIcon("swap_vert", contentDescription = swapContentDescription, tint = MonetaTheme.colors.primary) }
        Text(withCurrencyGlyphs(text), style = MonetaTheme.amountTypography.small, color = MonetaTheme.colors.onSurfaceVariant)
    }
}

/** Key of [Keypad]. */
sealed interface KeypadKey {
    data class Digit(val value: Int) : KeypadKey {
        init {
            require(value in 0..9) { "Digit must be 0..9: $value" }
        }
    }

    data object Comma : KeypadKey

    data object DoubleZero : KeypadKey
    data object Plus : KeypadKey
    data object Minus : KeypadKey
    data object Backspace : KeypadKey
}

/**
 * Own keypad of quick entry, 4×4: digits, `,`, `00`, `+` and `−` for expressions, backspace and ✓.
 * [onDone] saves right away; a long press on backspace calls [onClear].
 */
@Composable
fun Keypad(
    onKey: (KeypadKey) -> Unit,
    onDone: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    doneContentDescription: String = "Сохранить",
    backspaceContentDescription: String = "Стереть",
    doneIcon: String = "check",
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            DigitKey(1, onKey); DigitKey(2, onKey); DigitKey(3, onKey)
            Key(KeyStyle.Op, onClick = { onKey(KeypadKey.Backspace) }, onLongClick = onClear, description = backspaceContentDescription) {
                MtIcon("backspace", tint = it)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            DigitKey(4, onKey); DigitKey(5, onKey); DigitKey(6, onKey)
            TextKey("+", KeyStyle.Op) { onKey(KeypadKey.Plus) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            DigitKey(7, onKey); DigitKey(8, onKey); DigitKey(9, onKey)
            TextKey("−", KeyStyle.Op) { onKey(KeypadKey.Minus) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            TextKey(",", KeyStyle.Digit) { onKey(KeypadKey.Comma) }
            DigitKey(0, onKey)
            TextKey("00", KeyStyle.Digit, DOUBLE_ZERO_DESCRIPTION) { onKey(KeypadKey.DoubleZero) }
            Key(KeyStyle.Done, onClick = onDone, description = doneContentDescription) { MtIcon(doneIcon, size = 32.dp, tint = it) }
        }
    }
}

/** Key of [CalcKeypad]. */
sealed interface CalcKey {
    data class Digit(val value: Int) : CalcKey {
        init {
            require(value in 0..9) { "Digit must be 0..9: $value" }
        }
    }

    data object Comma : CalcKey
    data object DoubleZero : CalcKey
    data object Plus : CalcKey
    data object Minus : CalcKey
    data object Times : CalcKey
    data object Divide : CalcKey
    data object Backspace : CalcKey
    data object Clear : CalcKey
    data object Equals : CalcKey
}

/** Keypad of the «Калькулятор валют» screen, 4×5: digits, `,`, `00`, `+ − × ÷`, `C`, backspace and `=` over two columns; `fillHeight` makes the five rows share the height given. */
@Composable
fun CalcKeypad(
    onKey: (CalcKey) -> Unit,
    modifier: Modifier = Modifier,
    backspaceContentDescription: String = "Стереть",
    fillHeight: Boolean = false,
) {
    CompositionLocalProvider(LocalKeysFillHeight provides fillHeight) {
        CalcKeypadRows(onKey, modifier, backspaceContentDescription, fillHeight)
    }
}

@Composable
private fun CalcKeypadRows(
    onKey: (CalcKey) -> Unit,
    modifier: Modifier,
    backspaceContentDescription: String,
    fillHeight: Boolean,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
        val rowModifier = if (fillHeight) Modifier.weight(1f) else Modifier
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            CalcDigit(1, onKey); CalcDigit(2, onKey); CalcDigit(3, onKey)
            Key(
                KeyStyle.Op,
                onClick = { onKey(CalcKey.Backspace) },
                onLongClick = { onKey(CalcKey.Clear) },
                description = backspaceContentDescription,
            ) { MtIcon("backspace", tint = it) }
        }
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            CalcDigit(4, onKey); CalcDigit(5, onKey); CalcDigit(6, onKey)
            TextKey("+", KeyStyle.Op, "Плюс") { onKey(CalcKey.Plus) }
        }
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            CalcDigit(7, onKey); CalcDigit(8, onKey); CalcDigit(9, onKey)
            TextKey("−", KeyStyle.Op, "Минус") { onKey(CalcKey.Minus) }
        }
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            TextKey(",", KeyStyle.Digit) { onKey(CalcKey.Comma) }
            CalcDigit(0, onKey)
            TextKey("00", KeyStyle.Digit, DOUBLE_ZERO_DESCRIPTION) { onKey(CalcKey.DoubleZero) }
            TextKey("×", KeyStyle.Op, "Умножить") { onKey(CalcKey.Times) }
        }
        Row(rowModifier, horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
            Row(Modifier.weight(1f).then(if (fillHeight) Modifier.fillMaxHeight() else Modifier), horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                TextKey("C", KeyStyle.Op, "Очистить") { onKey(CalcKey.Clear) }
                TextKey("÷", KeyStyle.Op, "Разделить") { onKey(CalcKey.Divide) }
            }
            TextKey("=", KeyStyle.Done, "Посчитать") { onKey(CalcKey.Equals) }
        }
    }
}

/** [CalcKeypad] `fillHeight`: the keys share the height they are given instead of the fixed 56. */
private val LocalKeysFillHeight = staticCompositionLocalOf { false }

private enum class KeyStyle { Digit, Op, Done }

private const val DOUBLE_ZERO_DESCRIPTION = "Два нуля"

@Composable
private fun RowScope.DigitKey(value: Int, onKey: (KeypadKey) -> Unit) =
    TextKey(value.toString(), KeyStyle.Digit) { onKey(KeypadKey.Digit(value)) }

@Composable
private fun RowScope.CalcDigit(value: Int, onKey: (CalcKey) -> Unit) =
    TextKey(value.toString(), KeyStyle.Digit) { onKey(CalcKey.Digit(value)) }

@Composable
private fun RowScope.TextKey(label: String, style: KeyStyle, description: String? = null, onClick: () -> Unit) {
    Key(style, onClick = onClick, description = description) { color ->
        Text(
            label,
            style = MonetaTheme.amountTypography.medium.copy(
                fontSize = when (style) {
                    KeyStyle.Op -> 22.sp
                    KeyStyle.Done -> 28.sp
                    KeyStyle.Digit -> 24.sp
                },
                lineHeight = 32.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = color,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.Key(
    style: KeyStyle,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    description: String? = null,
    content: @Composable (Color) -> Unit,
) {
    val colors = MonetaTheme.colors
    val (container, contentColor) = when (style) {
        KeyStyle.Digit -> colors.surfaceContainerHigh to colors.onSurface
        KeyStyle.Op -> colors.surfaceContainerHighest to colors.onSurfaceVariant
        KeyStyle.Done -> colors.primary to colors.onPrimary
    }
    Box(
        Modifier
            .weight(1f)
            .then(if (LocalKeysFillHeight.current) Modifier.fillMaxHeight() else Modifier.height(56.dp))
            .clip(MtShapes.md)
            .background(container)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                role = Role.Button
                if (description != null) contentDescription = description
            },
        contentAlignment = Alignment.Center,
    ) { content(contentColor) }
}

/** Category of [CategoryPicker]: [key] identifies the selection, the rest is what is drawn. */
data class CategoryPickerItem(val key: String, val name: String, val icon: String, val color: CategoryColor)

/**
 * Category grid of quick entry: round 48 icons with a label, 4 per row, recent and frequent first. Shows at
 * most [maxItems] items (two rows with the last button), the last button «Все» opens the full list. Tiles are
 * rearranged with animation by [CategoryPickerItem.key]: they glide to the new places, new ones fade in, gone ones
 * fade out. While a finger is on the grid and [TOUCH_HOLD_MILLIS] after it is lifted the order does not change (the
 * selection does): the latest order is applied once the pause is over, or at once when a category gets selected.
 */
@Composable
fun CategoryPicker(
    items: List<CategoryPickerItem>,
    selectedKey: String?,
    onSelect: (CategoryPickerItem) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
    allLabel: String = "Все",
    maxItems: Int = 7,
) {
    val scope = rememberCoroutineScope()
    val unfrozen = remember { mutableStateOf(0) }
    val freeze = remember { OrderFreeze(items, scope, TOUCH_HOLD_MILLIS) { unfrozen.value++ } }
    unfrozen.value
    val seenSelection = remember { arrayOf(selectedKey) }
    if (seenSelection[0] != selectedKey) {
        seenSelection[0] = selectedKey
        if (selectedKey != null) freeze.thaw()
    }
    val shown = freeze.order(items).take(maxItems)
    val tracker = remember { LeavingTracker() }
    remember(shown) { tracker.update(shown) }
    val started = remember { booleanArrayOf(false) }
    val animateNew = started[0]
    SideEffect { started[0] = true }
    val gap = Spacing.space1
    val rowGap = Spacing.space3
    val rowsTarget = (shown.size + 1 + PICKER_COLUMNS - 1) / PICKER_COLUMNS
    val rows by animateFloatAsState(rowsTarget.toFloat(), tween(TILE_MOVE_MILLIS, easing = FastOutSlowInEasing))
    LookaheadScope {
        val scope = this
        Layout(
            content = {
                shown.forEachIndexed { index, item ->
                    key(item.key) {
                        PickerTile(scope, PickerSlot(index, leaving = false), visible = true, animateIn = animateNew, onGone = {}) { tileModifier ->
                            CategoryButton(item.name, item.icon, item.color, item.key == selectedKey, { onSelect(item) }, tileModifier)
                        }
                    }
                }
                key(ALL_TILE_KEY) {
                    PickerTile(scope, PickerSlot(shown.size, leaving = false), visible = true, animateIn = animateNew, onGone = {}) { tileModifier ->
                        MoreCategoryButton(allLabel, onShowAll, tileModifier)
                    }
                }
                tracker.leaving.values.toList().forEach { tile ->
                    key(tile.item.key) {
                        PickerTile(
                            scope,
                            PickerSlot(tile.index, leaving = true),
                            visible = false,
                            animateIn = false,
                            onGone = { tracker.leaving.remove(tile.item.key) },
                        ) { tileModifier ->
                            CategoryButton(tile.item.name, tile.item.icon, tile.item.color, false, {}, tileModifier.clearAndSetSemantics {})
                        }
                    }
                }
            },
            modifier = modifier.fillMaxWidth().selectableGroup().pointerInput(freeze) {
                awaitPointerEventScope {
                    var down = false
                    while (true) {
                        val pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                        if (pressed && !down) freeze.press()
                        if (!pressed && down) freeze.release()
                        down = pressed
                    }
                }
            },
        ) { measurables, constraints ->
            val gapPx = gap.roundToPx()
            val rowGapPx = rowGap.roundToPx()
            val cellWidth = ((constraints.maxWidth - gapPx * (PICKER_COLUMNS - 1)) / PICKER_COLUMNS).coerceAtLeast(0)
            val cellConstraints = Constraints(minWidth = cellWidth, maxWidth = cellWidth)
            val cells = measurables.map { measurable -> (measurable.parentData as PickerSlot) to measurable.measure(cellConstraints) }
            val rowHeight = cells.filter { (slot, _) -> !slot.leaving }.maxOfOrNull { (_, placeable) -> placeable.height } ?: 0
            val animatedRows = rows
            val height = if (rowHeight == 0) 0 else (animatedRows * rowHeight + (animatedRows - 1).coerceAtLeast(0f) * rowGapPx).roundToInt()
            layout(constraints.maxWidth, height) {
                cells.forEach { (slot, placeable) ->
                    val column = slot.index % PICKER_COLUMNS
                    val row = slot.index / PICKER_COLUMNS
                    placeable.place(column * (cellWidth + gapPx), row * (rowHeight + rowGapPx), if (slot.leaving) -1f else 0f)
                }
            }
        }
    }
}

private const val PICKER_COLUMNS = 4
private const val ALL_TILE_KEY = "__all__"
private const val TILE_MOVE_MILLIS = 300
private const val TILE_APPEAR_MILLIS = 200
private const val TILE_DISAPPEAR_MILLIS = 150
private const val TOUCH_HOLD_MILLIS = 700L

private data class LeavingTile(val item: CategoryPickerItem, val index: Int)

/** Tiles that were in the previous grid and are not in the new one stay in [leaving] until they have faded out. */
private class LeavingTracker {
    private var previous by mutableStateOf<List<CategoryPickerItem>>(emptyList())
    val leaving = mutableStateMapOf<String, LeavingTile>()

    fun update(shown: List<CategoryPickerItem>) {
        val keys = shown.mapTo(HashSet()) { it.key }
        leaving.keys.retainAll { it !in keys }
        previous.forEachIndexed { index, old -> if (old.key !in keys && old.key !in leaving) leaving[old.key] = LeavingTile(old, index) }
        previous = shown
    }
}

private data class PickerSlot(val index: Int, val leaving: Boolean) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = this@PickerSlot
}

/** One tile of [CategoryPicker]: glides to its place, fades in when new and fades out (then [onGone]) when [visible] is false. */
@Composable
private fun PickerTile(
    scope: LookaheadScope,
    slot: PickerSlot,
    visible: Boolean,
    animateIn: Boolean,
    onGone: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val alpha = remember { Animatable(if (animateIn) 0f else 1f) }
    LaunchedEffect(visible) {
        alpha.animateTo(if (visible) 1f else 0f, tween(if (visible) TILE_APPEAR_MILLIS else TILE_DISAPPEAR_MILLIS))
        if (!visible) onGone()
    }
    content(
        Modifier
            .then(slot)
            .animateBounds(scope, boundsTransform = { _, _ -> tween(TILE_MOVE_MILLIS, easing = FastOutSlowInEasing) })
            .graphicsLayer { this.alpha = alpha.value },
    )
}

@Composable
private fun CategoryButton(
    name: String,
    icon: String,
    color: CategoryColor,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ring = colors.primary
        CategoryAvatar(
            icon,
            color,
            size = 48.dp,
            modifier = (
                if (selected) {
                    Modifier.drawBehind {
                        drawCircle(ring, radius = size.minDimension / 2 + 3.dp.toPx(), center = Offset(size.width / 2, size.height / 2), style = Stroke(2.dp.toPx()))
                    }
                } else {
                    Modifier
                }
                ).clip(MtShapes.full).indication(interaction, ripple()),
        )
        CategoryLabel(name, selected)
    }
}

@Composable
private fun MoreCategoryButton(label: String, onClick: () -> Unit, modifier: Modifier) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(48.dp).clip(MtShapes.full).indication(interaction, ripple()).dashedBorder(1.5.dp, colors.outline, MtShapes.full), contentAlignment = Alignment.Center) {
            MtIcon("more_horiz", tint = colors.onSurfaceVariant)
        }
        CategoryLabel(label, selected = false)
    }
}

@Composable
private fun CategoryLabel(text: String, selected: Boolean) {
    Text(
        text,
        style = MonetaTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
        color = if (selected) MonetaTheme.colors.onSurface else MonetaTheme.colors.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private val LocalInFieldGroup = staticCompositionLocalOf { false }

/**
 * Card holding the quick-entry fields without separators: payee → tags → comment. Inside it the fields are
 * 40 high; outside a group a field is 44 high with an `outline-variant` line.
 */
@Composable
fun FieldGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .background(MonetaTheme.colors.surfaceContainerLow)
            .padding(horizontal = Spacing.space3, vertical = 2.dp),
    ) {
        CompositionLocalProvider(LocalInFieldGroup provides true) { content() }
    }
}

/** Field-link: payee row — opens its own picker screen. [hint] tells where the value came from («из последних»). */
@Composable
fun LinkField(
    icon: String,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    hint: String? = null,
    trailingIcon: String = "chevron_right",
) {
    val colors = MonetaTheme.colors
    FieldRow(icon, modifier.clickable(role = Role.Button, onClick = onClick), focused = false) {
        Text(
            text.ifEmpty { placeholder },
            style = FieldTextStyle(),
            color = if (text.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (hint != null) Text(hint, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
        MtIcon(trailingIcon, size = 18.dp, tint = colors.onSurfaceVariant)
    }
}

/** Tags row: chosen tags and the dashed «+ метка»; tapping the row opens the tag picker. */
@Composable
fun TagsField(
    tags: List<TagLabel>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String = "sell",
    addLabel: String = "метка",
) {
    FieldRow(icon, modifier.clickable(role = Role.Button, onClick = onClick), focused = false) {
        Row(Modifier.weight(1f).clip(MtShapes.xs), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            tags.forEach { MtTagChip(it.name, it.color) }
            MtAddChip(addLabel, onClick)
        }
    }
}

/** Plain one-line text field (comment). [isError] paints the underline `error`. */
@Composable
fun TextInputField(
    icon: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    isError: Boolean = false,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    /** For a value that comes back from a model later than the next letter; the model must take any text as it is. */
    keepsTyped: Boolean = false,
) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val typing = if (keepsTyped) rememberTypedText(value) else null
    val shown = typing?.shown ?: value
    FieldRow(icon, modifier, focused, isError) {
        Box(Modifier.weight(1f)) {
            if (shown.isEmpty()) Text(placeholder, style = FieldTextStyle(), color = colors.onSurfaceVariant, maxLines = 1)
            BasicTextField(
                value = shown,
                onValueChange = { text ->
                    typing?.type(text)
                    onValueChange(text)
                },
                singleLine = true,
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                textStyle = FieldTextStyle().copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                interactionSource = interaction,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
    }
}

@Composable
private fun FieldTextStyle() = MonetaTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp)

@Composable
private fun FieldRow(
    icon: String,
    modifier: Modifier,
    focused: Boolean,
    isError: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MonetaTheme.colors
    val inGroup = LocalInFieldGroup.current
    val lineColor = when {
        isError -> colors.error
        focused -> colors.primary
        inGroup -> Color.Transparent
        else -> colors.outlineVariant
    }
    val lineWidth = if (focused) 2.dp else 1.dp
    Row(
        modifier
            .fillMaxWidth()
            .height(if (inGroup) 40.dp else 44.dp)
            .drawBehind {
                val stroke = lineWidth.toPx()
                drawRect(lineColor, topLeft = Offset(0f, size.height - stroke), size = Size(size.width, stroke))
            }
            .padding(horizontal = if (inGroup) 0.dp else Spacing.space1),
        horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(icon, size = 20.dp, tint = colors.onSurfaceVariant)
        content()
    }
}
