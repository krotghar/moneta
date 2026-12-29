package app.moneta.connector.operations

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.InputBuilder
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.WriteContext
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.money
import app.moneta.connector.tool.normalize
import app.moneta.connector.tool.writeTool
import app.moneta.core.database.repository.livePostings
import app.moneta.core.database.repository.occurrencesOf
import app.moneta.core.database.repository.postedOperations
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.operation.payeeId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.OccurrenceState
import app.moneta.core.model.recurring.OneTimePlan
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.isOneTime
import app.moneta.core.model.repository.DeletedOperation
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.uuid.Uuid

private const val EXACT_NAMES =
    "Имена счёта, категории, получателя, метки и цели — целиком или id. Вернулись варианты: если по словам пользователя " +
        "очевиден один — сам повтори вызов с его id; несколько подходят или совпадение сомнительное — переспроси."

private const val ADD_DESCRIPTION =
    "Записать в семейный бюджет одну операцию: расход, доход, перевод между счетами или долг. Зови, когда пользователь просит " +
        "добавить, записать, внести трату, поступление, перевод или долг. Одна операция — один вызов; несколько покупок — " +
        "несколько вызовов с разными request_id. Запись сразу попадает в бюджет семьи: после вызова покажи сумму, счёт, " +
        "категорию, конверт с остатком и дату из ответа. Счёт, сумму и направление не угадывай: если пользователь их не назвал " +
        "и по разговору не ясно — спроси. $EXACT_NAMES " +
        "Дата в будущем — операция запланируется: до «Провести» в приложении её нет в остатках. Ошиблись — исправь через " +
        "update_operation или delete_operation по id из ответа, а не второй записью. Если ответа не было, повтори вызов с тем же " +
        "request_id: дубля не будет. request_id — случайный, не осмысленное слово, новый на каждую операцию: с уже использованным " +
        "новая операция не запишется."

private const val UPDATE_DESCRIPTION =
    "Изменить одну операцию: только переданные поля, остальные останутся. Зови, когда пользователь просит исправить сумму, дату, " +
        "счёт, категорию, получателя, комментарий или метки. id бери из ответа add_operation или search_operations; если под " +
        "описание подходит несколько операций — спроси, какую. $EXACT_NAMES " +
        "В ответе changed — «было» и «стало»: покажи их пользователю, по «было» можно вернуть прежнее. Пустая строка или null " +
        "очищает category, payee, comment, goal, original_amount; у tags — []. Дата в будущем превращает операцию в " +
        "запланированную: метки, цель и исходная сумма пропадут; у проведённого платежа такая дата — ошибка. Запланированную проводит только переданная date не позже " +
        "сегодняшней, id при этом меняется. Если ответа не было, проверь операцию через search_operations, " +
        "прежде чем повторять."

private const val DELETE_DESCRIPTION =
    "Удалить одну операцию (или отменить запланированную). Обратимо: restore_operation с тем же id вернёт её. Зови только по явной " +
        "просьбе пользователя и только для операции, которую он назвал; подходит несколько — спроси, какую. Массового удаления " +
        "нет: для нескольких операций перечисли их пользователю и удаляй по одной после его согласия."

private const val RESTORE_IMPOSSIBLE =
    "Операцию с тех пор изменили: вернуть её нельзя, создай новую"

private const val RESTORE_DESCRIPTION =
    "Вернуть удалённую операцию с прежними суммой, датой и метками. id — из ответа delete_operation или из search_operations " +
        "со status=deleted. Если её платёж уже провели другой операцией, она не вернётся: в ответе останется status=deleted, причина — " +
        "в notes."

private val KINDS = OperationKind.entries.map { it.label }
private val DIRECTIONS = listOf("given", "received")

private fun InputBuilder.newRecordFlags() {
    flag("new_payee", "true — завести нового получателя, хотя есть похожий. Только если пользователь имел в виду другого получателя")
    flag("new_tags", "true — завести новые метки из tags, хотя есть похожие. Только если пользователь имел в виду другие метки")
}

