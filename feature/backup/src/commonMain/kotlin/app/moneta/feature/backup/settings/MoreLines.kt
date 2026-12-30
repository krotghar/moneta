package app.moneta.feature.backup.settings

import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.mapping.recurringTitle
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.OccurrenceKey
import app.moneta.core.model.recurring.RecurringOperation
import app.moneta.core.model.recurring.RecurringPlan
import app.moneta.core.model.recurring.isOneTime
import app.moneta.feature.backup.ui.format.formatBackupDate
import app.moneta.feature.backup.ui.format.pluralRu
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/** Names the subtitles of «Ещё» refer to. */
internal class MoreNames(
    val categories: Map<CategoryId, Category>,
    val payees: Map<PayeeId, String>,
    val accounts: Map<AccountId, String>,
)

/** Subtitles of the «Ещё» rows that summarise another screen. */
internal object MoreLines {
    const val NO_RECURRING = "аренда, подписки, зарплата — ещё нет"
    const val NO_PAYEES = "появятся с первой операцией"

    /**
     * `7 активных · ближайший — Аренда, 10 дек`; an overdue one — `ждёт с 5 дек`. One-time rules are future
     * operations and do not count, as on the list of recurring ones.
     */
    fun recurring(rules: List<RecurringOperation>, handled: Set<OccurrenceKey>, today: LocalDate, names: MoreNames): String {
        val active = active(rules, handled, today)
        if (active.isEmpty()) return NO_RECURRING
        val count = "${active.size} ${pluralRu(active.size, "активный", "активных", "активных")}"
        val nearest = active
            .mapNotNull { rule -> RecurringPlan.nextDue(rule, handled, today)?.let { rule to it } }
            .minWithOrNull(compareBy<Pair<RecurringOperation, LocalDate>> { it.second }.thenBy { title(it.first, names).lowercase() })
            ?: return count
        val (rule, date) = nearest
        val day = RuDates.dayMonthShort(date, today)
        val time = if (date < today) "ждёт с $day" else day
        return "$count · ближайший — ${title(rule, names)}, $time"
    }

    fun active(rules: List<RecurringOperation>, handled: Set<OccurrenceKey>, today: LocalDate): List<RecurringOperation> =
        rules.filter { it.meta.deletedAt == null && !it.isOneTime && !RecurringPlan.isFinished(it, handled, today) }

    fun payees(count: Int): String =
        if (count == 0) NO_PAYEES else "$count ${pluralRu(count, "получатель", "получателя", "получателей")} · по частоте"

    fun backup(lastExport: LastExport, timeZone: TimeZone, today: LocalDate): String? = when (lastExport) {
        LastExport.Loading -> null
        LastExport.Never -> "копий ещё не было"
        is LastExport.At -> "последняя — ${formatBackupDate(lastExport.time, timeZone, today)}"
    }

    private fun title(rule: RecurringOperation, names: MoreNames): String =
        recurringTitle(rule.details, rule.comment, names.categories, names.payees::get) { names.accounts[it] ?: UNKNOWN }

    private const val UNKNOWN = "—"
}
