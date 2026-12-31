package app.moneta.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/** Where the label of a form field stands: [Start] — in a column at its left, as on a wide window. */
enum class MtFormLabels { Above, Start }

/** [MtCardForm] reads it too: with [MtFormLabels.Start] its buttons stand at the right. */
val LocalFormLabels = staticCompositionLocalOf { MtFormLabels.Above }

private val LabelColumn = 96.dp
private val FieldHeight = 32.dp

/** By then a caller that keeps its state in a flow has answered, or does not want the text. */
private const val ANSWER_MILLIS = 500L

private val FieldShape = RoundedCornerShape(6.dp)
private val Years = 1900..2100
private val ShortDate = Regex("""(\d{1,2})\.(\d{1,2})(?:\.(\d{2}|\d{4}))?""")

/**
 * «24.12», «24.12.27» or «24.12.2027»; `null` for anything else and for a day [allowed] rejects. Without a year it is
 * the allowed date nearest to [today], the later one of two equally near.
 */
fun parseShortDate(text: String, today: LocalDate, allowed: (LocalDate) -> Boolean = { true }): LocalDate? {
    val (day, month, year) = ShortDate.matchEntire(text.trim())?.destructured ?: return null
    val years = when (year.length) {
        0 -> Years
        2 -> (2000 + year.toInt()).let { it..it }
        else -> year.toInt().let { if (it in Years) it..it else return null }
    }
    return years.mapNotNull { dateOrNull(it, month.toInt(), day.toInt()) }
        .filter(allowed)
        .minWithOrNull(compareBy<LocalDate> { abs(today.daysUntil(it)) }.thenByDescending { it })
}

private fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? =
    try {
        LocalDate(year, month, day)
    } catch (_: IllegalArgumentException) {
        null
    }

/** «24.12.2027»: what [MtDateFormField] holds for a saved date. */
fun formatShortDate(date: LocalDate): String =
    "${date.day.toString().padStart(2, '0')}.${(date.month.ordinal + 1).toString().padStart(2, '0')}.${date.year}"

/**
 * A text or number field of a form: [label] above, [error] or [hint] below, [trailing] at the right of the label. The
 * text is given out as typed. For `Modifier.formField` pass it as [modifier].
 */
@Composable
fun MtTextFormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    error: String? = null,
    hint: String? = null,
    trailing: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
) {
    FormField(label, modifier, error, hint, trailing) {
        InputBox(label, value, onValueChange, placeholder, error, keyboardType, enabled)
    }
}