private val addOperation = writeTool(
    name = "add_operation",
    title = "Записать операцию",
    description = ADD_DESCRIPTION,
    destructive = false,
    input = {
        choice(
            "kind", KINDS,
            "expense — расход; income — доход или возврат покупки; transfer — перевод между своими счетами; " +
                "debt — дал или взял в долг, вернул или вернули",
            required = true,
        )
        text("account", "Счёт: имя или id из list_accounts. Для перевода — откуда", required = true)
        amount(
            "amount",
            "Сумма в основных единицах валюты счёта, больше нуля: \"1200\" или \"1200.50\". Можно не передавать, только если " +
                "покупка в другой валюте и списанная сумма неизвестна",
        )
        text("to_account", "Только для перевода: куда")
        amount("to_amount", "Только для перевода между счетами в разных валютах: сколько пришло, в валюте счёта-получателя")
        text(
            "category",
            "Категория: имя, «Родитель / Имя» или id из list_categories. Для дохода категория расхода означает возврат в её " +
                "конверт. У перевода из бюджета на счёт вне бюджета это конверт, откуда взять деньги: без неё они берутся из " +
                "«Свободно» (кроме платежа по кредиту: он останется «Без категории»). Не уверен — не передавай и скажи пользователю",
        )
        text("payee", "Кому или от кого: магазин, человек. Для долга обязателен — с кем долг, имя в именительном падеже")
        choice(
            "debt_direction", DIRECTIONS,
            "Только для долга: given — деньги ушли (дал в долг или вернул свой долг); received — деньги пришли (взял в долг " +
                "или мне вернули)",
        )
        date("date", "Дата операции. Сегодня — не передавай: возьмётся сегодняшняя дата по Еревану")
        amount(
            "original_amount",
            "Сумма покупки в её валюте, если она не совпадает с валютой счёта; только вместе с original_currency",
        )
        text("original_currency", "Валюта покупки: код, например USD")
        text("comment", "Комментарий")
        list("tags", "Метки, только если пользователь о них просил. Метку «ai» сервер ставит сам")
        text(
            "goal",
            "Цель накоплений счёта вне бюджета: имя или id из list_goals, \"none\" — не относить. По умолчанию единственная " +
                "открытая цель счёта",
        )
        newRecordFlags()
    },
) { args ->
    var prepared: Prepared? = null
    // Повтор уже сохранённой операции параметры не разбирает: после переименования категории или архивации счёта он ответил
    // бы ошибкой, и операцию записали бы второй раз. Всё новое заводится в exists, до того как задан id самой записи.
    val created = createOnce(exists = { id -> isStored(id) || run { prepared = prepare(args); false } }) {
        val new = checkNotNull(prepared)
        if (new.input.date > today()) {
            recurring.create(OneTimePlan.input(new.input))
        } else {
            val id = operations.create(new.input)
            new.goal?.goal?.let { goals.link(id, new.input.date, it.id) }
        }
    }
    addResponse(created.id, prepared, created.repeated)
}

/** Проверенная новая операция; получатель и метки уже заведены. */
private class Prepared(val input: OperationInput, val goal: GoalPlan?, val notes: List<String>, val created: List<String>)

private suspend fun WriteContext.prepare(args: Args): Prepared {
    val draft = newDraft(args)
    val future = draft.date > today()
    val goal = if (future) null else newGoal(args, draft)
    val refs = applyRefs(planRefs(args, draft.kind, withTags = !future))
    val lost = if (future) {
        notKept(args.tagNames(), draft.original?.let(::money), args.goalName()?.let { "цель «${cleanText(it)}»" })
    } else {
        null
    }
    return Prepared(
        draft.toInput(refs.payeeId, if (future) emptySet() else refs.tagIds + aiTag()),
        goal,
        listOfNotNull(lost?.let { "Не сохранено: $it" }, goal?.note),
        refs.created,
    )
}

private fun Args.tagNames() = list("tags").orEmpty().filterNot { normalize(it) == AI_TAG }.map(::cleanText)

