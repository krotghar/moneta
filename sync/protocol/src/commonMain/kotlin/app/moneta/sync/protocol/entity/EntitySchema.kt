package app.moneta.sync.protocol.entity

import app.moneta.sync.protocol.api.RejectReason
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonElement

/** Атомарная группа: поля сливаются целиком по максимальной метке; [isConsistent] проверяет значения группы целиком. */
class FieldGroup(val fields: Set<String>, val isConsistent: ((Map<String, JsonElement>) -> Boolean)? = null)

/**
 * Описание сущности: имена полей, правила значений, атомарные группы (сливаются целиком), группа формы (сливается
 * по полям, при нарушении [isShapeConsistent] берётся целиком со стороны с большей меткой) и формат id.
 */
class EntitySchema(
    val type: EntityType,
    val fieldsSerializer: KSerializer<*>,
    val rules: Map<String, FieldRule>,
    /** Поля, которые не могут быть `null` (если присланы). */
    val nonNull: Set<String> = emptySet(),
    /** Поля, которые обязаны прийти при первом появлении записи (значение `null` у nullable-полей допустимо). */
    val requiredOnCreate: Set<String> = emptySet(),
    val groups: List<FieldGroup> = emptyList(),
    val shapeGroup: Set<String>? = null,
    val isShapeConsistent: (Map<String, JsonElement>) -> Boolean = { true },
    val isValidId: (String) -> Boolean,
    /** Допустимые id для типов-справочников (`SETTING`); `null` — любой корректный. */
    val syncedIds: Set<String>? = null,
    /** Сверка присланных полей с id (естественные ключи) и ключ-значение (`SETTING`). */
    val crossCheck: ((String, Map<String, JsonElement>) -> ValidationError?)? = null,
) {
    val fieldNames: Set<String> = fieldsSerializer.descriptor.elementNames.toSet()
    val atomicGroups: List<Set<String>> = groups.map { it.fields }
}

data class ValidationError(val reason: RejectReason, val detail: String)

fun EntitySchema.validate(record: SyncRecord): ValidationError? = validate(record.id, record.fields)

/**
 * Проверка присланных полей: id, имена, группы целиком, формат каждого значения, согласованность групп и формы,
 * сверка с id. Запись, не прошедшая проверку, не должна попасть в хранилище (иначе сломает разбор у клиентов).
 */
fun EntitySchema.validate(id: String, fields: Map<String, FieldValue>): ValidationError? {
    if (!isValidId(id)) return ValidationError(RejectReason.INVALID_ID, "Malformed id for $type")
    if (syncedIds != null && id !in syncedIds) return ValidationError(RejectReason.NOT_SYNCED, "$type '$id' is not synced")
    val unknown = fields.keys.firstOrNull { it !in fieldNames }
    if (unknown != null) return ValidationError(RejectReason.UNKNOWN_FIELD, "Unknown field '$unknown' for $type")
    if (type == EntityType.EXCHANGE_RATE) {
        val source = fields["source"]?.v
        if (source != null && source.stringValue() != "MANUAL") {
            return ValidationError(RejectReason.NOT_SYNCED, "Only MANUAL exchange rates are synced")
        }
    }
    for (group in groups.map { it.fields } + listOfNotNull(shapeGroup)) {
        val present = group.count { it in fields }
        if (present != 0 && present != group.size) {
            return ValidationError(RejectReason.INCOMPLETE_GROUP, "Group ${group.sorted()} must be sent whole")
        }
    }
    for ((name, field) in fields) {
        val value = field.v
        if (value.isNullish()) {
            if (name in nonNull) return invalid("Field '$name' must not be null")
        } else {
            val rule = rules[name] ?: return ValidationError(RejectReason.UNKNOWN_FIELD, "Unknown field '$name' for $type")
            if (!rule(value)) return invalid("Field '$name' has an invalid value")
        }
    }
    val values = fields.mapValues { it.value.v }
    for (group in groups) {
        val check = group.isConsistent ?: continue
        if (group.fields.all { it in fields } && !check(values)) return invalid("Fields ${group.fields.sorted()} are inconsistent")
    }
    if (shapeGroup != null && shapeGroup.all { it in fields } && !isShapeConsistent(values)) {
        return invalid("Operation shape is inconsistent")
    }
    return crossCheck?.invoke(id, values)
}

