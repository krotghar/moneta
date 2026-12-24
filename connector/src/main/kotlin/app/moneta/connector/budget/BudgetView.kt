package app.moneta.connector.budget

import app.moneta.connector.tool.Match
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.normalize
import app.moneta.core.budget.BudgetMonth
import app.moneta.core.budget.BudgetSnapshot
import app.moneta.core.budget.BudgetWarning
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.money.CurrencyCode
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth

/** Расчёт бюджета идёт циклом по месяцам от старта. */
private const val MAX_MONTHS_AHEAD = 60

internal const val UNCATEGORIZED_NAME = "Без категории"

internal class EnvelopeRef(val id: CategoryId, val name: String, val parent: String?)

/** Как выбирать запись в изменяющем вызове: общий хвост описаний. */
internal const val EXACT_NAME =
    "Имя — целиком или id: по части имени ничего не записывается, ошибка покажет подходящее с id. Если по словам " +
        "пользователя вариант из ошибки очевиден, сам повтори с его id и новым request_id; спрашивай, только когда " +
        "вариантов несколько или совпадение сомнительное."

/** [orFail] для записи: единственное совпадение по части имени не берётся. */
internal fun <T> Match<T>.orFailExact(id: (T) -> String, name: (T) -> String): T {
    if (this is Match.Found && !exact) {
        throw ToolError(
            "Ничего не записано: точного имени «${cleanText(query)}» нет. Подходит: «${cleanText(name(item))}» (${id(item)})",
        )
    }
    return orFail()
}

internal fun ToolContext.currentMonth(): YearMonth = today().let { YearMonth(it.year, it.month) }

internal suspend fun ToolContext.readyMonth(month: YearMonth): BudgetSnapshot.Ready {
    val current = currentMonth()
    val ahead = (month.year - current.year) * 12 + month.month.ordinal - current.month.ordinal
    if (ahead > MAX_MONTHS_AHEAD) throw ToolError("Месяц — не дальше чем на $MAX_MONTHS_AHEAD месяцев вперёд")
    return when (val snapshot = budget.observeMonth(month).first()) {
        is BudgetSnapshot.Ready -> snapshot
        is BudgetSnapshot.NotConfigured -> {
            val missing = listOfNotNull(
                "основная валюта".takeIf { snapshot.missingMainCurrency },
                "месяц начала бюджета".takeIf { snapshot.missingStartMonth },
            )
            throw ToolError("Бюджет не настроен: в приложении не выбраны ${missing.joinToString(" и ")}.")
        }
    }
}

/** Месяц, в котором можно менять распределение. */
internal suspend fun ToolContext.activeMonth(month: YearMonth): BudgetMonth.Active =
    when (val result = readyMonth(month).month) {
        is BudgetMonth.Active -> result
        is BudgetMonth.BeforeStart ->
            throw ToolError("Бюджет начинается с ${result.startMonth}; более ранние месяцы — только чтение")
    }

internal fun incomplete(warnings: List<BudgetWarning>, main: CurrencyCode): String? {
    if (warnings.isEmpty()) return null
    val currencies = warnings.map { it.currency.value }.distinct().joinToString()
    return "Цифры неполные: нет курса $currencies к основной валюте ${main.value}, не учтено сумм: ${warnings.size}."
}

internal inline fun <T> guardAmounts(block: () -> T): T = try {
    block()
} catch (_: ArithmeticException) {
    throw ToolError("Сумма слишком большая")
}

internal suspend fun ToolContext.envelopeRefs(): Map<CategoryId, EnvelopeRef> {
    val all = categories.observeCategories().first()
    val names = all.associate { it.id to it.name }
    return all.associate { category ->
        val name = if (category.id == CategoryId.UNCATEGORIZED) UNCATEGORIZED_NAME else cleanText(category.name)
        category.id to EnvelopeRef(category.id, name, category.parentId?.let(names::get)?.let(::cleanText))
    }
}

/** Конверт по имени или id, которому [month] позволяет менять сумму. */
internal suspend fun ToolContext.findEnvelope(text: String, month: BudgetMonth.Active): EnvelopeRef {
    val match = lookup.category(text)
    val service = CategoryId.UNCATEGORIZED
    if ((match is Match.Missing || (match is Match.Found && !match.exact)) &&
        (normalize(text) == normalize(UNCATEGORIZED_NAME) || text.trim().equals(service.value.toString(), ignoreCase = true))
    ) {
        val envelope = month.envelopes.firstOrNull { it.categoryId == service }
        // «Без категории» — конверт, только пока в нём есть свои деньги.
        if (envelope == null || (envelope.allocated.total.isZero && envelope.available.total.amountMinor <= 0)) {
            throw ToolError(
                "«$UNCATEGORIZED_NAME» — не конверт: его минус разбирают, назначая операциям категории.",
            )
        }
        return envelopeRefs().getValue(service)
    }
    val category = match.orFailExact({ it.id.value.toString() }, { it.name })
    val envelope = month.envelopes.firstOrNull { it.categoryId == category.id }
    if (category.archived) {
        if (envelope == null || (envelope.available.total.isZero && envelope.allocated.total.isZero)) {
            throw ToolError("Категория «${cleanText(category.name)}» в архиве, и денег в её конверте нет")
        }
    } else if (envelope == null && category.kind == CategoryKind.INCOME) {
        throw ToolError("«${cleanText(category.name)}» — категория доходов, не конверт")
    }
    return envelopeRefs().getValue(category.id)
}