/** Чего у запланированной операции не будет; `null` — терять нечего. */
private fun notKept(tags: List<String>, original: String?, goal: String?): String? = listOfNotNull(
    tags.takeIf { it.isNotEmpty() }?.joinToString(prefix = "метки ") { "«$it»" },
    original?.let { "исходная сумма $it" },
    goal,
).joinToString("; ").ifEmpty { null }

/** Ветка — по тому, что лежит под [id], а не по дате из параметров: к повтору дата могла наступить, а операцию — провести. */
private suspend fun ToolContext.addResponse(id: Uuid, prepared: Prepared?, repeated: Boolean): JsonObject {
    val stored = stored(id)
    val (shown, note) = when (stored) {
        is Stored.Posted -> shownOf(stored(stored.operationId.value)) to "Запланированная операция проведена, id изменился"
        is Stored.Deleted, is Stored.Skipped -> shownOf(stored) to "Операцию уже удалили. Вернуть — restore_operation"
        else -> shownOf(stored) to null
    }
    val directory = directory()
    if (shown == null) {
        return buildJsonObject {
            put("id", id.toString())
            put("status", if (stored is Stored.Repeating) PLANNED else DELETED)
            putJsonArray("notes") {
                add(savedBefore((stored as? Stored.Repeating)?.let { it.rule.asOperation(it.rule.rule.startDate) }, directory))
                if (stored is Stored.Repeating) add("Теперь это регулярный платёж: смотри list_recurring")
            }
        }
    }
    val place = placeOf(shown)
    return operationResponse(
        shown,
        place,
        notes = listOfNotNull(savedBefore(shown.operation, directory).takeIf { repeated }, note) +
            stateNotes(stored, shown, place, directory, estimated = null) + prepared?.notes.orEmpty(),
        created = prepared?.created.orEmpty(),
        previousId = id.takeIf { stored is Stored.Posted },
        directory = directory,
    )
}

/** С тем же `request_id` могли прислать и другую операцию: память о параметрах живёт сутки и до перезапуска. */
private fun savedBefore(operation: Operation?, directory: Directory): String {
    val what = operation?.let {
        " (${it.date}, ${money(directory.money(it.details.primaryAccountId(), it.details.amountMinor()))})"
    }.orEmpty()
    return "Операция по этому request_id уже записана$what, второй раз не записана. Если это повтор того же вызова — всё в " +
        "порядке, больше ничего не делай. Новый request_id нужен, только если пользователь просил другую операцию"
}

/** Что пользователю надо знать о записанной операции; [estimated] `null` — судить по источнику суммы в базе. */
private fun stateNotes(
    stored: Stored?,
    shown: Shown,
    place: BudgetPlace?,
    directory: Directory,
    estimated: Boolean?,
): List<String> = listOfNotNull(
    if (stored is Stored.Planned) {
        "Запланировано на ${stored.date}: до «Провести» в приложении операции нет в остатках и бюджете. Меток (и «ai») у неё нет. " +
            "Она видна в list_recurring (one_time): перенести — update_operation, отменить — delete_operation"
    } else {
        null
    },
    if (estimated ?: ("amount_estimated" in directory.fieldsOf(shown, fullComment = false))) {
        val currency = directory.accounts.getValue(shown.operation.details.primaryAccountId()).currency
        "Сумма в ${currency.value} — оценка по курсу на ${shown.operation.date}, банк мог списать иначе. Скажи об этом " +
            "пользователю; точную сумму поправь через update_operation"
    } else {
        null
    },
    "Без категории: операция попадёт в «Без категории»".takeIf { place == BudgetPlace.Envelope(CategoryId.UNCATEGORIZED) },
)

private val EDITABLE = listOf(
    "kind", "account", "amount", "to_account", "to_amount", "category", "payee", "debt_direction", "date", "original_amount",
    "original_currency", "comment", "tags", "goal",
)

private const val UNCHANGED = "Уже так, изменений нет"