/** Дополнительно к [validate] для записи, которой ещё нет на сервере: все обязательные поля присланы. */
fun EntitySchema.validateNew(fields: Map<String, FieldValue>): ValidationError? {
    val missing = requiredOnCreate.firstOrNull { it !in fields }
    return missing?.let { invalid("Field '$it' is required for a new record") }
}

private fun invalid(detail: String) = ValidationError(RejectReason.INVALID_VALUE, detail)

object EntitySchemas {
    private val all: Map<EntityType, EntitySchema> = listOf(
        account(), category(), payee(), tag(), operation(), recurringOperation(), recurringOccurrence(),
        budgetAllocation(), categoryGoal(), exchangeRate(), setting(), hiddenRecurringPattern(),
        savingsGoal(), goalMove(),
    ).associateBy { it.type }

    fun of(type: EntityType): EntitySchema = all.getValue(type)
}

private val externalGroup = FieldGroup(setOf("externalSource", "externalId")) { v ->
    v["externalSource"].isNullish() == v["externalId"].isNullish()
}
private val externalRules: Map<String, FieldRule> = mapOf("externalSource" to Enums.externalSource, "externalId" to Rules.text)
private val deletedRule: Map<String, FieldRule> = mapOf("deletedAt" to Rules.long)

private val amountCurrency = FieldGroup(setOf("amount", "currency"))
private val originalFields = setOf("originalAmount", "originalCurrency", "conversionSource")
private val originalGroup = FieldGroup(originalFields) { v -> originalFields.map { v[it].isNullish() }.distinct().size == 1 }
private val formFields = setOf(
    "kind", "outcomeAccountId", "outcomeAmount", "incomeAccountId", "incomeAmount", "categoryId", "payeeId",
)
private val formRules: Map<String, FieldRule> = mapOf(
    "kind" to Enums.operationKind,
    "outcomeAccountId" to Rules.uuid,
    "outcomeAmount" to Rules.positiveLong,
    "incomeAccountId" to Rules.uuid,
    "incomeAmount" to Rules.positiveLong,
    "categoryId" to Rules.uuid,
    "payeeId" to Rules.uuid,
)

private fun account() = EntitySchema(
    EntityType.ACCOUNT, AccountFields.serializer(),
    rules = mapOf(
        "name" to Rules.nonBlankText, "type" to Enums.accountType, "currency" to Rules.currency,
        "inBudget" to Rules.bool, "archived" to Rules.bool, "startBalance" to Rules.long, "startDate" to Rules.date,
        "termsInterestRate" to Rules.long, "termsStartDate" to Rules.date, "termsPeriodCount" to Rules.anyInt,
        "termsPeriodUnit" to Enums.periodUnit, "termsCapitalization" to Rules.bool,
        "termsPayoffStep" to Rules.anyInt, "termsPayoffUnit" to Enums.periodUnit,
        "rateBank" to Enums.bank, "paymentSystem" to Enums.paymentSystem, "countInSavings" to Rules.bool,
        "goalAmount" to Rules.positiveLong, "goalDate" to Rules.date, "loanAmount" to Rules.positiveLong,
        "loanPaymentKind" to Enums.loanPaymentKind, "loanPayment" to Rules.positiveLong,
    ) + externalRules + deletedRule,
    nonNull = setOf("name", "type", "currency", "inBudget", "archived", "startBalance", "startDate", "countInSavings"),
    requiredOnCreate = setOf("name", "type", "currency", "inBudget", "startBalance", "startDate") + loanTermsFields,
    groups = listOf(externalGroup, loanTermsGroup, goalGroup, loanPlanGroup),
    isValidId = ::isUuid,
)

private val loanTermsFields = setOf(
    "termsInterestRate", "termsStartDate", "termsPeriodCount", "termsPeriodUnit",
    "termsCapitalization", "termsPayoffStep", "termsPayoffUnit",
)

/** Условия кредита: либо ставки нет и всё остальное пусто, либо есть ставка и дата начала (иначе маппер клиента падает). */
private val loanTermsGroup = FieldGroup(loanTermsFields) { v ->
    if (v["termsInterestRate"].isNullish()) {
        loanTermsFields.all { v[it].isNullish() }
    } else {
        !v["termsStartDate"].isNullish()
    }
}

