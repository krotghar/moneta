package app.moneta.connector.operations

import app.moneta.connector.tool.Args
import app.moneta.connector.tool.Match
import app.moneta.connector.tool.RequestIdGenerator
import app.moneta.connector.tool.ToolContext
import app.moneta.connector.tool.ToolError
import app.moneta.connector.tool.WriteContext
import app.moneta.connector.tool.cleanText
import app.moneta.connector.tool.normalize
import app.moneta.core.model.account.Account
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.IdGenerator
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import java.util.UUID
import kotlin.uuid.Uuid
import kotlin.uuid.toKotlinUuid

internal const val AI_TAG = "ai"

private const val MAX_NAME = 100
private const val MAX_SHOWN = 10

internal suspend fun ToolContext.exactAccount(text: String): Account =
    lookup.account(text).exactOrFail { option(it.name, it.id.value) }

internal suspend fun ToolContext.exactCategory(text: String): Category {
    val names = categories.observeCategories().first().associate { it.id to it.name }
    return lookup.category(text).exactOrFail { option(categoryPath(it, names), it.id.value) }
}

internal suspend fun ToolContext.exactGoal(text: String): SavingsGoal =
    lookup.goal(text).exactOrFail { option(it.name, it.id.value) }

/** Запись не угадывает: совпадение по части имени, даже единственное, возвращается вариантом с id. */
private fun <T> Match<T>.exactOrFail(optionOf: (T) -> String): T {
    if (this is Match.Found && !exact) {
        throw ToolError("${absent()} Похожие: ${optionOf(item)}. Повтори вызов с id подходящего")
    }
    return orFail()
}

private fun Match<*>.absent() = "${noun.genitive.replaceFirstChar(Char::uppercase)} «${cleanText(query)}» нет."

private fun option(label: String, id: Uuid) = "«${cleanText(label)}» ($id)"

internal fun categoryPath(category: Category, names: Map<CategoryId, String>): String =
    category.parentId?.let(names::get)?.let { "$it / ${category.name}" } ?: category.name

/** Уже существующая запись или имя новой. */
internal sealed interface Ref<out T> {
    data class Existing<T>(val id: T) : Ref<T>
    data class New(val name: String) : Ref<Nothing>
}

internal class RefsPlan(val payee: Ref<PayeeId>?, val tags: List<Ref<TagId>>) {
    val createsNothing: Boolean get() = payee !is Ref.New && tags.none { it is Ref.New }
}

internal class Refs(val payeeId: PayeeId?, val tagIds: Set<TagId>, val created: List<String>)

/** Что уже стоит в правимой операции. */
internal class CurrentRefs(val payeeId: PayeeId?, val tagIds: Set<TagId>)

/** Только проверки, без записи. [withTags] `false` — операция на будущее: меток у неё не будет. */
internal suspend fun ToolContext.planRefs(
    args: Args,
    kind: OperationKind,
    current: CurrentRefs? = null,
    withTags: Boolean = true,
): RefsPlan {
    if (args.flag("new_payee") && args.text("payee") == null) {
        throw ToolError("Флаг new_payee не к чему применить: не передан payee")
    }
    if (args.flag("new_tags") && args.list("tags").isNullOrEmpty()) {
        throw ToolError("Флаг new_tags не к чему применить: не переданы tags")
    }
    return RefsPlan(planPayee(args, kind, current?.payeeId), if (withTags) planTags(args, current?.tagIds) else emptyList())
}

private suspend fun ToolContext.planPayee(args: Args, kind: OperationKind, current: PayeeId?): Ref<PayeeId>? {
    if (kind == OperationKind.TRANSFER) return null
    val isDebt = kind == OperationKind.DEBT
    val name = checkedText("payee", args.text("payee"), MAX_NAME)
    if (name == null) {
        if (current != null && !args.has("payee")) return Ref.Existing(current)
        if (isDebt) throw ToolError(if (current == null) "Не задан параметр «payee»" else "Поле «payee» нельзя очистить")
        return null
    }
    val advice = NewAdvice("new_payee", "нового", args.flag("new_payee"), alwaysAsk = isDebt)
    return resolve(name, lookup.payee(name), advice, if (isDebt) debtors() else emptyList(), { option(it.name, it.id.value) }) { it.id }
}

/** Люди, с которыми уже есть долги: их имена предлагаются, если имя не нашлось. */
private suspend fun ToolContext.debtors(): List<String> {
    val ids = operations.observeOperations().first()
        .mapNotNull { (it.details as? OperationDetails.Debt)?.counterpartyId }.toSet()
    return payees.observePayees().first().filter { it.id in ids }.map { option(it.name, it.id.value) }
}