private val updateOperation = writeTool(
    name = "update_operation",
    title = "Изменить операцию",
    description = UPDATE_DESCRIPTION,
    destructive = true,
    input = {
        text("id", "Id операции", required = true)
        choice("kind", KINDS, "Новый вид: между expense, income и transfer. Долг в другой вид не превратить")
        text("account", "Новый счёт: имя или id из list_accounts. Для перевода — откуда")
        amount(
            "amount",
            "Новая сумма в основных единицах валюты счёта, больше нуля: \"1200\" или \"1200.50\". Обязательна, если меняется " +
                "валюта счёта. У перевода между валютами — вместе с to_amount",
        )
        text("to_account", "Новый счёт зачисления, только для перевода")
        amount("to_amount", "Новая сумма зачисления, только для перевода между счетами в разных валютах, в валюте счёта-получателя")
        text(
            "category",
            "Новая категория: имя, «Родитель / Имя» или id из list_categories. Для дохода категория расхода означает возврат в " +
                "её конверт. Пустая — без категории (у перевода вне бюджета — деньги из «Свободно», " +
                "кроме платежа по кредиту)",
        )
        text("payee", "Новый получатель. Пустой — убрать; у долга убрать нельзя")
        choice("debt_direction", DIRECTIONS, "Новое направление, только для долга: given — деньги ушли; received — деньги пришли")
        date("date", "Новая дата операции")
        amount(
            "original_amount",
            "Новая сумма покупки в её валюте. Пустая — убрать исходную сумму и валюту, amount останется",
        )
        text("original_currency", "Новая валюта покупки: код, например USD")
        text("comment", "Новый комментарий. Пустой — убрать")
        list("tags", "Новый полный список меток вместо прежнего (не добавление); [] — убрать все. Метка «ai» сохраняется")
        text("goal", "Новая цель накоплений: имя или id из list_goals. \"none\" или пустая — не относить к цели")
        newRecordFlags()
    },
) { args ->
    val (id, stored) = requireStored(args)
    if (EDITABLE.none(args::has)) throw ToolError("Не названо ни одного поля для изменения")
    when (stored) {
        is Stored.Live -> editLive(args, stored.operation)
        is Stored.Planned -> editPlanned(args, stored)
        is Stored.Deleted, is Stored.Skipped -> throw ToolError("Операция удалена. Сначала верни её через restore_operation")
        is Stored.Posted -> throw ToolError("Запланированная операция уже проведена: её id — ${stored.operationId.value}")
        is Stored.Repeating, Stored.RuleDeleted -> error("requireStored refuses $id")
    }
}

private fun Operation.input() = OperationInput(date, details, comment, tagIds)

/** Ввод без новых записей; `null` — получателя или метку придётся завести, значит правка есть. */
private fun OperationDraft.inputWith(plan: RefsPlan): OperationInput? {
    if (!plan.createsNothing) return null
    val payeeId = (plan.payee as? Ref.Existing)?.id
    return toInput(payeeId, plan.tags.mapNotNullTo(mutableSetOf()) { (it as? Ref.Existing)?.id })
}

