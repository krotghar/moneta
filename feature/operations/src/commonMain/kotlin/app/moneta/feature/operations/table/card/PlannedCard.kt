package app.moneta.feature.operations.table.card

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.isOneTime
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.table.TableBase
import app.moneta.feature.operations.table.TableHost
import app.moneta.feature.operations.table.plannedNote

/** An occurrence of a rule that waits: posted, skipped or opened in the form. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlannedCard(key: OccurrenceKey, host: TableHost, base: TableBase, onRule: () -> Unit) {
    val text = remember(key) { FeedDetail.Planned(key).encode() }
    val occurrence = base.expected.firstOrNull { it.key == key }
    val row = base.row(text)
    val refs = base.refs
    val sheet = occurrence?.let { PlannedOccurrenceUi.sheet(it, PlannedLookup(refs.names.accounts, refs.names.categories, refs.names.payees)) }
    // Posted or skipped, here or elsewhere. While it is being posted here, the card of the operation comes instead.
    val gone = sheet == null && text !in host.posting
    LaunchedEffect(gone) { if (gone) host.card.replace(null) }
    if (occurrence == null || sheet == null || row == null) return
    val colors = MonetaTheme.colors
    var anchor by remember { mutableStateOf(Rect.Zero) }
    Column(Modifier.fillMaxSize()) {
        MtCardHeader(row.title, host.card::close, subtitle = row.plannedNote(refs.today))
        CardBody {
            CardAmount(row.amountText, MonetaTheme.extendedColors.planned, note = null)
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WideButton(
                        "Провести", { host.post(occurrence, anchor) }, Modifier.menuAnchor { anchor = it }, WideButtonStyle.Planned, icon = "check",
                    )
                    WideButton("Пропустить", { host.skip(occurrence) }, style = WideButtonStyle.Outlined)
                }
                // A one-time payment is moved to another day by the same form, a repeating one only posted with changes.
                val oneTime = occurrence.rule.isOneTime
                WideButton(
                    if (oneTime) "Изменить" else "Изменить и провести",
                    { host.openPostForm(occurrence, editPlanned = oneTime) },
                    Modifier.offset(x = (-14).dp),
                    WideButtonStyle.Text,
                    icon = "edit",
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                sheet.lines.forEach { line -> PlainField(line.label, line.value) }
                PlainField("Категория", row.category)
                if (row.comment.isNotEmpty()) PlainField("Комментарий", row.comment)
                if (sheet.ruleText != null) {
                    CardField("Правило") { CardValue(boxed = true, onRule) { CardText(sheet.ruleText.orEmpty(), maxLines = 3) } }
                }
            }
            CardText(sheet.hint, color = colors.onSurfaceVariant, maxLines = Int.MAX_VALUE)
        }
    }
}

@Composable
private fun PlainField(label: String, value: String) {
    CardField(label) { CardValue(boxed = false, onClick = null) { CardText(value, maxLines = 2) } }
}
