package app.moneta.feature.operations.table.card

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.MtCardHeader
import app.moneta.core.designsystem.component.WideButton
import app.moneta.core.designsystem.component.WideButtonStyle
import app.moneta.core.designsystem.component.menuAnchor
import app.moneta.core.designsystem.content.DueBadge
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.icon.MtIcons
import app.moneta.core.designsystem.mapping.PlannedLookup
import app.moneta.core.designsystem.mapping.PlannedOccurrenceUi
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.isOneTime
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.table.TableBase
import app.moneta.feature.operations.table.TableHost

/** An occurrence of a rule that waits: posted, skipped or opened in the form. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlannedCard(key: OccurrenceKey, host: TableHost, base: TableBase, onRule: () -> Unit) {
    val text = remember(key) { FeedDetail.Planned(key).encode() }
    val occurrence = base.expected.firstOrNull { it.key == key }
    val row = base.row(text)
    val refs = base.refs
    val sheet = occurrence?.let {
        PlannedOccurrenceUi.sheet(it, refs.today, PlannedLookup(refs.names.accounts, refs.names.categories, refs.names.payees))
    }
    // Posted or skipped, here or elsewhere. While it is being posted here, the card of the operation comes instead.
    val gone = sheet == null && text !in host.busy
    LaunchedEffect(gone) { if (gone) host.dismissCard() }
    if (occurrence == null || sheet == null || row == null) return
    val colors = MonetaTheme.colors
    var anchor by remember { mutableStateOf(Rect.Zero) }
    Column(Modifier.fillMaxSize()) {
        MtCardHeader(sheet.title, host.card::close)
        CardBody {
            DueBadge(sheet.badge, sheet.late)
            CardAmount(row.amountText, MonetaTheme.extendedColors.planned, note = null)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WideButton(
                        "Провести", { host.post(occurrence, anchor) }, Modifier.menuAnchor { anchor = it }, WideButtonStyle.PlannedFilled, icon = "check",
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
                if (row.comment.isNotEmpty()) PlainField("Комментарий", row.comment)
            }
            sheet.ruleText?.let { RuleLink(it, onRule) }
        }
    }
}

@Composable
private fun RuleLink(text: String, onClick: () -> Unit) {
    val colors = MonetaTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(MtShapes.sm).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(MtIcons.PLANNED, size = 18.dp, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            CardText("Правило")
            CardText(text, color = colors.onSurfaceVariant, maxLines = 3)
        }
        MtIcon("chevron_right", size = 18.dp, tint = colors.onSurfaceVariant)
    }
}

@Composable
private fun PlainField(label: String, value: String) {
    CardField(label) { CardValue(boxed = false, onClick = null) { CardText(value, maxLines = 2) } }
}
