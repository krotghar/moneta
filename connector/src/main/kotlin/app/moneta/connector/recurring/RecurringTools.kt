package app.moneta.connector.recurring

import app.moneta.connector.operations.RECORD_DELETED_BEFORE
import app.moneta.connector.operations.RECORD_SAVED_BEFORE
import app.moneta.connector.operations.checkFree
import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.InputBuilder
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.readTool
import app.moneta.connector.tool.writeTool
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.ScheduleChange
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.recurring.lastDate
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.uuid.Uuid

private const val AFTER_RULE = "Сама операция появится, только когда человек нажмёт «Провести» в приложении; метку «ai» она не получит."

private val ToolContext.rules: RecurringOperationRepository get() = get()

private val listRecurring = readTool(
    name = "list_recurring",
    title = "Регулярные платежи",
    description = "Заведённые регулярные платежи, доходы и переводы, ближайшие — первыми. next_date — ближайшая дата, которую ждут " +
        "(может быть просроченной); awaiting — наступившие даты, которые ждут «Провести»: их ещё нет в остатках и бюджете. " +
        "one_time — операция, запланированная один раз на будущую дату. " +
        "Подписки, которые ещё не заведены, ищет get_report с report=subscriptions.",
    input = { flag("include_ended", "Показать и закончившиеся") },
) { args ->
    val view = ruleView()
    val all = rules.observeRecurringOperations().first().map { it to view.nextDue(it) }
    // Проведённая разовая операция уже обычная: среди закончившихся правил ей не место.
    val shown = all.filter { (rule, next) -> next != null || args.flag("include_ended") && !rule.isOneTime }
        .sortedWith(compareBy({ it.second == null }, { it.second }, { it.first.meta.createdAt }))
        .map { it.first }
    buildJsonObject {
        put("as_of", today().toString())
        put("awaiting_total", shown.sumOf { view.awaiting(it).size })
        boundedList("recurring", shown.map(view::json))
    }
}

private fun InputBuilder.details(create: Boolean) {
    val clear = if (create) "" else "; null — убрать"
    text("account", "Счёт: имя целиком или id; у перевода — с какого", required = create)
    amount("amount", "Сумма в валюте счёта", required = create)
    text("to_account", "Только для перевода: на какой счёт, имя целиком или id")
    amount("to_amount", "Только для перевода между валютами: сколько придёт, в валюте to_account")
    text("category", "Категория: имя целиком, «Родитель / Имя» или id$clear")
    text("payee", "Получатель: имя целиком или id; незнакомое имя будет заведено. Для долга — человек$clear")
    flag("new_payee", "Завести нового получателя, хотя есть похожий по имени")
    choice("debt_direction", listOf("given", "received"), "Только для долга: given — даю в долг или возвращаю свой, received — беру или мне возвращают")
    text("comment", "Комментарий$clear")
}

private fun InputBuilder.schedule(create: Boolean) {
    choice("unit", PeriodUnit.entries.map { it.name.lowercase() }, "Единица повтора", required = create)
    integer("step", "Раз в сколько единиц, по умолчанию 1. Каждые две недели — unit=week, step=2")
    list("weekdays", "Только для unit=week: ${WEEKDAYS.keys.joinToString()}. По умолчанию день недели start_date")
    integer("month_day", "Только для unit=month: число месяца, 31 — последний день. По умолчанию число start_date")
    date("start_date", "Первая возможная дата; если она в прошлом, прошедшие даты сразу ждут «Провести»", required = create)
    date("end_date", "Последний возможный день" + if (create) "; без него — бессрочно" else "; null — бессрочно, count тоже снимается")
    integer("count", "Вместо end_date: сколько всего раз, от 2" + if (create) "" else "; null — убрать")
}

