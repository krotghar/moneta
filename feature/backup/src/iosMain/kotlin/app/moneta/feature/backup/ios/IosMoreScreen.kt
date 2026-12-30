package app.moneta.feature.backup.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.GroupCell
import app.moneta.core.designsystem.ios.GroupHeader
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosPageQuestion
import app.moneta.core.designsystem.ios.IosScreen
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosSwitch
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.MenuAnchor
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.PressableRow
import app.moneta.core.designsystem.ios.RowPlace
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.WordsText
import app.moneta.core.designsystem.ios.spokenAmount
import app.moneta.core.designsystem.ios.spokenRow
import app.moneta.core.model.common.RowTone
import app.moneta.core.model.recurring.RecurringPlanner
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.feature.backup.settings.MoreLines
import app.moneta.feature.backup.settings.SettingsUiState
import app.moneta.feature.backup.settings.SettingsViewModel
import app.moneta.feature.backup.ui.format.currencyLabel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.Koin
import platform.UIKit.UIViewController

enum class IosMorePlace { Categories, Recurring, Payees, Calculator, Rates, Sync, SignInWeb, SignInAssistant, Backup }

/** What the list of the sections asks of the native shell. */
interface IosMoreNavigator {
    fun open(place: IosMorePlace)

    fun openUrl(url: String)

    fun ask(question: IosPageQuestion)

    /** The daily reminder is turned on: iOS has to allow it. */
    fun allowNotifications()
}

/** The root of «Ещё». [version] — of the app. */
class IosMoreScreen(koin: Koin, private val version: String, private val navigator: IosMoreNavigator) : IosScreen() {
    private val model: SettingsViewModel = keep("settings", koin.get())

    /** How many recurring operations go on, how many payees there are. */
    private val counts = combine(
        koin.get<RecurringPlanner>().observe { it }.map { MoreLines.active(it.rules, it.handled, it.today).size },
        koin.get<PayeeRepository>().observePayees().map { it.size },
        ::Pair,
    ).stateIn(scope, SharingStarted.Eagerly, 0 to 0)

    private var inFamily by mutableStateOf(false)

    /** `null` — iOS was not asked yet. */
    private var notifications by mutableStateOf<Boolean?>(null)

    /** Counts the answers: the switch goes back even when the answer has not changed. */
    private var answers by mutableIntStateOf(0)

    init {
        scope.launch { model.openUrl.collect(navigator::openUrl) }
    }

    /** The rows that let another device in are there for a member only. */
    fun showFamily(inside: Boolean) {
        inFamily = inside
    }

    /** Whether iOS lets the app notify; `null` — it was not asked yet. */
    fun showNotifications(allowed: Boolean?) {
        notifications = allowed
        answers++
    }

    override val controller: UIViewController = content {
        val loaded by model.state.collectAsState()
        val sync by model.syncLine.collectAsState()
        val reports by model.reportAvailable.collectAsState()
        val reminder by model.reminderEnabled.collectAsState()
        val (rules, payees) = counts.collectAsState().value
        val state = loaded as? SettingsUiState.Loaded ?: return@content
        FormColumn(link) {
            Rows(
                "Бюджет",
                { Row(it, "square.grid.2x2.fill", "Категории и группы", IosMorePlace.Categories) },
                { Row(it, "repeat", "Регулярные платежи", IosMorePlace.Recurring, count(rules)) },
                { Row(it, "storefront.fill", "Получатели", IosMorePlace.Payees, count(payees)) },
            )
            Rows(
                "Инструменты",
                { Row(it, "plus.forwardslash.minus", "Калькулятор валют", IosMorePlace.Calculator) },
                { Row(it, "percent", "Курсы валют", IosMorePlace.Rates) },
                { DefaultAccount(it, state) },
            )
            Rows(
                "Семья",
                { Row(it, "person.2.fill", "Синхронизация", IosMorePlace.Sync, subtitle = sync?.text ?: "Не подключена", alarm = sync?.tone == RowTone.Error) },
                if (inFamily) ({ Row(it, "desktopcomputer", "Войти в веб-версию", IosMorePlace.SignInWeb) }) else null,
                if (inFamily) ({ Row(it, "sparkles", "Подключить Claude или Gemini", IosMorePlace.SignInAssistant) }) else null,
            )
            Rows(
                "Данные",
                { Row(it, "externaldrive.fill", "Резервная копия", IosMorePlace.Backup) },
                { MainCurrency(it, state) },
            )
            Rows(
                "Приложение",
                { Reminder(it, reminder ?: false) },
                if (reports) ({ MoreRow(it, "exclamationmark.bubble.fill", "Сообщить о проблеме", onClick = model::onReportProblem) }) else null,
                { MoreRow(it, "info.circle.fill", "Версия", version, onClick = null) },
            )
        }
    }

