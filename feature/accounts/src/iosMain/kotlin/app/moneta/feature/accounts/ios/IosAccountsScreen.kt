package app.moneta.feature.accounts.ios

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.SkeletonKind
import app.moneta.core.designsystem.format.AmountSign
import app.moneta.core.designsystem.format.formatAmount
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.CapsuleButton
import app.moneta.core.designsystem.ios.EmptyNote
import app.moneta.core.designsystem.ios.FittedText
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.GroupNote
import app.moneta.core.designsystem.ios.IosHeroStyle
import app.moneta.core.designsystem.ios.IosListRow
import app.moneta.core.designsystem.ios.IosSkeleton
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.LinkedList
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowAvatar
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.ValueRow
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.designsystem.text.Words
import app.moneta.core.designsystem.text.countLabel
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.feature.accounts.list.AccountsUiState
import app.moneta.feature.accounts.list.AccountsViewModel
import app.moneta.feature.accounts.list.settledGap
import app.moneta.feature.accounts.logic.AccountItem
import org.koin.core.Koin

/** What the list of accounts asks of the native shell. */
interface IosAccountsNavigator {
    fun openBudget()
    fun openAccount(id: String)
    fun openDebts()
    fun newAccount()
}

/** The root of «Счета». */
class IosAccountsScreen(koin: Koin, private val navigator: IosAccountsNavigator) : IosAccountsPage(sheet = false) {
    private val model = keep("accounts", koin.get<AccountsViewModel>())
    private var hiddenOpen by mutableStateOf(false)

    @Composable
    override fun Content() {
        val state by model.state.collectAsState()
        val content = state as? AccountsUiState.Content ?: return IosSkeleton(link, SkeletonKind.Cards)
        val gap = settledGap(content.summary.budget?.gap)
        val rows = remember(content, gap, hiddenOpen) { iosAccounts(content.summary, gap, hiddenOpen) }
        LinkedList(link, rows) {
            items(rows, key = { it.key }, contentType = { it::class }) { Item(it) }
        }
    }

    @Composable
    private fun Item(item: IosAccountsItem) {
        when (item) {
            is IosAccountsItem.Budget -> BudgetRow(item)
            is IosAccountsItem.Part -> GroupCell(RowPlace(first = false, last = item.last)) {
                val colors = IosTheme.colors
                ValueRow(item.title, item.amount, valueColor = if (item.alarm) colors.red else colors.secondary, titleColor = if (item.alarm) colors.red else colors.secondary)
            }
            is IosAccountsItem.Header -> GroupHeader(item.title, item.total, item.total?.let(::spokenAmount))
            is IosAccountsItem.Account -> AccountRow(item.item, item.place)
            is IosAccountsItem.Debts -> IosListRow(item.place, item.title, navigator::openDebts, subtitle = item.names, amount = item.amount, chevron = true) {
                RowAvatar("handshake", IosTheme.colors.category(CategoryColor.Graphite))
            }
            is IosAccountsItem.HiddenToggle -> FoldRow(Words.HIDDEN_ACCOUNTS, item.count, item.open) { hiddenOpen = !hiddenOpen }
            is IosAccountsItem.Note -> GroupNote(item.text, color = if (item.alarm) IosTheme.colors.orange else IosTheme.colors.secondary)
            IosAccountsItem.Empty -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyNote("account_balance_wallet", "Счетов пока нет")
                CapsuleButton("Добавить счёт", navigator::newAccount)
            }
        }
    }

    @Composable
    private fun BudgetRow(item: IosAccountsItem.Budget) {
        val title = if (item.withHidden) "Деньги бюджета вместе со скрытыми" else "Деньги бюджета"
        GroupCell(RowPlace(first = true, last = item.last)) {
            PressableRow(navigator::openBudget, Modifier.spokenRow("$title, ${spokenAmount(item.total)}", onClick = navigator::openBudget)) {
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    WordsText(title, IosTheme.type.subheadline, IosTheme.colors.secondary)
                    FittedText(item.total, IosHeroStyle.Medium, IosTheme.colors.label)
                }
                MtIcon("chevron_right", size = 20.dp, tint = IosTheme.colors.tertiary)
            }
        }
    }

    @Composable
    private fun AccountRow(item: AccountItem, place: RowPlace) = IosListRow(
        place,
        item.name,
        { navigator.openAccount(item.id.value.toString()) },
        subtitle = item.subtitle,
        amount = formatAmount(item.balance, AmountSign.Auto),
        second = item.converted?.let { "≈\u00A0${formatAmount(it, AmountSign.Auto, wholeUnits = true)}" },
        fraction = item.goal?.fraction,
        chevron = true,
        amountColor = if (item.balance.amountMinor < 0 && !item.neutralBalance) IosTheme.colors.red else IosTheme.colors.label,
    ) { RowAvatar(item.icon, IosTheme.colors.category(CategoryColor.Graphite)) }
}

/** «Скрытые и закрытые · 2» that unfolds the rows under it. */
@Composable
internal fun FoldRow(title: String, count: Int, open: Boolean, onClick: () -> Unit) {
    val tint = IosTheme.colors.tint
    Row(
        Modifier
            .padding(start = 32.dp, end = 32.dp, top = 8.dp)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .heightIn(min = 44.dp)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = "$title: $count, ${if (open) "развёрнуто" else "свёрнуто"}"
                onClick { onClick(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MtIcon(if (open) "expand_less" else "expand_more", size = 20.dp, tint = tint)
        WordsText(countLabel(title, count), IosTheme.type.subheadline, tint)
    }
}
