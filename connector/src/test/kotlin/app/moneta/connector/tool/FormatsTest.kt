package app.moneta.connector.tool

import app.moneta.connector.AMD
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

private val JPY = CurrencyCode("JPY")

class FormatsTest {
    private fun errorOf(block: () -> Any?): String? = try {
        block()
        null
    } catch (e: ToolError) {
        e.message
    }

    @Test
    fun `WHEN money is shown EXPECT the decimal with the currency code`() {
        // Prepare
        val expected = "1200.05 AMD"

        // Do
        val actual = money(Money(120_005, AMD))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a valid amount is read EXPECT minor units of the currency`() {
        // Prepare
        val expected = listOf(Money(120_000, AMD), Money(120_050, AMD), Money(1_200, JPY))

        // Do
        val actual = listOf(parseAmount("1200", AMD), parseAmount("1200.50", AMD), parseAmount("1200", JPY))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an amount is not acceptable EXPECT an error instead of rounding`() {
        // Prepare
        val format = "Сумма — положительное число вида 1200 или 1200.50, без пробелов и знака"
        val expected = listOf(
            format, format, format, format,
            "У валюты AMD знаков после точки не больше 2",
            "У валюты JPY знаков после точки не больше 0",
            "Сумма должна быть больше нуля",
            "Сумма слишком большая",
        )

        // Do
        val actual = listOf("-5", "1 200", "1,5", "1e3").map { errorOf { parseAmount(it, AMD) } } + listOf(
            errorOf { parseAmount("1.005", AMD) },
            errorOf { parseAmount("1.5", JPY) },
            errorOf { parseAmount("0.00", AMD) },
            errorOf { parseAmount("99999999999999999999", AMD) },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN dates and months are read EXPECT only the ISO form`() {
        // Prepare
        val expected = listOf<Any?>(
            LocalDate(2030, 2, 28), YearMonth(2030, 2), "Дата — в виде YYYY-MM-DD", "Дата — в виде YYYY-MM-DD", "Месяц — в виде YYYY-MM",
        )

        // Do
        val actual = listOf<Any?>(
            parseDate("2030-02-28"), parseMonth("2030-02"), errorOf { parseDate("2030-02-30") }, errorOf { parseDate("28.02.2030") },
            errorOf { parseMonth("2030-13") },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text has control and invisible characters EXPECT them removed and line breaks turned into spaces`() {
        // Prepare
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69"
        val expected = "a b c d $family"

        // Do
        val actual = cleanText("a\nb\tc\u2028\u202Ed\u200B\u0007 $family")

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a text is too long EXPECT it cut to the limit with an ellipsis`() {
        // Prepare
        val expected = "a".repeat(299) + "…"

        // Do
        val actual = cleanText("a".repeat(500))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a list does not fit EXPECT it cut and marked`() {
        // Prepare
        val items = List(100) { JsonPrimitive("x".repeat(998)) }
        val expected = listOf<Any>(37, true, 37, 100)

        // Do
        val response = buildJsonObject { boundedList("items", items) }
        val actual = listOf<Any>(
            response.getValue("items").jsonArray.size,
            response.getValue("truncated").jsonPrimitive.content.toBoolean(),
            response.getValue("shown").jsonPrimitive.int,
            response.getValue("total").jsonPrimitive.int,
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN an unknown parameter comes EXPECT an error listing the known ones`() {
        // Prepare
        val schema = InputBuilder().apply { flag("include_archived", "") }.build()
        val expected = "Неизвестный параметр «archived»; известные: include_archived"

        // Do
        val actual = errorOf { Args(JsonObject(mapOf("archived" to JsonPrimitive(true))), schema) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN zero and negative amounts are allowed EXPECT them read`() {
        // Prepare
        val expected = listOf<Any?>(Money(0, AMD), Money(-500, AMD), "Сумма должна быть больше нуля", "Сумма не должна быть нулём")

        // Do
        val actual = listOf<Any?>(
            parseAmount("0", AMD, allowZero = true),
            parseAmount("-5", AMD, allowNegative = true),
            errorOf { parseAmount("0", AMD) },
            errorOf { parseAmount("-0", AMD, allowNegative = true) },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a list comes EXPECT it told apart from an absent and a cleared parameter`() {
        // Prepare
        val schema = InputBuilder().apply {
            list("tags", "")
            list("empty", "")
            text("payee", "")
            text("comment", "")
        }.build()
        val args = Args(
            JsonObject(
                mapOf("tags" to JsonArray(listOf(JsonPrimitive("a"))), "empty" to JsonArray(emptyList()), "payee" to JsonNull),
            ),
            schema,
        )
        val expected = listOf<Any?>(listOf("a"), emptyList<String>(), true, null, false)

        // Do
        val actual = listOf<Any?>(args.list("tags"), args.list("empty"), args.has("payee"), args.text("payee"), args.has("comment"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only a page of the list is given EXPECT the total and the mark`() {
        // Prepare
        val expected = """{"items":[1],"truncated":true,"shown":1,"total":5}"""

        // Do
        val actual = buildJsonObject { boundedList("items", listOf(JsonPrimitive(1)), total = 5) }.toString()

        // Check
        assertEquals(expected, actual)
    }
}