private val goalGroup = FieldGroup(setOf("goalAmount", "goalDate")) { v ->
    v["goalDate"].isNullish() || !v["goalAmount"].isNullish()
}

private val loanPlanFields = setOf("loanAmount", "loanPaymentKind", "loanPayment")
private val loanPlanGroup = FieldGroup(loanPlanFields) { v ->
    if (v["loanAmount"].isNullish()) loanPlanFields.all { v[it].isNullish() } else !v["loanPaymentKind"].isNullish()
}

private fun category() = EntitySchema(
    EntityType.CATEGORY, CategoryFields.serializer(),
    rules = mapOf(
        "parentId" to Rules.uuid, "name" to Rules.nonBlankText, "kind" to Enums.categoryKind,
        "archived" to Rules.bool, "isSystem" to Rules.bool, "color" to Rules.long, "icon" to Rules.text,
    ) + externalRules + deletedRule,
    nonNull = setOf("name", "kind", "archived", "isSystem"),
    requiredOnCreate = setOf("name", "kind"),
    groups = listOf(externalGroup),
    isValidId = ::isUuid,
)

private fun payee() = EntitySchema(
    EntityType.PAYEE, PayeeFields.serializer(),
    rules = mapOf("name" to Rules.nonBlankText) + externalRules + deletedRule,
    nonNull = setOf("name"),
    requiredOnCreate = setOf("name"),
    groups = listOf(externalGroup),
    isValidId = ::isUuid,
)

private fun tag() = EntitySchema(
    EntityType.TAG, TagFields.serializer(),
    rules = mapOf("name" to Rules.nonBlankText, "archived" to Rules.bool) + externalRules + deletedRule,
    nonNull = setOf("name", "archived"),
    requiredOnCreate = setOf("name"),
    groups = listOf(externalGroup),
    isValidId = ::isUuid,
)

private fun operation() = EntitySchema(
    EntityType.OPERATION, OperationFields.serializer(),
    rules = formRules + mapOf(
        "date" to Rules.date, "comment" to Rules.text, "recurringOperationId" to Rules.uuid,
        "originalPayee" to Rules.text, "originalAmount" to Rules.positiveLong, "originalCurrency" to Rules.currency,
        "conversionSource" to Enums.conversionSource, "tagIds" to Rules.sortedUuids, "reconciled" to Rules.bool,
    ) + externalRules + deletedRule,
    nonNull = setOf("kind", "date", "tagIds", "reconciled"),
    requiredOnCreate = formFields + originalFields + "date",
    groups = listOf(originalGroup, externalGroup),
    shapeGroup = formFields + originalFields,
    isShapeConsistent = { shapeConsistent(it) },
    isValidId = ::isUuid,
)

private fun recurringOperation() = EntitySchema(
    EntityType.RECURRING_OPERATION, RecurringOperationFields.serializer(),
    rules = formRules + mapOf(
        "comment" to Rules.text, "startDate" to Rules.date, "endDate" to Rules.date,
        "intervalUnit" to Enums.periodUnit, "intervalStep" to Rules.positiveInt, "weekdays" to Rules.weekdays,
        "monthDay" to Rules.monthDay, "occurrenceCount" to Rules.positiveInt, "trackFrom" to Rules.date,
    ) + externalRules + deletedRule,
    nonNull = setOf("kind", "startDate", "intervalUnit", "intervalStep"),
    requiredOnCreate = formFields + recurrenceFields,
    groups = listOf(externalGroup, recurrenceGroup),
    shapeGroup = formFields,
    isShapeConsistent = { shapeConsistent(it) },
    isValidId = ::isUuid,
)

private val recurrenceFields = setOf(
    "startDate", "endDate", "intervalUnit", "intervalStep", "weekdays", "monthDay", "occurrenceCount",
)

