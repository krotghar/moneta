package app.moneytracker.feature.imports.ui.model

import app.moneytracker.core.designsystem.format.AmountSign
import app.moneytracker.core.designsystem.format.formatAmount
import app.moneytracker.core.designsystem.format.groupThousands
import app.moneytracker.core.model.account.AccountId
import app.moneytracker.feature.imports.ui.text.ImportTexts
import app.moneytracker.feature.imports.ui.text.text
import app.moneytracker.feature.imports.ui.text.title
import app.moneytracker.imports.zenmoney.model.EntityCounters
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportReport
import app.moneytracker.imports.zenmoney.model.SkipReason
import app.moneytracker.imports.zenmoney.rates.RatesLoadResult

internal data class TransferredRow(val title: String, val details: String?, val created: String?)

internal data class SkippedRow(val text: String, val count: String)

internal data class SkippedGroup(val title: String, val rows: List<SkippedRow>)

internal enum class NoticeKind { WARNING, BALANCE_MISMATCH }

/** [detail] is the second line (for a balance mismatch); [count] is shown on the right, `null` when it is one or less. */
internal data class SummaryNotice(
    val kind: NoticeKind,
    val text: String,
    val detail: String? = null,
    val count: String? = null,
)

internal data class SummaryModel(
    val transferred: List<TransferredRow>,
    val skippedTotal: String,
    val skipped: List<SkippedGroup>,
    val notices: List<SummaryNotice>,
)

internal fun summaryModel(
    report: ImportReport,
    accountNames: Map<AccountId, String>,
    tokenSaveFailed: Boolean,
): SummaryModel {
    val transferred = EntityKind.entries.mapNotNull { entity ->
        val counters = report.entities[entity] ?: return@mapNotNull null
        val reference = if (entity == EntityKind.ALLOCATION) report.referenceAllocations else 0
        val empty = counters.created + counters.updated + counters.unchanged + counters.deletedHere +
            counters.skipped.values.sum() + reference == 0
        if (empty) null else TransferredRow(entity.title(), details(counters, reference), number(counters.created))
    }.toMutableList()
    if (report.ratesResult == RatesLoadResult.Loaded) {
        transferred += TransferredRow(ImportTexts.SUMMARY_RATES, ImportTexts.SUMMARY_RATES_LOADED, null)
    }

    val operationsWithoutCategory = report.entities[EntityKind.OPERATION]
        ?.skipped?.get(SkipReason.CATEGORY_DELETED_LOCALLY) ?: 0
    val groups = EntityKind.entries.mapNotNull { entity ->
        val rows = report.entities[entity]?.skipped.orEmpty().entries
            .filter { (reason, count) ->
                count > 0 && !(entity == EntityKind.OPERATION && reason == SkipReason.CATEGORY_DELETED_LOCALLY)
            }
            .sortedWith(compareByDescending<Map.Entry<SkipReason, Int>> { it.value }.thenBy { it.key.ordinal })
            .map { SkippedRow(it.key.text(entity), number(it.value)) }
        if (rows.isEmpty()) null else SkippedGroup(entity.title(), rows)
    }

    val notices = buildList {
        if (operationsWithoutCategory > 0) {
            add(SummaryNotice(NoticeKind.WARNING, ImportTexts.SUMMARY_OPERATIONS_WITHOUT_CATEGORY, count = shownCount(operationsWithoutCategory)))
        }
        report.warnings.forEach { add(SummaryNotice(NoticeKind.WARNING, it.kind.text(), count = shownCount(it.count))) }
        if (report.ratesResult == RatesLoadResult.Unavailable) {
            add(SummaryNotice(NoticeKind.WARNING, ImportTexts.SUMMARY_RATES_UNAVAILABLE))
        }
        if (tokenSaveFailed) add(SummaryNotice(NoticeKind.WARNING, ImportTexts.SUMMARY_TOKEN_NOT_SAVED))
        report.balanceMismatches.forEach { mismatch ->
            add(
                SummaryNotice(
                    kind = NoticeKind.BALANCE_MISMATCH,
                    text = accountNames[mismatch.accountId] ?: ImportTexts.ACCOUNT_WITHOUT_NAME,
                    detail = "в Дзен-мани ${formatAmount(mismatch.expected, AmountSign.Auto)} · " +
                        "здесь ${formatAmount(mismatch.actual, AmountSign.Auto)}",
                ),
            )
        }
    }
    val skippedTotal = EntityKind.entries.sumOf { entity ->
        report.entities[entity]?.skipped.orEmpty().entries
            .filter { (reason, count) ->
                count > 0 && !(entity == EntityKind.OPERATION && reason == SkipReason.CATEGORY_DELETED_LOCALLY)
            }.sumOf { it.value }
    }
    return SummaryModel(transferred, number(skippedTotal), groups, notices)
}

private fun details(counters: EntityCounters, referenceAllocations: Int): String? {
    val parts = listOfNotNull(
        counters.updated.takeIf { it > 0 }?.let { "${ImportTexts.NOTE_UPDATED} ${number(it)}" },
        counters.unchanged.takeIf { it > 0 }?.let { "${ImportTexts.NOTE_UNCHANGED} ${number(it)}" },
        counters.deletedHere.takeIf { it > 0 }?.let { "${ImportTexts.NOTE_DELETED_HERE} ${number(it)}" },
        referenceAllocations.takeIf { it > 0 }?.let {
            "${ImportTexts.NOTE_REFERENCE_ALLOCATIONS} ${number(it)} ${ImportTexts.NOTE_REFERENCE_ALLOCATIONS_SUFFIX}"
        },
    )
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

private fun number(value: Int): String = groupThousands(value.toString())

private fun shownCount(value: Int): String? = if (value > 1) number(value) else null