/** A button with the chosen [value] (or [placeholder]) that opens [MtAnchoredMenu] of [entries]. */
@Composable
fun MtMenuFormField(
    label: String,
    value: String,
    entries: List<MtMenuEntry>,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    searchHint: String? = null,
    error: String? = null,
    hint: String? = null,
    enabled: Boolean = true,
    /** The [hint] tells of a trouble, though nothing in the field is wrong: a balance below zero. */
    hintAlarm: Boolean = false,
    /** Before the value, in a circle of [signColor]: the category of the field. */
    sign: String? = null,
    signColor: Color = Color.Unspecified,
) {
    var open by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var focused by remember { mutableStateOf(false) }
    val show = {
        mtLayerOpening()
        open = true
    }
    val colors = MonetaTheme.colors
    FormField(label, modifier, error, hint, hintAlarm = hintAlarm) {
        Row(
            Modifier
                .fieldBox(focused, error != null)
                .onGloballyPositioned { anchor = it.boundsInWindow() }
                .onFocusChanged { focused = it.isFocused }
                .mtFormButton(show)
                .clickable(enabled = enabled, role = Role.DropdownList, onClick = show)
                .semantics {
                    contentDescription = label
                    if (error != null) error(error)
                }
                .padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val empty = value.isEmpty()
            if (sign != null) {
                MenuSign(sign, signColor)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                withCurrencyGlyphs(if (empty) placeholder else value),
                Modifier.weight(1f),
                style = MonetaTheme.typography.bodyMedium,
                color = if (empty || !enabled) colors.onSurfaceVariant else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MtIcon("arrow_drop_down", size = 18.dp, tint = colors.onSurfaceVariant)
        }
    }
    if (open) {
        val width = with(LocalDensity.current) { anchor.width.toDp() }
        MtAnchoredMenu(anchor, entries, { open = false }, searchHint, maxOf(width, 240.dp))
    }
}

/** A field whose value is chosen elsewhere — on a page or in a dialog that [onClick] opens. */
@Composable
fun MtLinkFormField(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    content: @Composable RowScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    FormField(label, modifier, error = null, hint) {
        Row(
            Modifier
                .fieldBox(focused, isError = false)
                .onFocusChanged { focused = it.isFocused }
                .mtFormButton(onClick)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** One choice of a few, as chips. [enabled] switches single options off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MtChipsFormField(
    label: String,
    options: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    optionText: (T) -> String,
    modifier: Modifier = Modifier,
    error: String? = null,
    hint: String? = null,
    enabled: (T) -> Boolean = { true },
) {
    FormField(label, modifier, error, hint) {
        FlowRow(
            Modifier.selectableGroup().semantics {
                contentDescription = label
                if (error != null) error(error)
            },
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            options.forEach { option ->
                FormChip(optionText(option), option == selected, enabled(option)) { onSelect(option) }
            }
        }
    }
}

/** Any number of a few, as chips: every chip switches on its own. [enabled] switches single options off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> MtMultiChipsFormField(
    label: String,
    options: List<T>,
    selected: Set<T>,
    onToggle: (T) -> Unit,
    optionText: (T) -> String,
    modifier: Modifier = Modifier,
    error: String? = null,
    hint: String? = null,
    enabled: (T) -> Boolean = { true },
) {
    FormField(label, modifier, error, hint) {
        FlowRow(
            Modifier.semantics {
                contentDescription = label
                if (error != null) error(error)
            },
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            options.forEach { option ->
                FormChip(optionText(option), option in selected, enabled(option), Role.Checkbox) { onToggle(option) }
            }
        }
    }
}

@Composable
private fun FormChip(text: String, selected: Boolean, enabled: Boolean, role: Role = Role.RadioButton, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val content = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        selected -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    Box(
        Modifier
            .height(denseHeight(30.dp))
            .clip(MtShapes.sm)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .border(
                if (focused) 2.dp else 1.dp,
                when {
                    focused -> colors.primary
                    selected -> Color.Transparent
                    else -> colors.outlineVariant
                },
                MtShapes.sm,
            )
            .mtFormButton(onClick)
            .then(
                if (role == Role.Checkbox) {
                    Modifier.toggleable(selected, interaction, ripple(), enabled, role) { onClick() }
                } else {
                    Modifier.selectable(selected, interaction, ripple(), enabled, role, onClick)
                },
            )
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(withCurrencyGlyphs(text), style = MonetaTheme.typography.labelLarge.copy(fontSize = 13.sp), color = content, maxLines = 1)
    }
}

/** A switch with its [label] and [hint]; the whole row toggles. */
@Composable
fun MtSwitchFormField(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    enabled: Boolean = true,
) {
    val colors = MonetaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .clip(MtShapes.sm)
            .border(2.dp, if (focused) colors.primary else Color.Transparent, MtShapes.sm)
            .mtFormButton { onCheckedChange(!checked) }
            .toggleable(checked, interaction, ripple(), enabled, Role.Switch, onCheckedChange)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                withCurrencyGlyphs(label),
                style = MonetaTheme.typography.bodyMedium,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
            )
            if (hint != null) Note(hint, colors.onSurfaceVariant)
        }
        val track = if (checked) colors.primary else Color.Transparent
        Box(
            Modifier
                .size(40.dp, 24.dp)
                .background(track, CircleShape)
                .border(2.dp, if (checked) colors.primary else colors.outline, CircleShape),
            contentAlignment = Alignment.CenterStart,
        ) {
            val thumb = if (checked) 18.dp else 12.dp
            Box(
                Modifier
                    .offset(x = if (checked) 19.dp else 6.dp)
                    .size(thumb)
                    .background(if (checked) colors.onPrimary else colors.outline, CircleShape),
            )
        }
    }
}

/** Short fields side by side; give each `Modifier.weight(1f)`. */
@Composable
fun MtFormPair(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/** The heading of a section of a form. */
@Composable
fun MtFormHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        withCurrencyGlyphs(text),
        modifier.padding(top = 6.dp).semantics { heading() },
        style = MonetaTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        color = MonetaTheme.colors.onSurface,
    )
}

/**
 * A date typed as [parseShortDate] takes it or picked in the calendar; the recognised date is written out below.
 * The caller keeps [text] (for a saved date — [formatShortDate]) and gets with every change the date it means, or
 * `null`: an empty field and a text that is not a date are told apart by the text. The field's own complaint about such
 * a text shows once the field is left or the caller has an [error] of its own, and takes its place.
 * [clearLabel] adds a button that empties the field («Без срока»).
 */
