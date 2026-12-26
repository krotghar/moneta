package app.moneta.feature.reconcile.preview

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.money.Money
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import org.koin.core.Koin

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

internal val PREVIEW_TODAY = LocalDate(2026, 12, 1)

/** AMD whole drams → minor units. */
private fun amd(drams: Long): Long = drams * 100

/** One row of the synthetic statement file: dates `ДД.ММ.ГГГГ`, [debit] and [credit] with a sign, `null` when absent. */
private class FileRow(
    val date: String,
    val amountText: String,
    val currency: String,
    val debit: String?,
    val credit: String?,
    val rate: String?,
    val posted: String,
    val counterparty: String,
    val description: String,
)

private val FILE_ROWS = listOf(
    FileRow("01.11.2026", "500.00", "AMD", "-500.00", null, null, "01.11.2026", "SMS SERVICE", "4000********1234\\SMS"),
    FileRow("05.11.2026", "7.99", "USD", "-3,100.00", null, "388.00", "05.11.2026", "VIDEO SERVICE", "4000********1234\\ONLINE"),
    FileRow("10.11.2026", "250,000.00", "AMD", "-250,000.00", null, null, "10.11.2026", "HOME LANDLORD", "4000********1234\\TRANSFER"),
    FileRow("15.11.2026", "650,000.00", "AMD", null, "+650,000.00", null, "15.11.2026", "SALARY ACME LLC", "4000********1234"),
    FileRow("21.11.2026", "9,400.00", "AMD", "-9,400.00", null, null, "23.11.2026", "TAXI SERVICE 12345678", "4000********1234\\TAXI\\YEREVAN"),
    FileRow("26.11.2026", "6,300.00", "AMD", "-6,300.00", null, null, "27.11.2026", "TEST CAFE", "4000********1234\\CAFE\\YEREVAN"),
    FileRow("27.11.2026", "6,200.00", "AMD", "-6,200.00", null, null, "27.11.2026", "GROCERY CITY", "4000********1234\\MARKET\\YEREVAN"),
    FileRow("28.11.2026", "4,500.00", "AMD", "-4,500.00", null, null, "29.11.2026", "COFFEE HOUSE", "4000********1234\\CAFE\\YEREVAN"),
)

private fun cell(index: Int, text: String) = """<Cell ss:Index="$index"><Data ss:Type="String">$text</Data></Cell>"""

/**
 * The text of a synthetic statement file in the layout of the bank's SpreadsheetML: every name and amount is invented.
 * The balances are those of the rows; [seedPreviewData] leaves the app with another balance, so the difference is not zero.
 */
internal fun previewStatementFile(): String {
    val rows = FILE_ROWS.mapIndexed { i, row ->
        val cells = buildString {
            append(cell(1, row.date))
            append(cell(2, row.amountText))
            append(cell(3, row.currency))
            row.credit?.let { append(cell(4, it)) }
            row.debit?.let { append(cell(6, it)) }
            row.rate?.let { append(cell(8, it)) }
            append(cell(10, row.posted))
            append(cell(14, row.counterparty))
            append(cell(15, row.description.replace("&", "&amp;")))
        }
        """   <Row ss:Index="${21 + i}">$cells</Row>"""
    }.joinToString("\n")
    return """<?xml version="1.0" encoding="UTF-8"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
  <Worksheet ss:Name="Account ENG"><Table>
   <Row ss:Index="9">${cell(14, "Account currency: AMD")}</Row>
   <Row ss:Index="11">${cell(14, "Main card number:")}${cell(16, "Visa 4000********4821")}</Row>
   <Row ss:Index="14">${cell(1, "Opening balance (on 01.11.2026)")}${cell(3, "Inflow (total)")}${cell(6, "Outflow (total)")}${cell(16, "Closing balance (on 30.11.2026)")}</Row>
   <Row ss:Index="15">${cell(1, "+365,200.00")}${cell(3, "+650,000.00")}${cell(6, "-280,000.00")}${cell(16, "+735,200.00")}</Row>
$rows
   <Row ss:Index="40">${cell(15, "Closing balance")}${cell(12, "735,200.00")}</Row>
  </Table></Worksheet>
</Workbook>"""
}

internal const val NOT_A_STATEMENT_TEXT = "Date;Amount\n05.11.2026;100"

/** The ids the snapshot opens. */
internal class PreviewIds(val card: AccountId)

