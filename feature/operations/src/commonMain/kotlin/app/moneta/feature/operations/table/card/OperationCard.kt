package app.moneta.feature.operations.table.card

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.AmountKind
import app.moneta.core.designsystem.component.CategoryAvatar
import app.moneta.core.designsystem.component.FabMenuItem
import app.moneta.core.designsystem.component.LocalWindowLayout
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.MtMoreButton
import app.moneta.core.designsystem.component.OperationAvatar
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.component.TagLabel
import app.moneta.core.designsystem.component.WideIconButton
import app.moneta.core.designsystem.component.WideSize
import app.moneta.core.designsystem.component.denseHeight
import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.content.OperationRowContent
import app.moneta.core.designsystem.content.OperationRowUi
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.categoryId
import app.moneta.feature.operations.table.ASSISTANT_TAG
import app.moneta.feature.operations.table.TableBase
import app.moneta.feature.operations.table.TableHost
import app.moneta.feature.operations.table.TableMenu
import app.moneta.feature.operations.table.hasCategory
import app.moneta.feature.operations.table.mainText
import app.moneta.feature.operations.uncategorized.TODO_BADGE
import app.moneta.feature.operations.table.logic.EditAccess
import app.moneta.feature.operations.table.logic.EditField
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.TableRow
import kotlinx.coroutines.delay
import kotlinx.datetime.yearMonth

/** A saved operation: its fields are changed where they stand, what they cannot do is in the form. */
@Composable
internal fun OperationCard(id: OperationId, host: TableHost, base: TableBase) {
    val row = base.row(id)
    val operation = row?.operation
    if (operation == null) {
        // A new operation comes to the table a moment after it is written: only the database knows that one is gone.
        LaunchedEffect(base) { if (!host.model.exists(id)) host.dismissCard() }
        return
    }
    val colors = MonetaTheme.colors
    val extended = MonetaTheme.extendedColors
    val ui = remember(row, base.refs) { OperationCardMapper.map(row, operation, base.refs) }
    var fresh by remember { mutableStateOf(host.postedCard == row.key) }
    LaunchedEffect(Unit) {
        delay(FRESH_MILLIS)
        fresh = false
    }
    Column(Modifier.fillMaxSize().then(if (fresh) Modifier.noClicks() else Modifier)) {
        MtCardHeader(row.title, host.card::close) {
            WideIconButton("delete", "Удалить операцию", { host.delete(id) })
            MtMoreButton(listOf(FabMenuItem("Открыть форму", "edit_note") { host.openForm(id) }))
        }
        CardBody {
            CardAmount(
                row.amountText,
                when {
                    row.planned -> extended.planned
                    row.amountKind == AmountKind.Income -> extended.amountIncome
                    else -> colors.onSurface
                },
                ui.amountNote,
            )
            Fields(row, operation, ui, host, base)
            if (operation.reconciled) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    MtIcon("check_circle", size = 16.dp, tint = extended.amountIncome)
                    CardText("Сверена с выпиской", color = colors.onSurfaceVariant)
                }
            }
            EnvelopeBox(operation, ui, host)
            Others(operation, host, base)
        }
    }
}

/** The card has taken the place of the occurrence: the second click on «Провести» must not land on a button of this one. */
private fun Modifier.noClicks(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

private const val FRESH_MILLIS = 300L

@Composable
private fun Fields(row: TableRow, operation: Operation, ui: OperationCardUi, host: TableHost, base: TableBase) {
    val colors = MonetaTheme.colors
    val today = base.refs.today
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CardField("Дата") {
            Field(row, EditField.Date, host, onChange = { picking = true }) { CardText(RuDates.dayWithWeekday(row.date)) }
        }
        CardField("Категория") { CategoryField(row, host) }
        CardField("Счёт") {
            var anchor by remember { mutableStateOf(Rect.Zero) }
            Field(
                row, EditField.Account, host, { host.menu = TableMenu.Account(row.key, anchor) }, Modifier.menuAnchor { anchor = it },
            ) { CardText(row.accountName) }
        }
        if (ui.toAccount != null) {
            CardField("Куда") { Field(row, EditField.Account, host, onChange = {}) { CardText(ui.toAccount) } }
        }
        CardField("Комментарий") { CommentField(operation.id, row.comment, host, asked = host.commentAsked == row.key) }
        CardField("Метки") {
            var anchor by remember { mutableStateOf(Rect.Zero) }
            CardValue(boxed = true, { host.menu = TableMenu.Tags(row.key, anchor) }, Modifier.menuAnchor { anchor = it }) {
                if (row.tags.isEmpty()) CardText("Добавить", color = colors.onSurfaceVariant) else Tags(row.tags)
            }
        }
    }
    Text(withCurrencyGlyphs(ui.recorded), style = MonetaTheme.roles.small, color = colors.onSurfaceVariant)
    if (picking) {
        RuDatePickerDialog(
            initial = row.date,
            onPick = { host.edits.apply(operation.id, FieldEdit.SetDate(it)) },
            onDismiss = { picking = false },
            maxDate = today,
        )
    }
}