@Composable
fun MtDateFormField(
    label: String,
    text: String,
    onValueChange: (text: String, date: LocalDate?) -> Unit,
    today: LocalDate,
    modifier: Modifier = Modifier,
    allowed: (LocalDate) -> Boolean = { true },
    placeholder: String = "дд.мм.гггг",
    error: String? = null,
    hint: String? = null,
    clearLabel: String? = null,
    enabled: Boolean = true,
) {
    var picking by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val date = parseShortDate(text, today, allowed)
    val unread = when {
        text.isBlank() || date != null -> null
        parseShortDate(text, today) != null -> "Эта дата не подходит"
        else -> "Не похоже на дату, например 24.12"
    }
    val shownError = unread?.takeIf { !focused || error != null } ?: error
    // Past the field a text would look to it like a late answer to what was typed.
    val put = remember { arrayOf<(String) -> Unit>({}) }
    fun give(next: String) = onValueChange(next, parseShortDate(next, today, allowed))

    val written = date?.let { RuDates.dayMonthYear(it) }
    FormField(label, modifier.onFocusChanged { focused = it.hasFocus }, shownError, hint, below = written) {
        InputBox(label, text, { give(it) }, placeholder, shownError, KeyboardType.Text, enabled) { change ->
            put[0] = change
            if (clearLabel != null && text.isNotEmpty() && enabled) FieldButton("close", clearLabel) { change("") }
            if (enabled) FieldButton("calendar_today", "$label: календарь") {
                mtLayerOpening()
                picking = true
            }
        }
    }
    if (picking) {
        RuDatePickerDialog(
            initial = (date ?: today).takeIf { it.year in Years } ?: today,
            onPick = { put[0](formatShortDate(it)) },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun FormField(
    label: String,
    modifier: Modifier,
    error: String?,
    hint: String?,
    trailing: String? = null,
    below: String? = null,
    hintAlarm: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = MonetaTheme.colors
    val under = @Composable {
        if (below != null) Note(below, colors.onSurface)
        if (error != null) Note(error, colors.error, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (hint != null) Note(hint, if (hintAlarm) colors.error else colors.onSurfaceVariant)
    }
    if (LocalFormLabels.current == MtFormLabels.Start) {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // In the middle of the field, whatever stands under it.
            Box(Modifier.width(LabelColumn).heightIn(min = denseHeight(FieldHeight)), contentAlignment = Alignment.CenterStart) {
                Note(label, colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { content() }
                    if (trailing != null) Note(trailing, colors.onSurfaceVariant)
                }
                under()
            }
        }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Note(label, colors.onSurfaceVariant) }
            if (trailing != null) Note(trailing, colors.onSurfaceVariant)
        }
        content()
        under()
    }
}

@Composable
private fun Note(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        withCurrencyGlyphs(text),
        modifier,
        style = MonetaTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
        color = color,
    )
}

@Composable
private fun Modifier.fieldBox(focused: Boolean, isError: Boolean, height: Dp = denseHeight(FieldHeight)): Modifier {
    val colors = MonetaTheme.colors
    val line = when {
        isError -> colors.error
        focused -> colors.primary
        else -> colors.outlineVariant
    }
    return fillMaxWidth()
        .height(height)
        .clip(FieldShape)
        .background(colors.surfaceContainerLowest)
        .border(if (focused || isError) 2.dp else 1.dp, line, FieldShape)
}

@Composable
private fun InputBox(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    error: String?,
    keyboardType: KeyboardType,
    enabled: Boolean,
    buttons: @Composable RowScope.(change: (String) -> Unit) -> Unit = {},
) {
    val colors = MonetaTheme.colors
    var focused by remember { mutableStateOf(false) }
    val text = remember { FieldText(value) }
    val touch = LocalTouchInput.current
    val form = LocalFormKeys.current
    val tell by rememberUpdatedState(onValueChange)
    val keys = remember(form) { form?.let { FormTextKeys(it, text) { next -> tell(next) } } }
    text.turn
    val shown = text.shown(value)
    text.drawn = shown.text
    SideEffect { text.compose(shown) }
    if (form != null) {
        DisposableEffect(form) {
            form.add(text)
            onDispose { form.remove(text) }
        }
    }
    val changes = text.changes
    LaunchedEffect(value, changes) {
        delay(ANSWER_MILLIS)
        // The answer comes with a frame, and the frames may be slower than that.
        repeat(2) { withFrameNanos {} }
        if (text.changes != changes) return@LaunchedEffect
        text.settle(value)
        form?.settled(text)
    }
    val style = MonetaTheme.typography.bodyMedium
    Row(Modifier.fieldBox(focused, error != null), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = shown,
            onValueChange = { next ->
                val owner = keys?.owner?.takeIf { capturesPageKeys && !touch }
                when {
                    // In a browser the input of a field left with a key goes on for a frame, and repeats the keys taken.
                    owner != null && next.text != text.composed.text && (!focused || !owner.isWaiting) -> text.turn++
                    owner != null -> keys.change(changeOf(text.held, text.composed, next))
                    keys != null -> keys.change(next)
                    text.change(next) -> onValueChange(next.text)
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(text.measured)
                .then(if (form != null && keys != null) Modifier.ownsKeys(form, keys.owner) { focused = it } else Modifier.onFocusChanged { focused = it.isFocused })
                .semantics {
                    contentDescription = label
                    if (error != null) error(error)
                },
            enabled = enabled,
            singleLine = true,
            textStyle = style.copy(color = if (enabled) colors.onSurface else colors.onSurfaceVariant),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            onTextLayout = { text.laidOut = it.layoutInput.text.text },
            cursorBrush = SolidColor(colors.primary),
            decorationBox = { field ->
                Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (shown.text.isEmpty()) {
                        Text(withCurrencyGlyphs(placeholder), style = style, color = colors.onSurfaceVariant, maxLines = 1)
                    }
                    field()
                }
            },
        )
        buttons { next -> if (text.change(TextFieldValue(next, TextRange(next.length)))) onValueChange(next) }
    }
}

@Composable
private fun FieldButton(icon: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.width(24.dp).fillMaxHeight().mtFormButton(onClick).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MtIcon(icon, contentDescription = description, size = 16.dp, tint = MonetaTheme.colors.onSurfaceVariant)
    }
}
