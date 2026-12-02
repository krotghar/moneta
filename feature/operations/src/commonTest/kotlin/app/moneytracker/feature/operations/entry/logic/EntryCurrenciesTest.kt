package app.moneytracker.feature.operations.entry.logic

import app.moneytracker.core.model.account.AccountId
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.Money
import app.moneytracker.core.model.operation.ConversionSource
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")
private val EUR = CurrencyCode("EUR")
private val GEL = CurrencyCode("GEL")
private val SEK = CurrencyCode("SEK")
private val accountId = AccountId(Uuid.parse("00000000-0000-0000-0000-000000000011"))
private val author = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))

private fun expense(day: Int, original: Money?): Operation {
    val stamp = Instant.fromEpochMilliseconds(1_700_000_000_000)
    return Operation(
        OperationId(Uuid.random()),
        LocalDate(2026, 11, day),
        OperationDetails.Expense(accountId, 100, null, null, original, original?.let { ConversionSource.MANUAL }),
        null,
        emptySet(),
        null,
        null,
        null,
        RecordMeta(stamp, stamp, null, author),
    )
}

class EntryCurrenciesTest {

    @Test
    fun `WHEN opening the sheet EXPECT account currency first then recent then the rest`() {
        // Prepare
        val expected = listOf(AMD, USD, EUR, GEL) + ENTRY_CURRENCIES.map { it.first }.filter { it !in setOf(USD, EUR, GEL, AMD) }

        // Do
        val actual = currencySheet(AMD, listOf(USD, EUR, GEL), AMD).map { it.code }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN opening the sheet EXPECT captions of account recent and plain rows`() {
        // Prepare
        val expected = listOf("валюта счёта — одна сумма", "доллар США · недавняя", "евро")

        // Do
        val actual = currencySheet(AMD, listOf(USD), AMD).take(3).map { it.caption }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN recent currency is not in the list EXPECT its code as caption`() {
        // Prepare
        val expected = "SEK"

        // Do
        val actual = currencySheet(AMD, listOf(SEK), AMD)[1].caption

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account currency is also recent or listed EXPECT it only once`() {
        // Prepare
        val expected = 1

        // Do
        val actual = currencySheet(USD, listOf(USD, EUR), USD).count { it.code == USD }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account is not in drams EXPECT drams offered with their name`() {
        // Prepare
        val expected = CurrencySheetRow(AMD, "֏", "армянский драм", selected = false)

        // Do
        val actual = currencySheet(USD, emptyList(), USD).single { it.code == AMD }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a currency is selected EXPECT only its row marked`() {
        // Prepare
        val expected = listOf(GEL)

        // Do
        val actual = currencySheet(AMD, emptyList(), GEL).filter { it.selected }.map { it.code }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has a sign EXPECT the sign as avatar`() {
        // Prepare
        val expected = "$"

        // Do
        val actual = currencySheet(AMD, listOf(USD), AMD)[1].avatar

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations have originals EXPECT newest foreign currencies without account currency and repeats`() {
        // Prepare
        val operations = listOf(
            expense(1, Money(1000, EUR)),
            expense(5, Money(1000, USD)),
            expense(7, Money(1000, AMD)),
            expense(9, Money(1000, EUR)),
            expense(10, null),
        )
        val expected = listOf(EUR, USD)

        // Do
        val actual = recentCurrencies(operations, AMD)

        // Check
        assertEquals(expected, actual)
    }
}