private val createRecurring = writeTool(
    name = "create_recurring",
    title = "Новый регулярный платёж",
    description = "Завести регулярный платёж, доход, перевод или долг: аренда каждый месяц, зарплата, подписка раз в год. $AFTER_RULE " +
        "В ответе — правило и ближайшие даты: назови их человеку. Разовую операцию на будущую дату записывает add_operation.",
    destructive = false,
    input = {
        choice("kind", listOf("expense", "income", "transfer", "debt"), "Вид", required = true)
        details(create = true)
        schedule(create = true)
    },
) { args ->
    var newPayee = false
    lateinit var input: RecurringOperationInput
    // Разбор — внутри exists: на повторе параметры не нужны, а получателя из них заводить нельзя.
    val created = createOnce(
        exists = { id ->
            val saved = query { recurringOperationQueries.selectByIdIncludingDeleted(id.toString()).executeAsOneOrNull() != null }
            if (!saved) {
                val draft = RuleDetails(this, args, args.requireChoice("kind"), null).draft()
                val rule = schedule(args, null)
                val (payeeId, isNew) = resolve(draft.payee)
                newPayee = isNew
                input = RecurringOperationInput(draft.build(payeeId), comment(args, null), rule)
            }
            saved
        },
    ) { rules.create(input) }
    val saved = rules.observeRecurringOperation(RecurringOperationId(created.id)).first()
    buildJsonObject {
        if (saved == null) {
            put("id", created.id.toString())
            put("deleted", true)
        } else {
            put("recurring", ruleView().json(saved))
            if (newPayee) put("new_payee", true)
        }
        if (created.repeated) putJsonArray("notes") { add(if (saved == null) RECORD_DELETED_BEFORE else RECORD_SAVED_BEFORE) }
    }
}

private val updateRecurring = writeTool(
    name = "update_recurring",
    title = "Изменить регулярный платёж",
    description = "Изменить регулярный платёж по id из list_recurring. Передавай только то, что меняется. Уже проведённые операции не " +
        "меняются; ждущие «Провести» и будущие пойдут с новыми значениями. Новое расписание действует с завтрашнего дня (а если ждать ещё было нечего — с сегодняшнего), а то, что уже " +
        "ждёт «Провести», остаётся ждать на своих датах с прежними суммой, счётом и категорией: каждая такая дата становится " +
        "отдельной one_time, даты — в kept_awaiting. Лишнюю отменяет disable_recurring. " +
        "dropped_awaiting — даты, которых больше не ждут (что ждут теперь — after.awaiting): скажи о них человеку. Вид (расход, доход, перевод) не меняется: отключи этот и создай новый. " +
        "У one_time из расписания меняется только start_date. Ответ — before и after с ближайшими датами.",
    destructive = true,
    input = {
        text("id", "id из list_recurring", required = true)
        details(create = false)
        schedule(create = false)
    },
) { args ->
    val old = rule(args)
    if (args.changes().isEmpty()) throw ToolError("Не задано, что изменить")
    if (old.isOneTime) {
        listOf("unit", "step", "weekdays", "month_day", "end_date", "count").firstOrNull(args::has)
            ?.let { throw ToolError("Это операция на одну дату: из расписания меняется только start_date, а не «$it»") }
    }
    val before = ruleView()
    if (old.isOneTime && before.nextDue(old) == null) {
        throw ToolError("Эта запланированная операция уже проведена или отменена. Проведённую меняет update_operation, отменённую верни через restore_operation")
    }
    val draft = RuleDetails(this, args, old.details.kind.name.lowercase(), old.details).draft()
    val rule = if (old.isOneTime) old.rule.copy(startDate = args.date("start_date") ?: old.rule.startDate) else schedule(args, old.rule)
    if (old.isOneTime && rule.startDate != old.rule.startDate) checkFree(old.id, rule.startDate)
    val (payeeId, newPayee) = resolve(draft.payee)
    val handled = rules.observeHandled().first()
    val input = RecurringOperationInput(
        draft.build(payeeId), comment(args, old.comment), rule,
        // У одной даты сдвиг ожидания на завтра снял бы её с «Провести».
        if (old.isOneTime && rule != old.rule) null else trackFrom(old, rule, handled, today()),
    )
    val kept = if (old.isOneTime) emptyList() else ScheduleChange.waiting(old, rule, handled, today())
    if (input != old.toInput()) rules.update(old.id, input, keepWaiting = kept)
    val saved = checkNotNull(rules.observeRecurringOperation(old.id).first())
    buildJsonObject {
        put("before", before.json(old))
        val after = ruleView()
        put("after", after.json(saved))
        val dropped = before.awaiting(old) - after.awaiting(saved).toSet() - kept.toSet()
        if (kept.isNotEmpty()) {
            put("kept_awaiting_count", kept.size)
            putJsonArray("kept_awaiting") { kept.take(MAX_AWAITING).forEach { add(it.toString()) } }
        }
        if (dropped.isNotEmpty()) {
            put("dropped_awaiting_count", dropped.size)
            putJsonArray("dropped_awaiting") { dropped.take(MAX_AWAITING).forEach { add(it.toString()) } }
        }
        if (newPayee) put("new_payee", true)
        if (input == old.toInput()) put("unchanged", true)
    }
}