    @Composable
    private fun Reminder(place: RowPlace, enabled: Boolean) {
        val refused = enabled && notifications == false
        MoreRow(
            place, "bell.fill", "Ждут «Провести»", subtitle = if (refused) "Уведомления запрещены в системе" else null, onClick = null,
            trailing = {
                IosSwitch("Ждут «Провести»", enabled && notifications == true, answers) { on ->
                    model.setReminderEnabled(on)
                    if (on) navigator.allowNotifications()
                }
            },
        )
    }

    private fun count(value: Int) = if (value > 0) value.toString() else ""

    @Composable
    private fun Row(place: RowPlace, symbol: String, title: String, target: IosMorePlace, value: String = "", subtitle: String? = null, alarm: Boolean = false) =
        MoreRow(place, symbol, title, value, subtitle, if (alarm) IosTheme.colors.red else IosTheme.colors.secondary, "chevron.right") { navigator.open(target) }

    @Composable
    private fun DefaultAccount(place: RowPlace, state: SettingsUiState.Loaded) {
        val chosen = state.defaultAccount
        val choices = state.accountOptions.map { account -> MenuChoice(account.name, account.id == chosen?.id) { model.setDefaultAccount(account.id) } }
        PickRow(place, "creditcard.fill", "Счёт по умолчанию", chosen?.name ?: "нет счетов", choices)
    }

    /** It is chosen once: afterwards the row only says it. */
    @Composable
    private fun MainCurrency(place: RowPlace, state: SettingsUiState.Loaded) {
        val chosen = state.mainCurrency?.let(::currencyLabel) ?: "не выбрана"
        val choices = if (!state.canChangeMainCurrency) {
            emptyList()
        } else {
            state.currencyOptions.map { currency ->
                MenuChoice(currencyLabel(currency), selected = false) {
                    navigator.ask(
                        IosPageQuestion("Основная валюта — ${currencyLabel(currency)}? Потом её не поменять.", "Выбрать", destructive = false, run = { model.setMainCurrency(currency) }),
                    )
                }
            }
        }
        PickRow(place, "banknote.fill", "Основная валюта", chosen, choices)
    }
}

@Composable
private fun Rows(title: String, vararg rows: (@Composable (RowPlace) -> Unit)?) {
    val shown = rows.filterNotNull()
    Column {
        GroupHeader(title, null)
        shown.forEachIndexed { index, row -> row(RowPlace.of(index, shown.size)) }
    }
}

@Composable
private fun PickRow(place: RowPlace, symbol: String, title: String, value: String, choices: List<MenuChoice>) {
    if (choices.isEmpty()) return MoreRow(place, symbol, title, value, onClick = null)
    MenuAnchor("$title, $value", choices) { MoreRow(place, symbol, title, value, end = "chevron.up.chevron.down", onClick = null) }
}

/** A row with a plain symbol: these are places, not categories. */
@Composable
private fun MoreRow(
    place: RowPlace,
    symbol: String,
    title: String,
    value: String = "",
    subtitle: String? = null,
    subtitleColor: Color = IosTheme.colors.secondary,
    end: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)?,
) {
    val type = IosTheme.type
    val colors = IosTheme.colors
    val spoken = listOfNotNull(title, value.ifEmpty { null }, subtitle?.let(::spokenAmount)).joinToString(", ")
    GroupCell(place, separatorInset = IosMetrics.TextInset) {
        PressableRow(onClick, Modifier.fillMaxWidth().spokenRow(spoken, onClick = onClick)) {
            if (!type.huge) Box(Modifier.size(IosMetrics.Avatar), contentAlignment = Alignment.Center) { SfSymbol(symbol, 18f, colors.tint) }
            Column(Modifier.weight(1f)) {
                WordsText(title, type.body, colors.label)
                if (subtitle != null) WordsText(subtitle, type.subheadline, subtitleColor)
                if (type.large && value.isNotEmpty()) WordsText(value, type.body, colors.secondary)
            }
            if (!type.large && value.isNotEmpty()) {
                IosText(value, type.body.copy(textAlign = TextAlign.End), colors.secondary, Modifier.widthIn(max = 130.dp), maxLines = 2)
            }
            trailing?.invoke()
            if (end != null) SfSymbol(end, if (end == "chevron.right") 13f else 11f, colors.tertiary, bold = true)
        }
    }
}
