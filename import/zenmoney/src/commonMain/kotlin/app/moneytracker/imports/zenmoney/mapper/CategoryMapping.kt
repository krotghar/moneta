package app.moneytracker.imports.zenmoney.mapper

import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.imports.zenmoney.dto.ZenTag
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.model.MappedCategory
import app.moneytracker.imports.zenmoney.model.MappedLabel
import app.moneytracker.imports.zenmoney.model.MappedPayee
import app.moneytracker.imports.zenmoney.model.PayeeRef
import kotlin.time.Instant

private fun kindOf(tag: ZenTag): CategoryKind = when {
    tag.showIncome && tag.showOutcome -> CategoryKind.BOTH
    tag.showIncome -> CategoryKind.INCOME
    else -> CategoryKind.EXPENSE
}

/** Every tag becomes a category; parents always precede their children. */
internal fun mapCategories(diff: ZenmoneyDiff): List<MappedCategory> {
    val byId = diff.tag.associateBy { it.id }
    val result = mutableListOf<MappedCategory>()
    val placed = mutableSetOf<String>()
    val visiting = mutableSetOf<String>()

    fun place(tag: ZenTag) {
        if (tag.id in placed || !visiting.add(tag.id)) return
        val parent = tag.parent?.let { byId[it] }
        if (parent != null) place(parent)
        placed += tag.id
        result += MappedCategory(
            zenId = tag.id,
            parentZenId = parent?.id?.takeIf { it in placed && it != tag.id },
            name = tag.title,
            kind = kindOf(tag),
            archived = tag.archive,
            color = tag.color?.toInt(),
            icon = zenIconToSymbol(tag.icon),
            zenChanged = Instant.fromEpochSeconds(tag.changed),
        )
    }
    diff.tag.forEach(::place)
    return result
}

/** Tags met at position 2 or later in at least one imported operation, in dump order. */
internal fun mapLabels(diff: ZenmoneyDiff, usedLabelIds: Set<String>): List<MappedLabel> =
    diff.tag.filter { it.id in usedLabelIds }.map { tag ->
        MappedLabel(
            zenId = tag.id,
            name = tag.title,
            archived = tag.archive,
            zenChanged = Instant.fromEpochSeconds(tag.changed),
        )
    }

/** All merchants, used or not; free-text payees are resolved by the importer when an operation needs them. */
internal fun mapPayees(diff: ZenmoneyDiff): List<MappedPayee> = diff.merchant.map { merchant ->
    MappedPayee(
        ref = PayeeRef.Merchant(merchant.id),
        name = merchant.title,
        zenChanged = Instant.fromEpochSeconds(merchant.changed),
    )
}
