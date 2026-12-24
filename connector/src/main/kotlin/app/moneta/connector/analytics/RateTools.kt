package app.moneta.connector.analytics

import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.money
import app.moneta.connector.tool.readTool
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.money.Money
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private val ONE = FixedDecimal.parse("1")

internal val getRates = readTool(
    name = "get_rates",
    title = "Курс валюты",
    description = "Курс валюты на дату и пересчёт суммы — теми же официальными курсами, что в приложении. В выходной берётся последний " +
        "рабочий день: дата курса — в rates. Курс банка при оплате картой другой. Есть курсы только тех валют, что нужны семье.",
    input = {
        text("currency", "Код валюты, например USD", required = true)
        text("to", "В какую валюту; по умолчанию основная валюта семьи")
        amount("amount", "Сколько пересчитать, в currency; без него — только курс")
        date("date", "На какую дату; по умолчанию сегодня")
    },
) { args ->
    val source = currency(args.requireText("currency"))
    val target = args.text("to")?.let(::currency) ?: settings.observeBudgetSettings().first().mainCurrency ?: RatesCalendar.AMD
    if (source == target) throw ToolError("currency и to — одна валюта ${source.value}: задай другую в to")
    val date = args.date("date") ?: today()
    if (date > today()) throw ToolError("Курсов на будущее нет: сегодня ${today()}")
    val amount = args.amount("amount", source)
    val conversion = try {
        get<RateConverter>().convert(amount ?: Money.ofDecimal("1", source), target, date)
    } catch (_: ArithmeticException) {
        throw ToolError("Сумма слишком большая")
    }
    when (conversion) {
        is Conversion.MissingRate -> throw ToolError("Нет курса ${conversion.currency.value} на $date и раньше: пересчитать нельзя")
        is Conversion.Converted -> buildJsonObject {
            fun drams(currency: CurrencyCode) = conversion.rates.firstOrNull { it.base == currency }?.rate ?: ONE
            val rate = FixedDecimal.ofRatio(drams(source).scaled, drams(target).scaled)
            put("date", date.toString())
            put("rate", "1 ${source.value} = ${rate.toPlainString()} ${target.value}")
            if (amount != null) {
                put("amount", money(amount))
                put("result", money(conversion.result))
            }
            putJsonArray("rates") {
                conversion.rates.forEach { stored ->
                    addJsonObject {
                        put("currency", stored.base.value)
                        put("in_${stored.quote.value}", stored.rate.toPlainString())
                        put("date", stored.date.toString())
                        put("source", stored.source.name.lowercase())
                    }
                }
            }
        }
    }
}

private fun currency(text: String): CurrencyCode =
    text.trim().uppercase().takeIf { it.length == 3 && it.all { char -> char in 'A'..'Z' } }?.let(::CurrencyCode)
        ?: throw ToolError("Валюта — трёхбуквенный код, например USD")
