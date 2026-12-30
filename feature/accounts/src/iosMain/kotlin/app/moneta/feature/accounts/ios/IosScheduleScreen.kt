package app.moneta.feature.accounts.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.IosHero
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedItem
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.tabular
import app.moneta.feature.accounts.card.LoanRowState
import app.moneta.feature.accounts.schedule.LoanFullRowUi
import app.moneta.feature.accounts.schedule.LoanScheduleUi
import app.moneta.feature.accounts.schedule.LoanScheduleUiState
import app.moneta.feature.accounts.schedule.LoanScheduleViewModel
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf

/** A row of the schedule on the iPhone. The heights are estimates at the usual text size. */
internal sealed interface IosScheduleItem : LinkedItem {
    data class Hero(val caption: String, val payment: String, val left: String) : IosScheduleItem {
        override val key = "hero"
        override val height = 102f
    }

    data object Titles : IosScheduleItem {
        override val key = "titles"
        override val height = 40f
    }

    data class Payment(val row: LoanFullRowUi, val last: Boolean) : IosScheduleItem {
        override val key = row.date
        override val height = 56f
    }

    data class Empty(val text: String) : IosScheduleItem {
        override val key = "empty"
        override val height = 380f
    }
}

/** The payments still ahead, down to zero: what is paid is in the operations of the account. */
internal fun iosSchedule(schedule: LoanScheduleUi): List<IosScheduleItem> {
    val ahead = schedule.ahead ?: return listOf(IosScheduleItem.Empty(schedule.note ?: "Платежей не осталось"))
    val rows = schedule.rows.filter { it.state != LoanRowState.Paid }
    return listOf(
        IosScheduleItem.Hero(
            caption = if (ahead.even) "Каждый месяц, ${ahead.day}-го" else "Следующий платёж",
            payment = formatAmount(ahead.payment, AmountSign.None),
            left = "${ruPlural(ahead.left, "Остался", "Осталось", "Осталось")} ${ahead.left} ${ruPlural(ahead.left, "платёж", "платежа", "платежей")}",
        ),
        IosScheduleItem.Titles,
    ) + rows.mapIndexed { index, row -> IosScheduleItem.Payment(row, index == rows.lastIndex) }
}

/** The payments of a loan down to zero. */
class IosScheduleScreen(koin: Koin, accountId: String) : IosAccountsPage(sheet = false) {
    private val model: LoanScheduleViewModel = keep("schedule", koin.get { parametersOf(accountId(accountId)) })

    @Composable
    override fun Content() {
        val state by model.state.collectAsState()
        val rows = when (val current = state) {
            LoanScheduleUiState.Loading -> return
            LoanScheduleUiState.NotFound -> listOf(IosScheduleItem.Empty("Счёт не найден"))
            is LoanScheduleUiState.Content -> remember(current) { iosSchedule(current.schedule) }
        }
        LinkedList(link, rows) {
            items(rows, key = { it.key }, contentType = { it::class }) { item ->
                when (item) {
                    is IosScheduleItem.Hero -> IosHero(item.caption, item.payment, notes = listOf(item.left))
                    IosScheduleItem.Titles -> Titles()
                    is IosScheduleItem.Payment -> Payment(item)
                    is IosScheduleItem.Empty -> EmptyNote("calendar_month", item.text)
                }
            }
        }
    }

    @Composable
    private fun Titles() {
        val style = IosTheme.type.subheadline
        val color = IosTheme.colors.secondary
        GroupCell(RowPlace(first = true, last = false)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // With a large text the payments are laid out one under another, with the names of the figures.
                IosText(if (IosTheme.type.large) "Платежи" else "Дата", style, color, Modifier.weight(1f), maxLines = 1)
                if (!IosTheme.type.large) {
                    IosText("В счёт долга", style.copy(textAlign = TextAlign.End), color, Modifier.weight(1f), maxLines = 1)
                    IosText("Остаток", style.copy(textAlign = TextAlign.End), color, Modifier.weight(1f), maxLines = 1)
                }
            }
        }
    }

    @Composable
    private fun Payment(item: IosScheduleItem.Payment) {
        val row = item.row
        val colors = IosTheme.colors
        val next = row.state == LoanRowState.Next
        val figure = IosTheme.type.subheadline.tabular().copy(fontWeight = if (next) FontWeight.SemiBold else FontWeight.Normal)
        val spoken = "${row.date}, в счёт долга ${spokenAmount(row.principal)}, проценты ${spokenAmount(row.interest)}, остаток ${spokenAmount(row.remaining)}"
        GroupCell(RowPlace(first = false, last = item.last)) {
            val line = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics { contentDescription = spoken }
            if (IosTheme.type.large) {
                Column(line) {
                    WordsText(row.date, IosTheme.type.body.copy(fontWeight = figure.fontWeight), colors.label)
                    WordsText("В счёт долга ${row.principal}", IosTheme.type.subheadline.tabular(), colors.label)
                    WordsText("Проценты ${row.interest}", IosTheme.type.subheadline.tabular(), colors.secondary)
                    WordsText("Остаток ${row.remaining}", IosTheme.type.subheadline.tabular(), colors.label)
                }
            } else {
                Row(line, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FittedText(row.date, figure, colors.label, Modifier.weight(1f))
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        FittedText(row.principal, figure, colors.label)
                        FittedText("проценты ${row.interest}", IosTheme.type.caption.tabular(), colors.secondary)
                    }
                    FittedText(row.remaining, figure.copy(textAlign = TextAlign.End), colors.label, Modifier.weight(1f))
                }
            }
        }
    }
}