/** Правило повторения целиком: те же условия, что в `RecurrenceRule.init` клиента. */
private val recurrenceGroup = FieldGroup(recurrenceFields) { v ->
    val unit = v["intervalUnit"]?.stringValue()
    val weekdays = (v["weekdays"] as? kotlinx.serialization.json.JsonArray)
    val endDate = v["endDate"]?.stringValue()
    val startDate = v["startDate"]?.stringValue()
    (weekdays == null || weekdays.isEmpty() || unit == "WEEK") &&
        (v["monthDay"].isNullish() || unit == "MONTH") &&
        !(endDate != null && !v["occurrenceCount"].isNullish()) &&
        (endDate == null || (startDate != null && endDate >= startDate))
}

private fun recurringOccurrence() = EntitySchema(
    EntityType.RECURRING_OCCURRENCE, RecurringOccurrenceFields.serializer(),
    rules = mapOf(
        "recurringOperationId" to Rules.uuid, "date" to Rules.date, "state" to Enums.occurrenceState,
        "operationId" to Rules.uuid,
    ) + deletedRule,
    nonNull = setOf("recurringOperationId", "date", "state"),
    requiredOnCreate = setOf("recurringOperationId", "date", "state", "operationId"),
    groups = listOf(
        FieldGroup(setOf("state", "operationId")) { v ->
            when (v["state"]?.stringValue()) {
                "POSTED" -> !v["operationId"].isNullish()
                "SKIPPED" -> v["operationId"].isNullish()
                else -> false
            }
        },
    ),
    isValidId = { id -> id.split('|').let { it.size == 2 && isUuid(it[0]) && isDate(it[1]) } },
    crossCheck = { id, v -> keyMatches(id, v, listOf("recurringOperationId", "date")) },
)

private fun budgetAllocation() = EntitySchema(
    EntityType.BUDGET_ALLOCATION, BudgetAllocationFields.serializer(),
    rules = mapOf(
        "categoryId" to Rules.uuid, "month" to Rules.month, "amount" to Rules.long, "currency" to Rules.currency,
    ) + externalRules + deletedRule,
    nonNull = setOf("categoryId", "month", "amount", "currency"),
    requiredOnCreate = setOf("categoryId", "month", "amount", "currency"),
    groups = listOf(amountCurrency, externalGroup),
    isValidId = { id -> id.split('|').let { it.size == 2 && isUuid(it[0]) && isMonth(it[1]) } },
    crossCheck = { id, v -> keyMatches(id, v, listOf("categoryId", "month")) },
)

private fun categoryGoal() = EntitySchema(
    EntityType.CATEGORY_GOAL, CategoryGoalFields.serializer(),
    rules = mapOf(
        "categoryId" to Rules.uuid, "type" to Enums.goalType, "amount" to Rules.long, "currency" to Rules.currency,
        "targetMonth" to Rules.month,
    ) + deletedRule,
    nonNull = setOf("categoryId", "type", "amount", "currency"),
    requiredOnCreate = setOf("categoryId", "type", "amount", "currency"),
    groups = listOf(amountCurrency),
    isValidId = ::isUuid,
    crossCheck = { id, v -> keyMatches(id, v, listOf("categoryId")) },
)

private fun exchangeRate() = EntitySchema(
    EntityType.EXCHANGE_RATE, ExchangeRateFields.serializer(),
    rules = mapOf(
        "date" to Rules.date, "baseCurrency" to Rules.currency, "quoteCurrency" to Rules.currency,
        "rate" to Rules.positiveLong, "source" to Rules.oneOf("MANUAL"),
    ) + deletedRule,
    nonNull = setOf("date", "baseCurrency", "quoteCurrency", "rate", "source"),
    requiredOnCreate = setOf("date", "baseCurrency", "quoteCurrency", "rate", "source"),
    isValidId = { id ->
        id.split('|').let { it.size == 3 && isDate(it[0]) && isCurrency(it[1]) && isCurrency(it[2]) && it[1] != it[2] }
    },
    crossCheck = { id, v -> keyMatches(id, v, listOf("date", "baseCurrency", "quoteCurrency")) },
)

private fun setting() = EntitySchema(
    EntityType.SETTING, SettingFields.serializer(),
    rules = mapOf("value" to Rules.text) + deletedRule,
    nonNull = setOf("value"),
    requiredOnCreate = setOf("value"),
    isValidId = { it.length in 1..256 && it.none { c -> c.code < 0x20 } },
    syncedIds = setOf("main_currency", "budget_start_month"),
    crossCheck = { id, v ->
        val value = v["value"]
        val ok = value.isNullish() || when (id) {
            "main_currency" -> Rules.currency(value!!)
            else -> Rules.month(value!!)
        }
        if (ok) null else invalid("Setting '$id' has an invalid value")
    },
)

