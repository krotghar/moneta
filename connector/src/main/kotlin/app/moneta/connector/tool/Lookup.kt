package app.moneta.connector.tool

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.goal.SavingsGoal
import app.moneta.core.model.category.Category
import app.moneta.core.model.payee.Payee
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.SavingsGoalRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import kotlinx.coroutines.flow.first
import java.text.Normalizer
import java.util.Locale

private const val MAX_AMBIGUOUS = 10
private const val MAX_SIMILAR = 20

/** Слова для ошибок поиска. */
internal class Noun(val plural: String, val genitive: String, val nominative: String, val archived: String)

private val ACCOUNT = Noun("счетов", "счёта", "Счёт", "в архиве")
private val CATEGORY = Noun("категорий", "категории", "Категория", "в архиве")
private val PAYEE = Noun("получателей", "получателя", "Получатель", "в архиве")
private val TAG = Noun("меток", "метки", "Метка", "в архиве")
private val GOAL = Noun("целей", "цели", "Цель", "закрыта")

/** Вариант из [Match.Ambiguous]; [label] — имя для ответа и ошибок. */
internal data class Named<T>(val item: T, val id: String, val label: String)

internal sealed interface Match<T> {
    val noun: Noun
    val query: String

    /** [exact] — совпало имя или id целиком; для получателя при `false` инструмент может завести нового. */
    data class Found<T>(val item: T, val exact: Boolean, override val noun: Noun, override val query: String) : Match<T>

    data class Ambiguous<T>(val items: List<Named<T>>, override val noun: Noun, override val query: String) : Match<T>

    /** [similar] — что есть вообще; [archived] — имя архивной записи с этим именем. */
    data class Missing<T>(
        val similar: List<String>,
        val archived: String?,
        override val noun: Noun,
        override val query: String,
    ) : Match<T>

    fun orFail(): T = when (this) {
        is Found -> item
        is Ambiguous -> throw ToolError(
            "Подходит несколько ${noun.plural}: " +
                items.take(MAX_AMBIGUOUS).joinToString { "«${cleanText(it.label)}» (${it.id})" },
        )
        is Missing -> throw ToolError(
            if (archived != null) {
                "${noun.nominative} «${cleanText(archived)}» ${noun.archived}"
            } else {
                val rest = if (similar.isEmpty()) "" else " Есть: " + similar.take(MAX_SIMILAR).joinToString { "«${cleanText(it)}»" }
                "Нет ${noun.genitive} «${cleanText(query)}».$rest"
            },
        )
    }
}

/**
 * Запись глазами поиска: [label] — имя в ответе и ошибках, [names] — нормализованные имена для точного совпадения,
 * [partial] — нормализованная строка для поиска по части.
 */
internal class Candidate<T>(
    val item: T,
    val id: String,
    val label: String,
    val archived: Boolean = false,
    val names: List<String> = listOf(normalize(label)),
    val partial: String = normalize(label),
)

internal fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT)
    .replace('ё', 'е')
    .replace(Regex("""\s*/\s*"""), " / ")
    .replace(Regex("""[\s\p{Z}]+"""), " ")
    .trim()

/** Поиск по UUID, точному имени, затем по части имени; архивные по части имени не находятся. */
internal fun <T> match(text: String, noun: Noun, candidates: List<Candidate<T>>): Match<T> {
    fun found(candidate: Candidate<T>, exact: Boolean) = Match.Found(candidate.item, exact, noun, text)
    fun ambiguous(items: List<Candidate<T>>) = Match.Ambiguous(items.map { Named(it.item, it.id, it.label) }, noun, text)

    candidates.firstOrNull { it.id.equals(text.trim(), ignoreCase = true) }?.let { return found(it, true) }
    val active = candidates.filterNot { it.archived }
    fun missing(archived: String?) = Match.Missing<T>(active.map { it.label }, archived, noun, text)
    val query = normalize(text)
    if (query.isEmpty()) return missing(null)
    val exact = candidates.filter { query in it.names }
    val live = exact.filterNot { it.archived }
    if (live.size == 1) return found(live.single(), true)
    if (live.size > 1) return ambiguous(live)
    if (exact.isNotEmpty()) return missing(exact.first().label)
    val partial = active.filter { query in it.partial }
    return when (partial.size) {
        0 -> missing(null)
        1 -> found(partial.single(), false)
        else -> ambiguous(partial)
    }
}

/** Поиск записей семьи по имени или id. Новый вид записей — функция-расширение в своих файлах через [match]. */
internal class Lookup(
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val payees: PayeeRepository,
    private val tags: TagRepository,
    private val goals: SavingsGoalRepository,
) {
    suspend fun account(text: String): Match<Account> = match(
        text,
        ACCOUNT,
        accounts.observeAccounts().first().map { Candidate(it, it.id.value.toString(), it.name, it.archived) },
    )

    /** Понимает и «Имя», и «Родитель / Имя». */
    suspend fun category(text: String): Match<Category> {
        val all = categories.observeCategories().first()
        val names = all.associate { it.id to it.name }
        return match(
            text,
            CATEGORY,
            all.filterNot { it.isSystem }.map { category ->
                val path = category.parentId?.let(names::get)?.let { "$it / ${category.name}" } ?: category.name
                val exact = listOf(normalize(category.name), normalize(path))
                val partial = normalize(if ('/' in text) path else category.name)
                Candidate(category, category.id.value.toString(), path, category.archived, exact, partial)
            },
        )
    }

    suspend fun payee(text: String): Match<Payee> = match(
        text,
        PAYEE,
        payees.observePayees().first().map { Candidate(it, it.id.value.toString(), it.name) },
    )

    suspend fun tag(text: String): Match<Tag> = match(
        text,
        TAG,
        tags.observeTags().first().map { Candidate(it, it.id.value.toString(), it.name, it.archived) },
    )

    /** Закрытая цель — как архивная запись. */
    suspend fun goal(text: String): Match<SavingsGoal> = match(
        text,
        GOAL,
        goals.observeGoals().first().map { Candidate(it, it.id.value.toString(), it.name, it.closedAt != null) },
    )
}
