package app.moneta.connector.goals

import app.moneta.connector.budget.EXACT_NAME
import app.moneta.connector.budget.guardAmounts
import app.moneta.connector.budget.orFailExact
import app.moneta.connector.operations.RECORD_SAVED_BEFORE
import app.moneta.connector.tool.Candidate
import app.moneta.connector.tool.ConnectorTool
import app.moneta.connector.tool.Noun
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.WriteContext
import app.moneta.connector.tool.boundedList
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.match
import app.moneta.connector.tool.money
import app.moneta.connector.tool.normalize
import app.moneta.connector.tool.readTool
import app.moneta.connector.tool.writeTool
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.goal.AccountGoals
import app.moneta.core.model.account.goal.GoalMove
import app.moneta.core.model.account.goal.GoalState
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.money.Money
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.uuid.Uuid

private const val UNASSIGNED = "unassigned"

private const val CHOOSING =
    "Цель: $EXACT_NAME Деньги между счетами не двигаются: меняется только раскладка остатка счёта по целям. " +
        "Покажи пользователю «было → стало»."

private val GOAL = Noun("целей", "цели", "Цель", "закрыта")
private const val ACCOUNT_DELETED = "Счёт этой цели удалён: с ней ничего сделать нельзя"

private fun amountOf(account: Account, minor: Long): String = money(Money(minor, account.currency))

private suspend fun ToolContext.accountOf(goal: SavingsGoal): Account =
    accounts.observeAccounts().first().firstOrNull { it.id == goal.accountId } ?: throw ToolError(ACCOUNT_DELETED)

private fun AccountGoals.stateOf(goal: SavingsGoal): GoalState = goals.first { it.goal.id == goal.id }

private val listGoals = readTool(
    name = "list_goals",
    title = "Цели накоплений",
    description = "Цели накоплений на счетах: накоплено, сумма цели, прогресс, сколько нужно в месяц к сроку и сколько на " +
        "счёте не разложено по целям. Суммы — в валюте счёта.",
    input = {
        text("account", "Только цели этого счёта: имя или id")
        flag("include_closed", "Показать и закрытые цели")
    },
) { args ->
    val only = args.text("account")?.let { lookup.account(it).orFail().id }
    val includeClosed = args.flag("include_closed")
    val withGoals = goals.observeGoals().first().map { it.accountId }.toSet()
    val items = accounts.observeAccounts().first().filter { it.id in withGoals && (only == null || it.id == only) }
        .flatMap { account ->
            val ledger = accountGoals(account)
            ledger.goals.filter { includeClosed || it.goal.closedAt == null }.map { state ->
                buildJsonObject {
                    put("id", state.goal.id.value.toString())
                    put("name", cleanText(state.goal.name))
                    put("account", cleanText(account.name))
                    put("saved", amountOf(account, state.savedMinor))
                    put("target", amountOf(account, state.goal.targetMinor))
                    put("percent", state.progress.percent)
                    put("reached", state.progress.reached)
                    state.goal.targetDate?.let { put("target_date", it.toString()) }
                    state.monthlyNeedMinor?.let { put("monthly_need", amountOf(account, it)) }
                    put("account_unassigned", amountOf(account, ledger.unassignedMinor))
                    if (state.goal.closedAt != null) put("closed", true)
                }
            }
        }
    buildJsonObject { boundedList("goals", items) }
}

/** Что записал вызов; [before] — цели счёта до записи. */
private class Moved(val account: Account, val goals: List<SavingsGoal>, val amountMinor: Long, val before: AccountGoals)

private suspend fun ToolContext.openGoal(text: String): SavingsGoal {
    val live = accounts.observeAccounts().first().map { it.id }.toSet()
    val (alive, orphaned) = goals.observeGoals().first().partition { it.accountId in live }
    if (orphaned.any { it.id.value.toString().equals(text.trim(), ignoreCase = true) }) throw ToolError(ACCOUNT_DELETED)
    // Свой список вместо lookup.goal: цели удалённых счетов не должны мешать выбору.
    val candidates = alive.map { Candidate(it, it.id.value.toString(), it.name, it.closedAt != null) }
    val goal = match(text, GOAL, candidates).orFailExact({ it.id.value.toString() }, { it.name })
    if (goal.closedAt != null) throw ToolError("Цель «${cleanText(goal.name)}» закрыта")
    return goal
}

private suspend fun WriteContext.moveExists(id: Uuid): Boolean = goals.observeMoves().first().any { it.id.value == id }

/**
 * Ответ по целям. После записи — «было → стало»; на повторе ([before] нет) прежних цифр не восстановить, поэтому
 * только сумма и текущее.
 */
