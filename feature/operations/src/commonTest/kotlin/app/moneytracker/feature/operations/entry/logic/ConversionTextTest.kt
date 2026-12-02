package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.account.Account
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.account.AccountType
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.rate.Bank
import app.moneytracker.core.model.rate.BankRateType
import app.moneytracker.core.rates.Prefill
import app.moneytracker.core.rates.PrefillDirection
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val today = LocalDate(2026, 12, 1)
private val meta = RecordMeta(
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    Instant.fromEpochMilliseconds(1_700_000_000_000),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa")),
)

private fun account(currency: CurrencyCode, bank: Bank?) =
    Account(AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011")), "Card", AccountType.CARD, currency, true, false, Money(0, currency), today, null, null, meta, bank)

private val ardshinCard = account(AMD, Bank.ARDSHINBANK)
private val idbankCard = account(AMD, Bank.IDBANK)
private val plainCard = account(AMD, null)
private val usdCard = account(USD, null)

private val dollars = Money(2_500, USD)
private val dram = Money(972_500, AMD)

private fun prefill(
    amount: Money = dram,
    source: ConversionSource = ConversionSource.BANK_NONCASH,
    bank: Bank? = Bank.ARDSHINBANK,
    type: BankRateType? = BankRateType.NONCASH,
    visa: Boolean = false,
) = Prefill(amount, source, bank, type, today, visa)

class ConversionTextTest {

    @Test
    fun `WHEN amounts of a dollar purchase EXPECT rate per dollar`() {
        // Prepare
        val expected = "1 \$ = 389,00 ֏".replace(" = ", " = ")

        // Do
        val actual = ConversionText.rateText(dollars, dram)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is zero EXPECT no rate text`() {
        // Do
        val actual = ConversionText.rateText(dollars, Money(0, AMD))

        // Check
        assertEquals(null, actual)
    }

    @Test
    fun `WHEN expense converted by non-cash rate of Ardshinbank EXPECT non-cash line without rate am`() {
        // Prepare
        val expected = SourceLine("account_balance", "1 \$ = 389,00 ֏ · безналичный курс Ардшинбанка на 1 декабря", rateAm = false)

        // Do
        val actual = ConversionText.sourceLine(prefill(), dollars, ardshinCard, today, today, PrefillDirection.EXPENSE)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense converted by card rate of IDBank EXPECT rate am link`() {
        // Prepare
        val expected = SourceLine("account_balance", "1 \$ = 389,00 ֏ · карточный курс IDBank на 1 декабря", rateAm = true)

        // Do
        val actual = ConversionText.sourceLine(
            prefill(bank = Bank.IDBANK, type = BankRateType.CARD, source = ConversionSource.BANK_CARD),
            dollars,
            idbankCard,
            today,
            today,
            PrefillDirection.EXPENSE,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN non-dollar purchase on Visa EXPECT cross rate line with Visa markup`() {
        // Prepare
        val expected = SourceLine(
            "account_balance",
            "1 € = 430,00 ֏ · € → \$ по ЦБ + 2 % Visa, \$ → ֏ по безналичному курсу Ардшинбанка",
            rateAm = false,
        )

        // Do
        val actual = ConversionText.sourceLine(
            prefill(amount = Money(4_300_000, AMD), visa = true),
            Money(10_000, EUR),
            ardshinCard,
            today,
            today,
            PrefillDirection.EXPENSE,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN non-dollar purchase without Visa EXPECT cross rate line without markup`() {
        // Prepare
        val expected = "1 € = 430,00 ֏ · € → \$ по ЦБ, \$ → ֏ по безналичному курсу Ардшинбанка"

        // Do
        val actual = ConversionText.sourceLine(
            prefill(amount = Money(4_300_000, AMD)),
            Money(10_000, EUR),
            ardshinCard,
            today,
            today,
            PrefillDirection.EXPENSE,
        ).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account has no bank EXPECT official rate line telling the bank is not set`() {
        // Prepare
        val expected = SourceLine("sync", "1 \$ = 389,00 ֏ · курс ЦБ Армении на 1 декабря — у счёта не задан банк")

        // Do
        val actual = ConversionText.sourceLine(
            prefill(source = ConversionSource.CBA, bank = null, type = null),
            dollars,
            plainCard,
            today,
            today,
            PrefillDirection.EXPENSE,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN date is before yesterday and bank is set EXPECT no bank rate for past days`() {
        // Prepare
        val expected = "1 \$ = 389,00 ֏ · курс ЦБ Армении на 1 декабря — курса банка за прошлые дни нет"

        // Do
        val actual = ConversionText.sourceLine(
            prefill(source = ConversionSource.CBA, bank = null, type = null),
            dollars,
            ardshinCard,
            LocalDate(2026, 11, 20),
            today,
            PrefillDirection.EXPENSE,
        ).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN bank is set and snapshot of recent day is missing EXPECT no bank rate yet`() {
        // Prepare
        val expected = "1 \$ = 389,00 ֏ · курс ЦБ Армении на 1 декабря — курса банка ещё нет"

        // Do
        val actual = ConversionText.sourceLine(
            prefill(source = ConversionSource.CBA, bank = null, type = null),
            dollars,
            ardshinCard,
            LocalDate(2026, 11, 30),
            today,
            PrefillDirection.EXPENSE,
        ).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income converted by buy rate EXPECT buy rate wording`() {
        // Prepare
        val expected = "1 \$ = 389,00 ֏ · безналичный курс покупки Ардшинбанка на 1 декабря"

        // Do
        val actual = ConversionText.sourceLine(prefill(), dollars, ardshinCard, today, today, PrefillDirection.INCOME).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign currency account EXPECT official cross rate through dram`() {
        // Prepare
        val expected = "1 € = 1,08 \$ · курс ЦБ Армении (кросс через ֏) на 1 декабря"

        // Do
        val actual = ConversionText.sourceLine(
            prefill(amount = Money(10_800, USD), source = ConversionSource.CBA, bank = null, type = null),
            Money(10_000, EUR),
            usdCard,
            today,
            today,
            PrefillDirection.EXPENSE,
        ).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN market rate used EXPECT market rate wording`() {
        // Prepare
        val expected = "1 \$ = 389,00 ֏ · рыночный курс на 1 декабря — у счёта не задан банк"

        // Do
        val actual = ConversionText.sourceLine(
            prefill(source = ConversionSource.MARKET, bank = null, type = null),
            dollars,
            plainCard,
            today,
            today,
            PrefillDirection.EXPENSE,
        ).text

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount edited by hand and rate is known EXPECT manual line with reset`() {
        // Prepare
        val expected = SourceLine("edit", "Правлено вручную", resetText = "вернуть 9 ⁠725 ֏")

        // Do
        val actual = ConversionText.manualLine(dram)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount edited by hand and no rate is known EXPECT manual line without reset`() {
        // Prepare
        val expected = SourceLine("edit", "Правлено вручную", resetText = null)

        // Do
        val actual = ConversionText.manualLine(null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved operation was imported EXPECT statement line without recalculation`() {
        // Prepare
        val expected = SourceLine("download", "1 \$ = 389,00 ֏ · суммы из выписки, без пересчёта")

        // Do
        val actual = ConversionText.storedLine(dollars, dram, ConversionSource.IMPORT, LocalDate(2026, 11, 28))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved operation used card rate EXPECT card rate line with its date`() {
        // Prepare
        val expected = SourceLine("account_balance", "1 \$ = 389,00 ֏ · карточный курс банка на 28 ноября")

        // Do
        val actual = ConversionText.storedLine(dollars, dram, ConversionSource.BANK_CARD, LocalDate(2026, 11, 28))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved operation used bank rate of a rate am bank EXPECT rate am link`() {
        // Do
        val actual = ConversionText.storedLine(dollars, dram, ConversionSource.BANK_CARD, LocalDate(2026, 11, 28), Bank.IDBANK).rateAm

        // Check
        assertEquals(true, actual)
    }

    @Test
    fun `WHEN saved operation used bank rate of Ardshinbank EXPECT no rate am link`() {
        // Do
        val actual = ConversionText.storedLine(dollars, dram, ConversionSource.BANK_NONCASH, LocalDate(2026, 11, 28), Bank.ARDSHINBANK).rateAm

        // Check
        assertEquals(false, actual)
    }

    @Test
    fun `WHEN rate is below one EXPECT four decimals`() {
        // Prepare
        val expected = "1\u00A0₽ = 0,0110\u00A0\$"

        // Do
        val actual = ConversionText.rateText(Money(100_000, CurrencyCode("RUB")), Money(1_100, USD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN saved operation is manual EXPECT manual line without reset`() {
        // Prepare
        val expected = SourceLine("edit", "Правлено вручную", resetText = null)

        // Do
        val actual = ConversionText.storedLine(dollars, dram, ConversionSource.MANUAL, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is missing EXPECT line asking for the account amount`() {
        // Prepare
        val expected = SourceLine("sync_problem", "Курса \$ на 1 декабря нет — введите сумму в валюте счёта")

        // Do
        val actual = ConversionText.missingRateLine(USD, today)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate request failed EXPECT failure line`() {
        // Prepare
        val expected = SourceLine("sync_problem", "Не удалось получить курс — введите сумму в валюте счёта")

        // Do
        val actual = ConversionText.failedLine()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is loading EXPECT searching line`() {
        // Prepare
        val expected = SourceLine("sync", "Ищем курс…")

        // Do
        val actual = ConversionText.loadingLine()

        // Check
        assertEquals(expected, actual)
    }
}
