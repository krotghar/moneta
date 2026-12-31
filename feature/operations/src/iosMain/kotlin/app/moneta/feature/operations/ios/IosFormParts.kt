package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import app.moneta.core.designsystem.component.CategoryPickerItem
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.IconFieldRow
import app.moneta.core.designsystem.ios.IconRow
import app.moneta.core.designsystem.ios.IosAvatar
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ScrollLink
import app.moneta.core.designsystem.ios.SwitchRow
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.ios.tabular
import app.moneta.core.designsystem.theme.CATEGORY_CIRCLE_ALPHA
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.operations.entry.AccountChipUi
import app.moneta.feature.operations.entry.AmountFieldUi
import app.moneta.feature.operations.entry.BalanceUi
import app.moneta.feature.operations.entry.EntryUiMapper
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The steps of the sheet that open natively on top of the form. */
internal enum class EntryStep { Date, Categories, Payee, Tags, NewPerson }

/** `null` while no account is chosen: the field has no currency then. */
internal val AmountFieldUi.code: CurrencyCode? get() = currency.substringAfterLast(' ').takeIf { it.length == 3 }?.let(::CurrencyCode)

/** Between the parts of a form. */
internal val FormGap = 8.dp

/** A form with no keypad under it: its parts stand wider apart. */
internal val LocalRoomy = compositionLocalOf { false }

internal val formGap: Dp
    @Composable get() = if (LocalRoomy.current) 12.dp else FormGap

/** A chip is 36 high, its touch — 44: this much of the gap on each side belongs to it. */
internal val ChipRoom = 4.dp

/** The name of a row of chips or of the categories; [balance] — of the account chosen in it, as it will be. */
@Composable
internal fun Caption(text: String, balance: BalanceUi? = null, bottom: Dp = 0.dp) {
    val type = IosTheme.type.subheadline
    val colors = IosTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = ChipRoom, bottom = bottom), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IosText(text, type, colors.secondary, Modifier.weight(1f))
        if (balance != null) {
            FittedText(balance.text, type.tabular(), if (balance.negative) colors.red else colors.secondary, Modifier.clearAndSetSemantics { contentDescription = spokenAmount(balance.text) })
        }
    }
}

@Composable
internal fun blinking(on: Boolean, value: String): Boolean {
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
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = IosMetrics.Margin).padding(bottom = formGap - ChipRoom),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    content = content,
)

@Composable
internal fun Accounts(accounts: List<AccountChipUi>, onSelect: (AccountId) -> Unit, onMore: (() -> Unit)? = null) {
    ChipRow {
        accounts.forEach { account -> Chip(account.name, account.icon, account.selected) { onSelect(account.id) } }
        if (onMore != null) Chip("Ещё", "add", selected = false, onMore)
    }
}