private suspend fun ToolContext.movedResponse(
    account: Account,
    moved: List<SavingsGoal>,
    amountMinor: Long,
    before: AccountGoals?,
): JsonObject {
    val after = accountGoals(account)
    return buildJsonObject {
        put("amount", amountOf(account, amountMinor))
        put("account", cleanText(account.name))
        if (before == null) {
            putJsonArray("notes") { add(RECORD_SAVED_BEFORE) }
            put("account_unassigned", amountOf(account, after.unassignedMinor))
        } else {
            putJsonObject("account_unassigned") {
                put("before", amountOf(account, before.unassignedMinor))
                put("after", amountOf(account, after.unassignedMinor))
            }
        }
        boundedList(
            "goals",
            moved.map { goal ->
                val state = after.stateOf(goal)
                buildJsonObject {
                    put("id", goal.id.value.toString())
                    put("name", cleanText(goal.name))
                    if (before == null) {
                        put("saved", amountOf(account, state.savedMinor))
                    } else {
                        putJsonObject("saved") {
                            put("before", amountOf(account, before.stateOf(goal).savedMinor))
                            put("after", amountOf(account, state.savedMinor))
                        }
                    }
                    put("target", amountOf(account, goal.targetMinor))
                    put("percent", state.progress.percent)
                }
            },
        )
    }
}

/** Ответ повторного вызова — по записи движения [id]; [paired] — у перевода могла быть и цель-получатель. */
private suspend fun ToolContext.repeatedResponse(id: Uuid, paired: Boolean, sign: Int): JsonObject {
    val moves = goals.observeMoves().first()
    val all = goals.observeGoals().first().associateBy { it.id }
    val move = moves.first { it.id.value == id }
    val goal = all[move.goalId] ?: throw ToolError("Цель этой записи удалена")
    fun isPair(other: GoalMove) = other.id != move.id && other.goalId != move.goalId &&
        other.meta.createdAt == move.meta.createdAt && other.amountMinor == -move.amountMinor!! &&
        all[other.goalId]?.accountId == goal.accountId
    val target = if (paired) moves.firstOrNull(::isPair)?.let { all[it.goalId] } else null
    return movedResponse(accountOf(goal), listOfNotNull(goal, target), sign * move.amountMinor!!, before = null)
}

private val fundGoal = writeTool(
    name = "fund_goal",
    title = "Пополнить цель",
    description = "Откладывает в цель сегодняшним числом часть остатка счёта, не разложенную по целям; не больше, чем не " +
        "разложено. Вернуть обратно — move_between_goals с to=unassigned. Повтор с новым request_id отложит ещё раз. $CHOOSING",
    destructive = false,
    input = {
        text("goal", "Цель: имя или id", required = true)
        amount("amount", "Сумма в валюте счёта, больше нуля", required = true)
    },
) { args ->
    guardAmounts {
        // Проверки внутри create: к повтору после перезапуска остаток уже изменён этой же записью.
        val created = createOnce(exists = { moveExists(it) }) {
            val goal = openGoal(args.requireText("goal"))
            val account = accountOf(goal)
            val amount = args.requireAmount("amount", account.currency).amountMinor
            val before = accountGoals(account)
            val free = maxOf(0L, before.unassignedMinor)
            if (amount > free) throw ToolError("Не разложено только ${amountOf(account, free)}")
            goals.move(today(), mapOf(goal.id to amount))
            Moved(account, listOf(goal), amount, before)
        }
        val moved = created.value
        if (moved == null) {
            repeatedResponse(created.id, paired = false, sign = 1)
        } else {
            movedResponse(moved.account, moved.goals, moved.amountMinor, moved.before)
        }
    }
}

private val moveBetweenGoals = writeTool(
    name = "move_between_goals",
    title = "Переложить между целями",
    description = "Перекладывает накопленное из одной цели в другую того же счёта или возвращает в «не разложено» " +
        "(to=unassigned); не больше, чем в цели накоплено. Повтор с новым request_id переложит ещё раз. $CHOOSING",
    destructive = false,
    input = {
        text("from", "Из какой цели: имя или id", required = true)
        text("to", "В какую цель (имя или id) или unassigned — в «не разложено»", required = true)
        amount("amount", "Сумма в валюте счёта, больше нуля", required = true)
    },
) { args ->
    val to = args.requireText("to")
    val unassigned = normalize(to) == UNASSIGNED
    guardAmounts {
        val created = createOnce(exists = { moveExists(it) }) {
            val source = openGoal(args.requireText("from"))
            val target = if (unassigned) null else openGoal(to)
            if (target?.id == source.id) throw ToolError("Откуда и куда должны различаться")
            if (target != null && target.accountId != source.accountId) {
                throw ToolError("Перекладывать можно только между целями одного счёта")
            }
            val account = accountOf(source)
            val amount = args.requireAmount("amount", account.currency).amountMinor
            val before = accountGoals(account)
            val saved = maxOf(0L, before.stateOf(source).savedMinor)
            if (amount > saved) throw ToolError("В «${cleanText(source.name)}» только ${amountOf(account, saved)}")
            // Источник первым: по его id повтор узнаёт запись.
            goals.move(today(), listOfNotNull(source.id to -amount, target?.let { it.id to amount }).toMap())
            Moved(account, listOfNotNull(source, target), amount, before)
        }
        val moved = created.value
        if (moved == null) {
            repeatedResponse(created.id, paired = true, sign = -1)
        } else {
            movedResponse(moved.account, moved.goals, moved.amountMinor, moved.before)
        }
    }
}

/** Инструменты целей накоплений (A4). */
internal val goalTools: List<ConnectorTool> = listOf(listGoals, fundGoal, moveBetweenGoals)