private suspend fun WriteContext.editLive(args: Args, operation: Operation): JsonObject {
    val before = directory()
    val was = before.fieldsOf(shownOf(Stored.Live(operation))!!, fullComment = true)
    val draft = editedDraft(args, operation.input())
    // Проведённая из правила осталась бы операцией: деньги вернулись бы на счёт до новой даты.
    if (draft.date > today() && draft.date != operation.date && operation.recurringOperationId != null) {
        throw ToolError("Это проведённый платёж: его дата — не позже сегодняшней")
    }
    val plans = draft.date > today() && operation.recurringOperationId == null
    val linked = goals.goalOf(operation.id)
    val goal = if (args.has("goal") && !plans) namedGoal(args, draft) else null
    val liveTags = operation.tagIds.filterTo(mutableSetOf()) { it in before.tags }
    val refsPlan = planRefs(
        args, draft.kind, CurrentRefs(operation.details.payeeId(), operation.tagIds), withTags = !plans || !args.has("tags"),
    )
    val unchanged = draft.inputWith(refsPlan) == operation.input().copy(tagIds = liveTags) &&
        (goal == null || goal.goal?.id == linked) && !(plans && (args.has("tags") || args.has("goal")))
    if (unchanged) return unchangedResponse(Stored.Live(operation), was)

    val refs = applyRefs(refsPlan)
    val input = draft.toInput(refs.payeeId, refs.tagIds)
    val notes = mutableListOf<String>()
    if (plans) {
        recurring.plan(operation.id, input)
        val tags = liveTags.map { cleanText(before.tags.getValue(it).name) } + args.tagNames()
        val original = draft.original ?: originalOf(operation.details).first
        val goalLost = before.goal(operation)?.let { "связь с целью «${cleanText(it.name)}»" }
            ?: args.goalName()?.let { "цель «${cleanText(it)}»" }
        notKept(tags.distinctBy(::normalize), original?.let(::money), goalLost)?.let { notes += "Потеряны: $it" }
    } else {
        operations.update(operation.id, input)
        if (goal != null && goal.goal?.id != linked) goals.link(operation.id, input.date, goal.goal?.id)
        if (input.date > today()) notes += "До этой даты операция не входит в остатки"
    }
    val stored = stored(operation.id.value)
    val shown = checkNotNull(shownOf(stored))
    val directory = directory()
    val place = placeOf(shown)
    if (operation.reconciled && !shown.operation.reconciled) notes += "Отметка «сверено» снята"
    val lostGoal = before.goal(operation)
    if (!plans && goal == null && lostGoal != null && directory.goal(shown.operation) == null) {
        notes += "Операция больше не меняет цель «${cleanText(lostGoal.name)}»"
    }
    return operationResponse(
        shown, place, stateNotes(stored, shown, place, directory, draft.estimated && !plans) + notes, refs.created, was,
        directory = directory,
    )
}

private suspend fun WriteContext.editPlanned(args: Args, planned: Stored.Planned): JsonObject {
    val current = planned.rule.asOperation(planned.date)
    val was = directory().fieldsOf(shownOf(planned)!!, fullComment = true)
    // Проводит только названная дата: правка комментария просроченной не должна молча менять остатки и id.
    val waits = args.date("date")?.let { it > today() } ?: true
    val notHeld = !args.list("tags").isNullOrEmpty() || args.goalName() != null ||
        listOf("original_amount", "original_currency").any { args.text(it) != null }
    if (waits && notHeld) throw ToolError("У запланированной операции нет меток, цели и исходной суммы")
    val draft = editedDraft(args, current.input())
    if (waits && draft.date != planned.date) checkFree(planned.rule.id, draft.date)
    val goal = if (waits) null else newGoal(args, draft)
    val refsPlan = planRefs(args, draft.kind, CurrentRefs(current.details.payeeId(), emptySet()), withTags = !waits)
    if (waits && draft.inputWith(refsPlan) == current.input()) return unchangedResponse(planned, was)

    val refs = applyRefs(refsPlan)
    val input = draft.toInput(refs.payeeId, refs.tagIds)
    val notes = mutableListOf<String>()
    val newId = if (waits) {
        recurring.update(planned.rule.id, OneTimePlan.input(input))
        planned.rule.id.value
    } else {
        val id = recurring.post(planned.rule.id, planned.date, input)
        goal?.goal?.let { goals.link(id, input.date, it.id) }
        notes += "Операция проведена: её id теперь ${id.value}, прежний больше не действует"
        notes += listOfNotNull(goal?.note)
        id.value
    }
    val stored = stored(newId)
    val shown = checkNotNull(shownOf(stored))
    val directory = directory()
    val place = placeOf(shown)
    return operationResponse(
        shown, place, stateNotes(stored, shown, place, directory, draft.estimated) + notes, refs.created, was,
        previousId = planned.rule.id.value.takeIf { it != newId }, directory = directory,
    )
}