@Composable
internal fun Chip(name: String, symbol: String, selected: Boolean, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val height = if (IosTheme.type.large) 44.dp else 36.dp
    Box(
        Modifier
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .heightIn(min = 44.dp)
            .clearAndSetSemantics {
                contentDescription = name
                role = Role.Button
                this.selected = selected
                onClick { onClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.clip(CircleShape).background(if (selected) colors.tint else colors.cell).heightIn(min = height).padding(horizontal = 13.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MtIcon(symbol, size = 18.dp, tint = if (selected) colors.onTint else colors.secondary)
            IosText(name, IosTheme.type.subheadline, if (selected) colors.onTint else colors.label, maxLines = 1)
        }
    }
}

@Composable
internal fun Tiles(
    items: List<CategoryPickerItem>,
    selectedKey: String?,
    onPick: (CategoryId?) -> Unit,
    edges: TileEdges? = null,
    onAll: () -> Unit,
) {
    if (IosTheme.type.huge) return TileRows(items, selectedKey, onPick, onAll)
    val columns = if (IosTheme.type.large) 3 else 4
    val shown: List<CategoryPickerItem?> = items + null
    val density = LocalDensity.current.density
    Column(
        Modifier.onGloballyPositioned { edges?.top = it.positionInParent().y / density }.padding(horizontal = IosMetrics.Margin),
        verticalArrangement = Arrangement.spacedBy(if (LocalRoomy.current) 8.dp else 2.dp),
    ) {
        shown.chunked(columns).forEachIndexed { index, line ->
            DisposableEffect(edges, index) { onDispose { edges?.rows?.remove(index) } }
            val place = Modifier.onGloballyPositioned {
                val top = it.positionInParent().y / density
                edges?.rows?.set(index, top..top + it.size.height / density)
            }
            Row(place, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                line.forEach { item ->
                    if (item == null) {
                        Tile(Modifier.weight(1f), "Все", "more_horiz", null, selected = false, onAll)
                    } else {
                        Tile(Modifier.weight(1f), item.name, item.icon, item, item.key == selectedKey) {
                            onPick(if (item.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(item.key)))
                        }
                    }
                }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The name is one line, a long one is cut; larger text gets two lines. */
@Composable
private fun Tile(modifier: Modifier, name: String, symbol: String, item: CategoryPickerItem?, selected: Boolean, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val color = colors.category(item?.color ?: CategoryColor.Graphite)
    Column(
        modifier
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(vertical = 2.dp)
            .clearAndSetSemantics {
                contentDescription = name
                role = Role.Button
                this.selected = selected
                onClick { onClick(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val tint = colors.tint
        // The ring lies in the room around the sign: it takes no height of its own.
        val ring = if (!selected) Modifier else Modifier.drawBehind { drawCircle(tint, size.minDimension / 2 + 2.75.dp.toPx(), style = Stroke(2.5.dp.toPx())) }
        Box(ring) { IosAvatar(symbol, color, 40.dp) }
        IosText(
            name,
            IosTheme.type.footnote.copy(textAlign = TextAlign.Center, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            colors.label,
            maxLines = if (IosTheme.type.large) 2 else 1,
        )
    }
}

/** At the accessibility sizes the tiles are rows. */
@Composable
private fun TileRows(items: List<CategoryPickerItem>, selectedKey: String?, onPick: (CategoryId?) -> Unit, onAll: () -> Unit) {
    items.forEachIndexed { index, item ->
        val on = item.key == selectedKey
        val pick = { onPick(if (item.key == EntryUiMapper.NO_CATEGORY_KEY) null else CategoryId(Uuid.parse(item.key))) }
        GroupCell(RowPlace(first = index == 0, last = false)) {
            PressableRow(pick, Modifier.spokenRow(listOfNotNull(item.name, "выбрано".takeIf { on }).joinToString(", "), onClick = pick)) {
                IosText(item.name, IosTheme.type.body, IosTheme.colors.label, Modifier.weight(1f))
                MtIcon("check", size = 24.dp, tint = if (on) IosTheme.colors.tint else Color.Transparent)
            }
        }
    }
    GroupCell(RowPlace(first = items.isEmpty(), last = true)) {
        PressableRow(onAll, Modifier.spokenRow("Все", onClick = onAll)) {
            IosText("Все", IosTheme.type.body, IosTheme.colors.label, Modifier.weight(1f))
            MtIcon("chevron_right", size = 20.dp, tint = IosTheme.colors.tertiary)
        }
    }
}

/** [onDone] — the return key: a new operation is written with the key of the keypad, which comes back. */
internal class CommentField(val text: String, val onText: (String) -> Unit, val onFocus: (Boolean) -> Unit, val onDone: () -> Unit)

/** The card of the fields without lines between them, as on Android; [fields] — the rows over the comment. */
@Composable
internal fun Fields(link: ScrollLink, comment: CommentField, modifier: Modifier = Modifier, fields: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = IosMetrics.Margin).padding(top = 12.dp).then(modifier).clip(RoundedCornerShape(IosMetrics.Corner)).background(IosTheme.colors.cell)) {
        fields()
        IconFieldRow(
            "notes",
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

/** A row that opens a list: the value, or its name while there is none. */
@Composable
internal fun LinkField(symbol: String, title: String, value: String, hint: String? = null, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val spoken = listOf(title, value).filter { it.isNotEmpty() }.joinToString(", ")
    IconRow(symbol, Modifier.clickable(interactionSource = null, indication = null, onClick = onClick).spokenRow(spoken, onClick = onClick)) {
        IosText(value.ifEmpty { title }, IosTheme.type.body, if (value.isEmpty()) colors.secondary else colors.label, Modifier.weight(1f), maxLines = if (IosTheme.type.large) Int.MAX_VALUE else 1)
        if (hint != null && !IosTheme.type.large) IosText(hint, IosTheme.type.footnote, colors.secondary, maxLines = 1)
        MtIcon("chevron_right", size = 20.dp, tint = colors.tertiary)
    }
}

/** The chosen tags and «+ метка»; the whole row opens the list. */
@Composable
internal fun TagsField(tags: List<TagLabel>, onClick: () -> Unit) {
    val colors = IosTheme.colors
    val spoken = if (tags.isEmpty()) "Метки" else "Метки, ${tags.joinToString(", ") { it.name }}"
    IconRow("sell", Modifier.clickable(interactionSource = null, indication = null, onClick = onClick).spokenRow(spoken, onClick = onClick)) {
        Row(Modifier.weight(1f).clipToBounds(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            tags.forEach { tag ->
                val color = colors.category(CategoryColor.valueOf(tag.color.name))
                TagPill(color.copy(alpha = CATEGORY_CIRCLE_ALPHA)) { IosText("#${tag.name}", IosTheme.type.subheadline, color, maxLines = 1) }
            }
            TagPill(colors.fill) {
                MtIcon("add", size = 16.dp, tint = colors.secondary)
                IosText("метка", IosTheme.type.subheadline, colors.secondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun TagPill(color: Color, content: @Composable RowScope.() -> Unit) = Row(
    Modifier.clip(CircleShape).background(color).heightIn(min = 28.dp).padding(horizontal = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
    content = content,
)

/** The day has not come: the operation will wait. */
@Composable
internal fun FutureLine(day: String) {
    Row(
        Modifier.padding(horizontal = 20.dp).padding(top = FormGap),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(MtIcons.PLANNED, size = 18.dp, tint = IosTheme.colors.planned)
        IosText("$day: будет ждать «Провести»", IosTheme.type.subheadline, IosTheme.colors.planned)
    }
}

private const val ROW_HEIGHT = 44f
private const val MAX_SLACK = 43f

/**
 * How much to add above the card of the fields so that the edge of the keypad, [visibleBottom], does not fall across a row.
 * Inside a row of [tiles], which get [tilesShare] of what is added, it goes over the row, unless that takes more than
 * [MAX_SLACK]. Inside one of the [rows] of the card it falls between two of them; nothing when the first row is not whole
 * in sight or when all of them are.
 */
internal fun edgeSlack(
    fieldsTop: Float,
    rowHeight: Float,
    visibleBottom: Float,
    rows: Int,
    tiles: List<ClosedFloatingPointRange<Float>> = emptyList(),
    tilesShare: Float = 1f,
): Float {
    val cut = tiles.firstOrNull { visibleBottom > it.start && visibleBottom < it.endInclusive }
    if (cut != null) return ((visibleBottom - cut.start) / tilesShare).takeIf { it <= MAX_SLACK } ?: 0f
    val shown = visibleBottom - fieldsTop
    return if (shown < rowHeight || shown >= rowHeight * rows) 0f else shown % rowHeight
}

/** Where the rows of the category tiles stand in the form, in dp. */
internal class TileEdges {
    var top = 0f
    val rows = mutableMapOf<Int, ClosedFloatingPointRange<Float>>()
}

/** The place of the edge of the keypad in a form: [gap] goes into each of the four gaps above the card of the fields. */
internal class KeypadEdge(val gap: Dp, val fields: Modifier, val tiles: TileEdges)

/**
 * Settled once for a layout: for [form] and for the height the keypad leaves; typing does not move the form. While the
 * keypad is away the form stays as it was. [rows] — of the card of the fields; [gapsOverTiles] — how many of the four gaps
 * stand above the tiles.
 */
@Composable
internal fun rememberKeypadEdge(link: ScrollLink, form: Any, rows: Int, keypadVisible: Boolean, gapsOverTiles: Int = 3): KeypadEdge {
    val density = LocalDensity.current.density
    val large = IosTheme.type.large
    var slack by remember { mutableStateOf(0f) }
    var fieldsTop by remember { mutableStateOf(0f) }
    val tiles = remember { TileEdges() }
    val visibleBottom = link.screenHeight - link.bottomBar
    if (keypadVisible) {
        LaunchedEffect(form, rows, large, visibleBottom) {
            // Two frames: the form is laid out with what it has just got.
            repeat(2) { withFrameNanos { } }
            val share = gapsOverTiles.toFloat() / GAPS
            val shift = link.topBar + tiles.top - slack * share
            val tileRows = tiles.rows.values.map { it.start + shift..it.endInclusive + shift }
            slack = if (large) 0f else edgeSlack(link.topBar + fieldsTop - slack, ROW_HEIGHT, visibleBottom, rows, tileRows, share)
        }
    }
    val fields = Modifier.onGloballyPositioned { fieldsTop = it.positionInParent().y / density }
    return KeypadEdge((slack / GAPS).dp, fields, tiles)
}

private const val GAPS = 4

/** The last row of an edit. */
@Composable
internal fun DeleteRow(title: String = "Удалить", onDelete: () -> Unit) {
    Spacer(Modifier.size(16.dp))
    GroupCell(RowPlace.Single) { PressableRow(onDelete) { IosText(title, IosTheme.type.body, IosTheme.colors.red) } }
}

@Composable
internal fun Recorded(text: String) =
    IosText(text, IosTheme.type.subheadline, IosTheme.colors.secondary, Modifier.padding(start = 32.dp, end = 32.dp, top = 14.dp))

/** «Запомнить сумму» while the typed amount differs from the one of the rule. */
@Composable
internal fun RememberAmount(on: Boolean, onChange: (Boolean) -> Unit) =
    GroupCell(RowPlace.Single, Modifier.padding(top = ChipRoom, bottom = ChipRoom)) { SwitchRow("Запомнить сумму", on, onChange) }

@Composable
internal fun LinkRow(title: String, value: String, onClick: () -> Unit) = ValueRow(title, value, onClick)