/** A box when the field changes here, a text that opens the form when only the form changes it. */
@Composable
private fun Field(
    row: TableRow,
    field: EditField,
    host: TableHost,
    onChange: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val id = row.operation?.id
    when (host.access(row, field)) {
        EditAccess.Allowed -> CardValue(boxed = true, onChange, modifier) { content() }
        is EditAccess.InForm -> CardValue(boxed = false, onClick = { if (id != null) host.openForm(id) }, modifier) { content() }
        is EditAccess.None -> CardValue(boxed = false, onClick = null, modifier) { content() }
    }
}

@Composable
private fun CategoryField(row: TableRow, host: TableHost) {
    val colors = MonetaTheme.colors
    val warn = MonetaTheme.extendedColors.budgetWarn
    DisposableEffect(host) { onDispose { host.cardCategory = null } }
    Field(
        row, EditField.Category, host, { host.openCategory(row, host.cardCategory ?: Rect.Zero) }, Modifier.menuAnchor { host.cardCategory = it },
    ) {
        val visual = row.visual
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                row.uncategorized -> {
                    MtIcon("help", size = 18.dp, tint = warn)
                    CardText("Разнести", color = warn)
                }
                row.hasCategory && visual is OperationAvatar.Category -> {
                    CategoryAvatar(visual.icon, visual.color, size = 20.dp, iconSize = 13.dp)
                    CardText(row.category)
                }
                else -> {
                    MtIcon(visual.iconName, size = 18.dp, tint = colors.onSurfaceVariant)
                    CardText(row.category, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tags(tags: List<TagLabel>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tags.forEach { tag ->
            val color = MonetaTheme.extendedColors.tag(tag.color)
            Row(
                Modifier.border(1.dp, color, MtShapes.xs).padding(horizontal = 5.dp, vertical = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (tag.name == ASSISTANT_TAG) MtIcon("smart_toy", size = 13.dp, tint = color)
                Text(tag.name, style = MonetaTheme.typography.bodySmall, color = color, maxLines = 1)
            }
        }
    }
}

@Composable
private fun EnvelopeBox(operation: Operation, ui: OperationCardUi, host: TableHost) {
    val title = ui.envelopeTitle ?: return
    val category = operation.details.categoryId() ?: return
    val month = operation.date.yearMonth
    val envelopes by remember(host, month) { host.model.envelopes(month) }.collectAsState(emptyMap())
    val envelope = envelopes[category]?.let(OperationCardMapper::envelope) ?: return
    val colors = MonetaTheme.colors
    CardBox {
        CardText(title)
        CardText(envelope.spent, color = colors.onSurfaceVariant, maxLines = 2)
        Text(
            withCurrencyGlyphs(envelope.left),
            style = cardTextStyle().copy(fontWeight = FontWeight.SemiBold),
            color = if (envelope.overspent) colors.error else colors.onSurface,
        )
    }
}

@Composable
private fun Others(operation: Operation, host: TableHost, base: TableBase) {
    val limit = if (LocalWindowLayout.current.size == WideSize.ExtraLarge) 8 else 4
    val others = remember(base, operation, limit) { OperationCardMapper.others(operation, base, limit) }
    if (others.isEmpty()) return
    Column {
        CardCaption("Ещё у этого получателя")
        others.forEach { other ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(MtShapes.sm)
                    .clickable(role = Role.Button) { host.card.show(other.key) }
                    .heightIn(min = denseHeight(36.dp))
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                OperationRowContent(
                    OperationRowUi(
                        title = other.category,
                        subtitle = other.dateText,
                        avatar = other.visual,
                        amount = other.amount,
                        amountKind = other.amountKind,
                        mark = other.mark,
                        second = other.mainText(base),
                        tags = other.tags,
                        todo = TODO_BADGE.takeIf { other.uncategorized },
                    ),
                    stacked = false,
                )
            }
        }
    }
}