/** На уже обработанной дате правило сразу перестало бы ждать: запланированная операция молча пропала бы. */
internal suspend fun ToolContext.checkFree(ruleId: RecurringOperationId, date: LocalDate) {
    if (OccurrenceKey(ruleId, date) !in recurring.observeHandled().first()) return
    val posted = postedOccurrences(ruleId).firstOrNull { it.date == date }
    throw ToolError(
        if (posted != null) {
            "На $date этот платёж уже проведён операцией ${posted.operationId.value}: выбери другую дату или поправь ту операцию"
        } else {
            "На $date этот платёж уже отменён: выбери другую дату"
        },
    )
}

private suspend fun ToolContext.unchangedResponse(stored: Stored, was: Map<String, Field>): JsonObject {
    val shown = checkNotNull(shownOf(stored))
    return operationResponse(shown, placeOf(shown), listOf(UNCHANGED), was = was)
}

private val deleteOperation = writeTool(
    name = "delete_operation",
    title = "Удалить операцию",
    description = DELETE_DESCRIPTION,
    destructive = true,
    input = { text("id", "Id операции из ответа add_operation или search_operations", required = true) },
) { args ->
    val (id, stored) = requireStored(args)
    when (stored) {
        is Stored.Live -> {
            // Место в бюджете есть только у живой операции, остаток нужен уже без неё.
            val place = placeOf(checkNotNull(shownOf(stored)))
            val occurrences = operations.deleteAll(setOf(stored.operation.id)).single().occurrences
            val handled = recurring.observeHandled().first()
            val waits = stored.operation.recurringOperationId.takeIf { occurrences.none(handled::contains) }
            stateResponse(id, place, waits?.let { waitsAgain(it) }, goalChanged = true)
        }
        is Stored.Planned -> {
            recurring.skip(stored.rule.id, stored.date)
            stateResponse(id, null)
        }
        is Stored.Deleted, is Stored.Skipped -> stateResponse(id, null, "Уже удалена")
        is Stored.Posted -> throw ToolError("Уже проведена: удаляй операцию ${stored.operationId.value}")
        is Stored.Repeating, Stored.RuleDeleted -> error("requireStored refuses it")
    }
}

private val restoreOperation = writeTool(
    name = "restore_operation",
    title = "Вернуть операцию",
    description = RESTORE_DESCRIPTION,
    destructive = false,
    input = { text("id", "Id удалённой операции", required = true) },
) { args ->
    val (id, stored) = requireStored(args)
    when (stored) {
        is Stored.Live, is Stored.Planned -> stateResponse(id, placeOf(checkNotNull(shownOf(stored))), "Операция не удалена")
        is Stored.Deleted -> restoreDeleted(stored.operation)
        is Stored.Skipped -> {
            recurring.unskip(stored.rule.id, stored.date)
            stateResponse(id, null)
        }
        is Stored.Posted -> throw ToolError("Запланированная операция уже проведена: её id — ${stored.operationId.value}")
        is Stored.Repeating, Stored.RuleDeleted -> error("requireStored refuses it")
    }
}

/** Операция целиком в том виде, в каком она лежит после действия. */
private suspend fun ToolContext.stateResponse(
    id: Uuid,
    place: BudgetPlace?,
    note: String? = null,
    goalChanged: Boolean = false,
): JsonObject {
    val shown = checkNotNull(shownOf(stored(id)))
    val directory = directory()
    val goal = if (goalChanged && shown.operation.date <= today()) directory.goal(shown.operation) else null
    return operationResponse(
        shown, place, listOfNotNull(note, goal?.let { "Накопленное в цели «${cleanText(it.name)}» изменилось" }), directory = directory,
    )
}

private class Occurrence(val date: LocalDate, val operationId: OperationId)

/**
 * Платёж могли провести ещё раз, и возврат удвоил бы его: проверка и возврат — одной транзакцией. Отказ — обычный ответ, а не
 * ошибка: так повтор с тем же `request_id` вернёт его же, даже если вторую операцию потом удалили.
 */
