package app.moneta.connector.analytics

import app.moneta.connector.tool.Candidate
import app.moneta.connector.tool.Noun
import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.match
import app.moneta.connector.tool.money
import app.moneta.connector.tool.readTool
import app.moneta.core.model.debt.DebtLedger
import app.moneta.core.model.debt.DebtPerson
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.rates.Conversion
import app.moneta.core.rates.RateConverter
import app.moneta.core.rates.RatesCalendar
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.abs

private val PERSON = Noun("людей", "человека с долгами", "Человек", "в архиве")

internal val listDebts = readTool(
    name = "list_debts",
    title = "Долги",
    description = "Долги между семьёй и людьми на сегодня: кто должен вам (owed_to_you) и кому должны вы (you_owe), по человеку и валюте. " +
        "Итоги — в основной валюте по сегодняшнему курсу. С person — история долгов одного человека, новые сверху, с остатком после " +
        "каждой операции. Кредиты банков сюда не входят, они — счета в list_accounts.",
    input = { text("person", "Человек: имя или id; без него — все") },
) { args ->
    val day = today()
    val debts = operations.observeOperations(OperationFilter(kind = OperationKind.DEBT)).first()
    val currencies = accounts.observeAccounts().first().associate { it.id to it.currency }
    val people = DebtLedger.people(debts, currencies, payees.observePayees().first(), day)
    val query = args.text("person")
    if (query != null) {
        val person = match(query, PERSON, people.map { Candidate(it, it.payeeId.value.toString(), it.name) }).orFail()
        val rows = DebtLedger.history(debts, currencies, person.payeeId).map { row ->
            buildJsonObject {
                put("id", row.operationId.value.toString())
                put("date", row.date.toString())
                if (row.date > day) put("planned", true)
                put("direction", if (row.direction == DebtDirection.GIVEN) "given" else "received")
                put("amount", money(Money(row.amountMinor, row.currency)))
                put("balance_after", money(Money(row.saldoAfterMinor, row.currency)))
                row.comment?.let { put("comment", cleanText(it)) }
            }
        }
        return@readTool buildJsonObject {
            put("as_of", day.toString())
            person(person)
            boundedList("operations", rows)
        }
    }

    val main = settings.observeBudgetSettings().first().mainCurrency ?: RatesCalendar.AMD
    val rates = get<RateConverter>().table(currencies.values.toSet() + main, day)
    val missing = sortedSetOf<String>()
    fun total(sign: Int): Money = people.flatMap { it.balances }
        .filter { it.saldoMinor.compareTo(0) == sign }
        .fold(Money.zero(main)) { sum, balance ->
            when (val converted = rates.convert(Money(abs(balance.saldoMinor), balance.currency), main, day)) {
                is Conversion.Converted -> sum + converted.result
                is Conversion.MissingRate -> sum.also { missing += converted.currency.value }
            }
        }
    val owed = total(1)
    val owe = total(-1)
    buildJsonObject {
        put("as_of", day.toString())
        put("owed_to_you", money(owed))
        put("you_owe", money(owe))
        if (missing.isNotEmpty()) {
            put("incomplete", "Итоги неполные: нет курса ${missing.joinToString()}, эти долги в них не вошли. Скажи об этом человеку.")
        }
        boundedList("people", people.sortedBy { it.settled }.map { buildJsonObject { person(it) } })
    }
}

private fun JsonObjectBuilder.person(person: DebtPerson) {
    put("id", person.payeeId.value.toString())
    put("person", cleanText(person.name))
    put("last_date", person.lastDate.toString())
    if (person.settled) {
        put("settled", true)
        return
    }
    putJsonArray("balances") {
        person.balances.filter { it.saldoMinor != 0L }.forEach { balance ->
            fun amount(minor: Long) = money(Money(minor, balance.currency))
            addJsonObject {
                put(if (balance.saldoMinor > 0) "owes_you" else "you_owe", amount(abs(balance.saldoMinor)))
                balance.since?.let { put("since", it.toString()) }
                if (balance.returnedMinor > 0) {
                    put("borrowed", amount(balance.lentMinor))
                    put("returned", amount(balance.returnedMinor))
                }
            }
        }
    }
}