/**
 * Synthetic data for the preview: the card «Карта» in AMD with the operations that match the rows of
 * [previewStatementFile], one similar by amount, one at the end of the period and one without a row. No real data.
 */
internal suspend fun seedPreviewData(koin: Koin): PreviewIds {
    val accounts = koin.get<AccountRepository>()
    val categories = koin.get<CategoryRepository>()
    val payees = koin.get<PayeeRepository>()
    val operations = koin.get<OperationRepository>()

    val card = accounts.create(AccountInput("Карта", AccountType.CARD, AMD, true, false, amd(365_200), LocalDate(2026, 1, 1), null))
    accounts.create(AccountInput("Карта USD", AccountType.CARD, USD, true, false, 0, LocalDate(2026, 1, 1), null))
    accounts.create(AccountInput("Зарплатная", AccountType.BANK_ACCOUNT, AMD, true, false, 0, LocalDate(2026, 1, 1), null))
    accounts.create(AccountInput("Вклад", AccountType.DEPOSIT, AMD, false, false, 0, LocalDate(2026, 1, 1), null))

    suspend fun category(name: String, parent: CategoryId?, icon: String, color: Int, kind: CategoryKind = CategoryKind.EXPENSE) =
        categories.create(CategoryInput(parent, name, kind, false, color, icon))

    val home = category("Жильё", null, "home", 7)
    val rent = category("Аренда", home, "key", 7)
    val daily = category("Повседневное", null, "shopping_bag", 0)
    val groceries = category("Продукты", daily, "shopping_cart", 0)
    val cafe = category("Кафе", daily, "restaurant", 2)
    val transport = category("Транспорт", null, "directions_car", 1)
    val taxi = category("Такси", transport, "local_taxi", 1)
    val subscriptions = category("Подписки", null, "subscriptions", 4)
    val salary = category("Зарплата", null, "payments", 0, CategoryKind.INCOME)
    val city = payees.create("Ереван Сити")

    suspend fun expense(date: LocalDate, drams: Long, category: CategoryId?, payee: app.moneta.core.model.payee.PayeeId? = null, original: Money? = null) {
        val source = if (original != null) ConversionSource.BANK_CARD else null
        operations.create(OperationInput(date, OperationDetails.Expense(card, amd(drams), category, payee, original, source), null, emptySet()))
    }

    expense(LocalDate(2026, 11, 5), 3_100, subscriptions, original = Money(799, USD))
    expense(LocalDate(2026, 11, 10), 250_000, rent)
    operations.create(OperationInput(LocalDate(2026, 11, 15), OperationDetails.Income(card, amd(650_000), salary, null), null, emptySet()))
    expense(LocalDate(2026, 11, 21), 9_000, taxi)
    expense(LocalDate(2026, 11, 26), 6_300, cafe)
    expense(LocalDate(2026, 11, 27), 6_200, groceries, city)
    expense(LocalDate(2026, 11, 30), 18_400, groceries, city)
    expense(LocalDate(2026, 11, 12), 2_000, groceries)
    return PreviewIds(card)
}

/**
 * The data of the wide scenes: what [seedPreviewData] makes, and a transfer to a card of another currency similar to a
 * row, a debt and a payee with a long name among the operations without one.
 */
internal suspend fun seedWidePreviewData(koin: Koin): PreviewIds {
    val ids = seedPreviewData(koin)
    val accounts = koin.get<AccountRepository>()
    val payees = koin.get<PayeeRepository>()
    val operations = koin.get<OperationRepository>()
    val dollars = accounts.observeAccounts(includeArchived = false).first().first { it.currency == USD }.id
    val friend = payees.create("Арам")
    val longName = payees.create("Мастерская по ремонту велосипедов и самокатов на Северном проспекте")

    suspend fun add(date: LocalDate, details: OperationDetails) {
        operations.create(OperationInput(date, details, null, emptySet()))
    }

    add(LocalDate(2026, 11, 28), OperationDetails.Transfer(ids.card, amd(4_800), dollars, 12_00, null))
    add(LocalDate(2026, 11, 18), OperationDetails.Debt(ids.card, amd(1_250_000), DebtDirection.GIVEN, friend))
    add(LocalDate(2026, 11, 17), OperationDetails.Expense(ids.card, amd(14_500), null, longName))
    return ids
}
