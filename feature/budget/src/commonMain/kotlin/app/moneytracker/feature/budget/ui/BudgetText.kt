package app.moneytracker.feature.budget.ui

import app.moneytracker.core.designsystem.mapping.categoryColorOf
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.model.category.CategoryId
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

/** Russian month and date wording of the budget screens. */
internal object RuDates {
    private val nominative = listOf(
        "январь", "февраль", "март", "апрель", "май", "июнь",
        "июль", "август", "сентябрь", "октябрь", "ноябрь", "декабрь",
    )
    private val genitive = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )
    private val prepositional = listOf(
        "январе", "феврале", "марте", "апреле", "мае", "июне",
        "июле", "августе", "сентябре", "октябре", "ноябре", "декабре",
    )
    private val short = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

    /** «Ноябрь 2026». */
    fun title(month: YearMonth): String = nominative(month).replaceFirstChar { it.uppercaseChar() } + " " + month.year

    /** «ноябрь». */
    fun nominative(month: YearMonth): String = nominative[month.month.ordinal]

    /** «ноября». */
    fun genitive(month: YearMonth): String = genitive[month.month.ordinal]

    /** «ноябре»: «в ноябре потрачено». */
    fun prepositional(month: YearMonth): String = prepositional[month.month.ordinal]

    /** «25 ноя». */
    fun shortDate(date: LocalDate): String = "${date.day} ${short[date.month.ordinal]}"

    /** «30 ноября». */
    fun longDate(date: LocalDate): String = "${date.day} ${genitive[date.month.ordinal]}"

    /** «1 операция», «2 операции», «5 операций». */
    fun plural(count: Int, one: String, few: String, many: String): String {
        val mod100 = count % 100
        val mod10 = count % 10
        val word = when {
            mod100 in 11..14 -> many
            mod10 == 1 -> one
            mod10 in 2..4 -> few
            else -> many
        }
        return "$count $word"
    }
}

/** Palette slot of a category, by the shared rule of the design system (slot index, imported colour or id). */
internal fun categoryColor(color: Int?, id: CategoryId): CategoryColor = categoryColorOf(color, id)

internal fun categoryIcon(icon: String?): String = icon ?: DEFAULT_CATEGORY_ICON

internal const val DEFAULT_CATEGORY_ICON = "category"