private suspend fun ToolContext.restoreDeleted(operation: Operation): JsonObject {
    val id = operation.id.value
    val occurrences = occurrencesToCheck(operation)
    if (operations.restoreAll(listOf(DeletedOperation(operation, occurrences))).isEmpty()) {
        val another = livePosting(occurrences) ?: throw ToolError(RESTORE_IMPOSSIBLE)
        return stateResponse(id, null, postedAgain(another))
    }
    return stateResponse(id, placeOf(checkNotNull(shownOf(stored(id)))), restoredNote(operation), goalChanged = true)
}

/** Разовый платёж один на все даты, на которые его переносили. */
private suspend fun ToolContext.occurrencesToCheck(operation: Operation): List<OccurrenceKey> {
    val ruleId = operation.recurringOperationId ?: return emptyList()
    if (recurring.observeRecurringOperation(ruleId).first()?.isOneTime != true) return query { occurrencesOf(operation) }
    return query { syncQueries.allRecurringOccurrences().executeAsList() }
        .filter { it.recurring_operation_id == ruleId.value.toString() }.map { OccurrenceKey(ruleId, it.date.toLocalDate()) }
}

private suspend fun ToolContext.livePosting(occurrences: List<OccurrenceKey>): Operation? {
    val live = query { livePostings(occurrences.mapTo(mutableSetOf()) { it.recurringOperationId.value.toString() }) }
    return occurrences.firstNotNullOfOrNull { live[it]?.firstOrNull() }?.let { operations.observeOperation(it).first() }
}

private suspend fun ToolContext.postedAgain(operation: Operation): String {
    val sum = money(directory().money(operation.details.primaryAccountId(), operation.details.amountMinor()))
    return "Операция не возвращена. Этот платёж уже провели заново: операция ${operation.id.value}, ${operation.date}, $sum. Возврат создал бы дубль"
}

/** Что сказать о платеже возвращённой операции: её платёж больше не ждёт, но правило могло уйти на другую дату. */
private suspend fun ToolContext.restoredNote(operation: Operation): String? {
    val ruleId = operation.recurringOperationId ?: return null
    (stored(ruleId.value) as? Stored.Planned)?.let {
        return "Этот же платёж ещё ждёт «Провести» на ${it.date}: если он уже не нужен, удали операцию ${ruleId.value}"
    }
    if (postedOccurrences(ruleId).any { it.operationId == operation.id }) return null
    return "Проверь, не проведён ли этот платёж ещё раз"
}

/** После удаления проведённой операции её платёж снова ждёт; `null` — правило удалено или само отменено. */
private suspend fun ToolContext.waitsAgain(ruleId: RecurringOperationId): String? = when (val rule = stored(ruleId.value)) {
    is Stored.Planned -> "Она проведена из запланированной операции ${ruleId.value}: та снова ждёт «Провести» на ${rule.date}. " +
        "Если платёж не нужен совсем, удали и её: delete_operation с этим id"
    is Stored.Repeating -> "Она проведена из регулярного платежа: теперь он снова ждёт «Провести»"
    else -> null
}

private suspend fun ToolContext.postedOccurrences(ruleId: RecurringOperationId): List<Occurrence> {
    val (rows, live) = query { syncQueries.allRecurringOccurrences().executeAsList() to postedOperations() }
    return rows.filter { it.recurring_operation_id == ruleId.value.toString() }.mapNotNull { row ->
        val remembered = row.operation_id?.takeIf { row.deleted_at == null && row.state == OccurrenceState.POSTED.name }
        (live[row.id] ?: remembered)?.let { Occurrence(row.date.toLocalDate(), OperationId(Uuid.parse(it))) }
    }
}

/** Инструменты операций (A3). */
internal val operationTools: List<ConnectorTool> =
    listOf(addOperation, updateOperation, deleteOperation, restoreOperation, searchOperations, summarizeOperations)