/** [current] — метки правимой операции, `null` при создании. «ai» из параметра не берётся: её ставит само создание. */
private suspend fun ToolContext.planTags(args: Args, current: Set<TagId>?): List<Ref<TagId>> {
    val known = tags.observeTags().first()
    // Удалённую в приложении метку сохранить нельзя: репозиторий откажет.
    val own = known.filter { it.id in current.orEmpty() }
    if (current != null && !args.has("tags")) return own.map { Ref.Existing(it.id) }
    val advice = NewAdvice("new_tags", "новую", args.flag("new_tags"), alwaysAsk = false)
    val aiIds = known.filter { normalize(it.name) == AI_TAG }.mapTo(mutableSetOf()) { it.id }
    val names = args.list("tags").orEmpty().mapNotNull { checkedText("tags", it, MAX_NAME) }.distinctBy(::normalize)
    var askedForAi = false
    val refs = mutableListOf<Ref<TagId>>()
    for (name in names) {
        // Своя метка операции подходит и архивная: полный список перечисляет и её.
        val kept = own.firstOrNull { normalize(it.name) == normalize(name) }
        val ref = when {
            normalize(name) == AI_TAG -> null
            kept != null -> Ref.Existing(kept.id)
            else -> resolve(name, lookup.tag(name), advice, emptyList(), { option(it.name, it.id.value) }) { it.id }
        }
        if (ref == null || ref is Ref.Existing && ref.id in aiIds) askedForAi = true else refs += ref
    }
    val ownAi = own.filter { it.id in aiIds }
    if (current != null && askedForAi && ownAi.isEmpty()) {
        throw ToolError("Метку «ai» ставит только создание операции через помощника")
    }
    return (refs + ownAi.map { Ref.Existing(it.id) }).distinct()
}

/** [flag] — параметр, который разрешает завести запись, хотя есть похожие; [alwaysAsk] — нужен и без похожих. */
private class NewAdvice(val flag: String, val newOne: String, val allowed: Boolean, val alwaysAsk: Boolean)

/** Полное совпадение берётся всегда, похожее — никогда: его либо называют точно, либо разрешают новую запись. */
private fun <T, I> resolve(
    name: String,
    match: Match<T>,
    new: NewAdvice,
    known: List<String>,
    optionOf: (T) -> String,
    idOf: (T) -> I,
): Ref<I> {
    val similar = when (match) {
        is Match.Found -> if (match.exact) return Ref.Existing(idOf(match.item)) else listOf(optionOf(match.item))
        is Match.Ambiguous -> {
            if (match.items.any { normalize(it.label) == normalize(name) }) match.orFail()
            match.items.map { optionOf(it.item) }
        }
        is Match.Missing -> {
            // Незнакомый id — не имя новой записи.
            if (match.archived != null || Uuid.parseOrNull(name) != null) match.orFail()
            emptyList()
        }
    }
    if (new.allowed || similar.isEmpty() && !new.alwaysAsk) return Ref.New(name)
    val list = when {
        similar.isNotEmpty() -> " Похожие: " + similar.take(MAX_SHOWN).joinToString() + "."
        known.isNotEmpty() -> " Есть: " + known.take(MAX_SHOWN).joinToString() + "."
        else -> ""
    }
    val choice = if (list.isEmpty()) "Передай" else "Передай id подходящего или"
    throw ToolError("${match.absent()}$list $choice ${new.flag}=true, чтобы завести ${new.newOne}")
}

internal suspend fun WriteContext.applyRefs(plan: RefsPlan): Refs {
    val created = mutableListOf<String>()
    val payeeId = when (val payee = plan.payee) {
        null -> null
        is Ref.Existing -> payee.id
        is Ref.New -> payees.create(payee.name).also { created += "получатель «${cleanText(payee.name)}»" }
    }
    val tagIds = plan.tags.mapTo(mutableSetOf()) { tag ->
        when (tag) {
            is Ref.Existing -> tag.id
            is Ref.New -> tags.create(TagInput(tag.name, archived = false)).also { created += "метка «${cleanText(tag.name)}»" }
        }
    }
    return Refs(payeeId, tagIds, created)
}

/** Одна и та же метка у всех, кто её ищет, даже если в семье их две; архивная берётся как есть. */
internal suspend fun WriteContext.aiTag(): TagId {
    tags.observeTags().first().filter { normalize(it.name) == AI_TAG }
        .minWithOrNull(compareBy({ it.archived }, { it.meta.createdAt }, { it.id.value.toString() }))
        ?.let { return it.id }
    // Постоянный id: два участника, создавшие метку одновременно, дают одну запись. Занятые id — у удалённых меток.
    val id = query {
        generateSequence(0) { it + 1 }.map { UUID.nameUUIDFromBytes("moneta|tag|ai|$it".toByteArray()).toKotlinUuid() }
            .first { syncQueries.tagById(it.toString()).executeAsOneOrNull() == null }
    }
    return (get<IdGenerator>() as RequestIdGenerator).withNext(id) { tags.create(TagInput(AI_TAG, archived = false)) }
}

/** Текст, который уйдёт в базу: NUL и одиночный суррогат Postgres не примет, и упала бы вся отправка. */
internal fun checkedText(name: String, raw: String?, max: Int): String? {
    val text = raw?.trim()?.ifEmpty { null } ?: return null
    val broken = text.codePoints().anyMatch { code ->
        val type = Character.getType(code).toByte()
        type == Character.SURROGATE || type == Character.CONTROL && code != '\n'.code && code != '\t'.code
    }
    if (broken) throw ToolError("Параметр «$name» содержит недопустимые символы")
    if (text.length > max) throw ToolError("Параметр «$name» слишком длинный")
    return text
}