private val disableRecurring = writeTool(
    name = "disable_recurring",
    title = "Отключить регулярный платёж",
    description = "Отключить регулярный платёж по id из list_recurring: новых дат не будет. По умолчанию — уже с сегодняшнего дня; " +
        "end_date — последний день, за который платёж ещё ждут. Проведённые операции остаются. Более ранние даты, которые ждут " +
        "«Провести», тоже остаются (awaiting в ответе): их проводит или пропускает человек в приложении. one_time отменяется целиком. " +
        "Вернуть платёж — update_recurring с прежним end_date или count из before, а если окончания не было — с end_date=null; " +
        "даты, прошедшие с отключения, станут ждать «Провести». Ответ — before и after.",
    destructive = true,
    input = {
        text("id", "id из list_recurring", required = true)
        date("end_date", "Последний день действия; по умолчанию вчера")
    },
) { args ->
    val old = rule(args)
    val view = ruleView()
    if (view.nextDue(old) == null) throw ToolError("Платёж уже закончился, новых дат нет")
    if (old.isOneTime) {
        if (args.date("end_date") != null) throw ToolError("Это операция на одну дату: end_date для неё не нужен")
        rules.skip(old.id, old.rule.startDate)
    } else {
        val end = args.date("end_date") ?: today().minus(1, DateTimeUnit.DAY)
        old.rule.lastDate()?.let { last ->
            if (last <= end) throw ToolError("Платёж и так заканчивается $last; оставшиеся даты ждут «Провести» в приложении")
        }
        rules.update(old.id, old.endingOn(end))
    }
    val saved = checkNotNull(rules.observeRecurringOperation(old.id).first())
    buildJsonObject {
        put("before", view.json(old))
        put("after", ruleView().json(saved))
    }
}

/** Правило не может закончиться раньше начала: тогда оно кончается первым днём, а ждать начинает после него. */
private fun RecurringOperation.endingOn(end: LocalDate): RecurringOperationInput {
    val input = toInput()
    if (end >= rule.startDate) return input.copy(rule = rule.copy(endDate = end, count = null))
    val after = rule.startDate.plus(1, DateTimeUnit.DAY)
    return input.copy(rule = rule.copy(endDate = rule.startDate, count = null), trackFrom = maxOf(trackFrom ?: after, after))
}

/** Как `ScheduleChange.trackFrom`, но правило, отключённое до начала, возвращается вместе со своим сдвигом. */
private fun trackFrom(old: RecurringOperation, new: RecurrenceRule, handled: Set<OccurrenceKey>, today: LocalDate): LocalDate? {
    val start = old.rule.startDate
    val neverBegan = OccurrenceKey(old.id, start) !in handled && old.rule.endDate == start && old.trackFrom == start.plus(1, DateTimeUnit.DAY)
    return ScheduleChange.trackFrom(if (neverBegan && new.endDate != old.rule.endDate) old.copy(trackFrom = null) else old, new, handled, today)
}

private fun Args.changes(): List<String> = CHANGEABLE.filter(::has)

private val CHANGEABLE = InputBuilder().apply {
    details(create = false)
    schedule(create = false)
}.build().properties.orEmpty().keys.toList()

private suspend fun ToolContext.rule(args: Args): RecurringOperation {
    val id = Uuid.parseOrNull(args.requireText("id").trim()) ?: throw ToolError("id — из ответа list_recurring")
    return rules.observeRecurringOperation(RecurringOperationId(id)).first()
        ?: throw ToolError("Нет регулярного платежа с таким id; список — list_recurring с include_ended=true")
}

private fun comment(args: Args, old: String?): String? = if (args.has("comment")) args.text("comment")?.trim() else old

/** Id получателя и признак, что он только что заведён. */
private suspend fun ToolContext.resolve(choice: PayeeChoice): Pair<PayeeId?, Boolean> = when (choice) {
    is PayeeChoice.Known -> choice.id to false
    is PayeeChoice.New -> payees.create(choice.name) to true
}

/** Инструменты регулярных операций (A5). */
internal val recurringTools: List<ConnectorTool> = listOf(listRecurring, createRecurring, updateRecurring, disableRecurring)