private fun hiddenRecurringPattern() = EntitySchema(
    EntityType.HIDDEN_RECURRING_PATTERN, HiddenRecurringPatternFields.serializer(),
    rules = deletedRule,
    isValidId = { it.length in 1..256 && it.none { c -> c.code < 0x20 } },
)

private fun savingsGoal() = EntitySchema(
    EntityType.SAVINGS_GOAL, SavingsGoalFields.serializer(),
    rules = mapOf(
        "accountId" to Rules.uuid, "name" to Rules.nonBlankText, "targetAmount" to Rules.positiveLong,
        "targetDate" to Rules.date, "sortOrder" to Rules.long, "closedAt" to Rules.long,
    ) + deletedRule,
    nonNull = setOf("accountId", "name", "targetAmount", "sortOrder"),
    requiredOnCreate = setOf("accountId", "name", "targetAmount", "sortOrder"),
    isValidId = ::isUuid,
)

/** Движение цели: либо своя сумма (не ноль), либо ссылка на операцию — ровно одно (иначе маппер клиента падает). */
private val goalMoveGroup = FieldGroup(setOf("amount", "operationId")) { v ->
    val amount = v["amount"]
    amount.isNullish() != v["operationId"].isNullish() && (amount.isNullish() || amount?.longValue() != 0L)
}

private fun goalMove() = EntitySchema(
    EntityType.GOAL_MOVE, GoalMoveFields.serializer(),
    rules = mapOf("goalId" to Rules.uuid, "date" to Rules.date, "amount" to Rules.long, "operationId" to Rules.uuid) + deletedRule,
    nonNull = setOf("goalId", "date"),
    requiredOnCreate = setOf("goalId", "date", "amount", "operationId"),
    groups = listOf(goalMoveGroup),
    isValidId = ::isUuid,
)

/** Присланные поля естественного ключа должны совпадать с частями id (`a|b|c`), иначе у клиента нарушится UNIQUE. */
private fun keyMatches(id: String, values: Map<String, JsonElement>, names: List<String>): ValidationError? {
    val parts = id.split('|')
    names.forEachIndexed { i, name ->
        val value = values[name]
        if (value != null && value.stringValue() != parts[i]) {
            return ValidationError(RejectReason.INVALID_ID, "Field '$name' does not match the record id")
        }
    }
    return null
}

/**
 * Инвариант формы без межсущностных проверок, не мягче `detailsFromColumns` и `OperationDetails.init` клиента:
 * суммы положительны, пары «счёт-сумма» целы; EXPENSE/INCOME — одна сторона; TRANSFER — обе стороны, разные счета,
 * без получателя и оригинала; DEBT — одна сторона, получатель обязателен, категория только у выданного,
 * без оригинала.
 * Оригинал (сумма, валюта, источник) — все три или ни одного. У регулярного правила полей оригинала нет.
 */
private fun shapeConsistent(f: Map<String, JsonElement>): Boolean {
    fun value(name: String) = f[name].takeUnless { it.isNullish() }
    val outcomeAccount = value("outcomeAccountId")
    val incomeAccount = value("incomeAccountId")
    val outcome = outcomeAccount != null
    val income = incomeAccount != null
    if (outcome != (value("outcomeAmount") != null) || income != (value("incomeAmount") != null)) return false
    if (listOf(value("outcomeAmount"), value("incomeAmount")).any { it != null && (it.longValue() ?: 0) <= 0 }) return false
    val originalPresent = originalFields.map { value(it) != null }.distinct()
    if (originalPresent.size > 1) return false
    val hasOriginal = originalPresent.singleOrNull() == true
    val payee = value("payeeId")
    return when (f["kind"]?.stringValue()) {
        "EXPENSE" -> outcome && !income
        "INCOME" -> income && !outcome
        "TRANSFER" -> outcome && income && outcomeAccount != incomeAccount && payee == null && !hasOriginal
        "DEBT" -> outcome != income && (value("categoryId") == null || outcome) && payee != null && !hasOriginal
        else -> false
    }
}
