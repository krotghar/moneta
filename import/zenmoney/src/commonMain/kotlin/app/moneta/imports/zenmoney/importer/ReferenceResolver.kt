package app.moneta.imports.zenmoney.importer

import app.moneta.core.model.account.Account
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.recurring.toInput
import app.moneta.core.model.repository.AccountRepository
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import app.moneta.core.model.repository.TagRepository
import app.moneta.core.model.tag.Tag
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import app.moneta.imports.zenmoney.model.EntityKind
import app.moneta.imports.zenmoney.model.MappedAccount
import app.moneta.imports.zenmoney.model.MappedCategory
import app.moneta.imports.zenmoney.model.MappedDetails
import app.moneta.imports.zenmoney.model.MappedLabel
import app.moneta.imports.zenmoney.model.MappedPayee
import app.moneta.imports.zenmoney.model.MappedRecurring
import app.moneta.imports.zenmoney.model.PayeeRef
import app.moneta.imports.zenmoney.model.SkipReason

internal data class ResolvedRef<T>(val id: T, val deletedLocally: Boolean)

internal data class ResolvedAccount(
    val id: AccountId,
    val currency: CurrencyCode,
    val deletedLocally: Boolean,
    val currencyLocked: Boolean = false,
)

internal sealed interface DetailsResolution {
    data class Resolved(val details: OperationDetails, val categoryDeletedLocally: Boolean) : DetailsResolution
    data class Skipped(val reason: SkipReason) : DetailsResolution
}

/**
 * Writes the reference data (accounts, categories, labels, payees, recurring rules) and remembers
 * `zenId -> our id` so that operations can be built without ever pointing at a record the user deleted.
 */
internal class ReferenceResolver(
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val tagRepository: TagRepository,
    private val payeeRepository: PayeeRepository,
    private val recurringRepository: RecurringOperationRepository,
    private val report: ReportBuilder,
) {
    private val accounts = mutableMapOf<String, ResolvedAccount>()
    private val categories = mutableMapOf<String, ResolvedRef<CategoryId>>()
    private val labels = mutableMapOf<String, ResolvedRef<TagId>>()
    private val merchants = mutableMapOf<String, ResolvedRef<PayeeId>>()
    private val merchantNames = mutableMapOf<String, String>()
    private val namedPayees = mutableMapOf<String, NamedPayee>()
    private val recurring = mutableMapOf<String, ResolvedRef<RecurringOperationId>>()

    fun liveAccountId(zenId: String): AccountId? = accounts[zenId]?.takeIf { !it.deletedLocally }?.id

    fun categoryRef(zenId: String): ResolvedRef<CategoryId>? = categories[zenId]

    fun labelIds(zenIds: List<String>): Set<TagId> =
        zenIds.mapNotNull { labels[it]?.takeIf { ref -> !ref.deletedLocally }?.id }.toSet()

    fun recurringId(zenId: String?): RecurringOperationId? =
        zenId?.let { recurring[it] }?.takeIf { !it.deletedLocally }?.id

    suspend fun writeAccounts(items: List<MappedAccount>) {
        for (item in items) {
            guarded(EntityKind.ACCOUNT) {
                val ref = zenRef(item.zenId)
                val existing = accountRepository.findByExternalRef(ref)
                if (existing == null) {
                    val id = accountRepository.create(item.input, ref)
                    accounts[item.zenId] = ResolvedAccount(id, item.input.currency, deletedLocally = false)
                    report.created(EntityKind.ACCOUNT)
                } else {
                    val locked = existing.meta.deletedAt == null && existing.currency != item.input.currency
                    accounts[item.zenId] = ResolvedAccount(
                        existing.id,
                        existing.currency,
                        existing.meta.deletedAt != null,
                        currencyLocked = locked,
                    )
                    when {
                        existing.meta.deletedAt != null -> report.deletedHere(EntityKind.ACCOUNT)
                        // The start date is computed from operations and drifts, so it is not compared.
                        existing.currency != item.input.currency ->
                            report.skipped(EntityKind.ACCOUNT, SkipReason.ACCOUNT_CURRENCY_LOCKED)
                        existing.toInput() == item.input.copy(startDate = existing.startDate) ->
                            report.unchanged(EntityKind.ACCOUNT)
                        else -> report.skipped(EntityKind.ACCOUNT, SkipReason.ACCOUNT_KEPT_LOCAL)
                    }
                }
            }
        }
    }

    suspend fun writeCategories(items: List<MappedCategory>) {
        for (item in parentsFirst(items)) guarded(EntityKind.CATEGORY) { writeCategory(item) }
    }

    private suspend fun writeCategory(item: MappedCategory) {
        val ref = zenRef(item.zenId)
        val parent = item.parentZenId?.let { categories[it] }?.takeIf { !it.deletedLocally }?.id
        val input = CategoryInput(parent, item.name, item.kind, item.archived, item.color, item.icon)
        val existing = categoryRepository.findByExternalRef(ref)
        if (existing == null) {
            categories[item.zenId] = ResolvedRef(categoryRepository.create(input, ref), deletedLocally = false)
            report.created(EntityKind.CATEGORY)
            return
        }
        categories[item.zenId] = ResolvedRef(existing.id, existing.meta.deletedAt != null)
        if (existing.meta.deletedAt != null) {
            report.deletedHere(EntityKind.CATEGORY)
            return
        }
        when (lwwDecision(existing.meta.updatedAt, item.zenChanged, existing.toInput() == input)) {
            LwwDecision.UNCHANGED -> report.unchanged(EntityKind.CATEGORY)
            LwwDecision.LOCAL_EDIT_NEWER -> report.skipped(EntityKind.CATEGORY, SkipReason.LOCAL_EDIT_NEWER)
            LwwDecision.UPDATE -> {
                categoryRepository.update(existing.id, input)
                report.updated(EntityKind.CATEGORY)
            }
        }
    }

    suspend fun writeLabels(items: List<MappedLabel>) {
        for (item in items) guarded(EntityKind.LABEL) { writeLabel(item) }
    }

    private suspend fun writeLabel(item: MappedLabel) {
        val ref = zenRef(item.zenId)
        val input = TagInput(item.name, item.archived)
        val existing = tagRepository.findByExternalRef(ref)
        if (existing == null) {
            labels[item.zenId] = ResolvedRef(tagRepository.create(input, ref), deletedLocally = false)
            report.created(EntityKind.LABEL)
            return
        }
        labels[item.zenId] = ResolvedRef(existing.id, existing.meta.deletedAt != null)
        if (existing.meta.deletedAt != null) {
            report.deletedHere(EntityKind.LABEL)
            return
        }
        when (lwwDecision(existing.meta.updatedAt, item.zenChanged, existing.toInput() == input)) {
            LwwDecision.UNCHANGED -> report.unchanged(EntityKind.LABEL)
            LwwDecision.LOCAL_EDIT_NEWER -> report.skipped(EntityKind.LABEL, SkipReason.LOCAL_EDIT_NEWER)
            LwwDecision.UPDATE -> {
                tagRepository.update(existing.id, input)
                report.updated(EntityKind.LABEL)
            }
        }
    }

    /** Merchants only; payees known by name are resolved lazily, when an operation needs them. */
    suspend fun writePayees(items: List<MappedPayee>) {
        for (item in items) {
            val ref = item.ref
            if (ref is PayeeRef.Merchant) guarded(EntityKind.PAYEE) { writeMerchant(ref.zenId, item) }
        }
    }

    private suspend fun writeMerchant(zenId: String, item: MappedPayee) {
        merchantNames[zenId] = item.name
        val ref = zenRef(zenId)
        val existing = payeeRepository.findByExternalRef(ref)
        if (existing == null) {
            merchants[zenId] = ResolvedRef(payeeRepository.create(item.name, ref), deletedLocally = false)
            report.created(EntityKind.PAYEE)
            return
        }
        merchants[zenId] = ResolvedRef(existing.id, existing.meta.deletedAt != null)
        if (existing.meta.deletedAt != null) {
            report.deletedHere(EntityKind.PAYEE)
            return
        }
        when (lwwDecision(existing.meta.updatedAt, item.zenChanged, existing.name == item.name)) {
            LwwDecision.UNCHANGED -> report.unchanged(EntityKind.PAYEE)
            LwwDecision.LOCAL_EDIT_NEWER -> report.skipped(EntityKind.PAYEE, SkipReason.LOCAL_EDIT_NEWER)
            LwwDecision.UPDATE -> {
                payeeRepository.rename(existing.id, item.name)
                report.updated(EntityKind.PAYEE)
            }
        }
    }

    suspend fun writeRecurring(items: List<MappedRecurring>) {
        for (item in items) guarded(EntityKind.RECURRING) { writeRecurringItem(item) }
    }

    private suspend fun writeRecurringItem(item: MappedRecurring) {
        val ref = zenRef(item.zenId)
        val existing = recurringRepository.findByExternalRef(ref)
        val resolved = when (val resolution = resolveDetails(item.details, existing?.details)) {
            is DetailsResolution.Skipped -> {
                report.skipped(EntityKind.RECURRING, resolution.reason)
                return
            }
            is DetailsResolution.Resolved -> resolution
        }
        val input = RecurringOperationInput(resolved.details, item.comment, item.rule, item.trackFrom)
        if (existing == null) {
            recurring[item.zenId] = ResolvedRef(recurringRepository.create(input, ref), deletedLocally = false)
            report.created(EntityKind.RECURRING)
            return
        }
        recurring[item.zenId] = ResolvedRef(existing.id, existing.meta.deletedAt != null)
        if (existing.meta.deletedAt != null) {
            report.deletedHere(EntityKind.RECURRING)
            return
        }
        // trackFrom is computed from the markers, so the LWW comparison leaves it out; it only grows.
        val trackFrom = listOfNotNull(existing.trackFrom, item.trackFrom).maxOrNull()
        val contentSame = existing.toInput().copy(trackFrom = null) == input.copy(trackFrom = null)
        when (lwwDecision(existing.meta.updatedAt, item.zenChanged, contentSame)) {
            LwwDecision.UNCHANGED -> {
                if (trackFrom != existing.trackFrom) {
                    recurringRepository.update(existing.id, existing.toInput().copy(trackFrom = trackFrom))
                }
                report.unchanged(EntityKind.RECURRING)
            }
            LwwDecision.LOCAL_EDIT_NEWER -> {
                if (trackFrom != existing.trackFrom) {
                    recurringRepository.update(existing.id, existing.toInput().copy(trackFrom = trackFrom))
                }
                report.skipped(EntityKind.RECURRING, SkipReason.LOCAL_EDIT_NEWER)
            }
            LwwDecision.UPDATE -> {
                recurringRepository.update(existing.id, input.copy(trackFrom = trackFrom))
                report.updated(EntityKind.RECURRING)
            }
        }
    }

    /** One record the storage refuses must not block the whole import. */
    private suspend inline fun guarded(kind: EntityKind, block: () -> Unit) {
        try {
            block()
        } catch (_: DomainException) {
            report.skipped(kind, SkipReason.RECORD_REJECTED)
        }
    }

    /** Turns references by zen-id into ours, or says why the record cannot be written (ТР6). */
    suspend fun resolveDetails(details: MappedDetails, current: OperationDetails? = null): DetailsResolution =
        when (details) {
        is MappedDetails.Expense -> {
            val account = accountOrSkip(details.accountZenId)
            val category = resolveCategory(details.categoryZenId)
            when {
                account.skip != null -> DetailsResolution.Skipped(account.skip)
                details.amountMinor <= 0 -> DetailsResolution.Skipped(SkipReason.INVALID_AMOUNT)
                else -> DetailsResolution.Resolved(
                    OperationDetails.Expense(
                        account.value!!.id,
                        details.amountMinor,
                        category.first,
                        optionalPayee(details.payee, (current as? OperationDetails.Expense)?.payeeId, current == null),
                        details.original,
                        details.original?.let { ConversionSource.IMPORT },
                    ),
                    category.second,
                )
            }
        }
        is MappedDetails.Income -> {
            val account = accountOrSkip(details.accountZenId)
            val category = resolveCategory(details.categoryZenId)
            when {
                account.skip != null -> DetailsResolution.Skipped(account.skip)
                details.amountMinor <= 0 -> DetailsResolution.Skipped(SkipReason.INVALID_AMOUNT)
                else -> DetailsResolution.Resolved(
                    OperationDetails.Income(
                        account.value!!.id,
                        details.amountMinor,
                        category.first,
                        optionalPayee(details.payee, (current as? OperationDetails.Income)?.payeeId, current == null),
                        details.original,
                        details.original?.let { ConversionSource.IMPORT },
                    ),
                    category.second,
                )
            }
        }
        is MappedDetails.Transfer -> resolveTransfer(details)
        is MappedDetails.Debt -> {
            val account = accountOrSkip(details.accountZenId)
            if (account.skip != null) {
                DetailsResolution.Skipped(account.skip)
            } else if (details.amountMinor <= 0) {
                DetailsResolution.Skipped(SkipReason.INVALID_AMOUNT)
            } else {
                when (val counterparty = requiredCounterparty(details.counterparty, (current as? OperationDetails.Debt)?.counterpartyId, current == null)) {
                    is Counterparty.Missing -> DetailsResolution.Skipped(counterparty.reason)
                    is Counterparty.Found -> DetailsResolution.Resolved(
                        OperationDetails.Debt(
                            account.value!!.id, details.amountMinor, details.direction, counterparty.id,
                            (current as? OperationDetails.Debt)?.categoryId?.takeIf { details.direction == DebtDirection.GIVEN },
                        ),
                        categoryDeletedLocally = false,
                    )
                }
            }
        }
    }

    private fun resolveTransfer(details: MappedDetails.Transfer): DetailsResolution {
        val from = accountOrSkip(details.fromAccountZenId)
        val to = accountOrSkip(details.toAccountZenId)
        val category = resolveCategory(details.categoryZenId)
        val fromAccount = from.value
        val toAccount = to.value
        return when {
            from.skip != null -> DetailsResolution.Skipped(from.skip)
            to.skip != null -> DetailsResolution.Skipped(to.skip)
            details.fromAmountMinor <= 0 || details.toAmountMinor <= 0 ->
                DetailsResolution.Skipped(SkipReason.INVALID_AMOUNT)
            fromAccount!!.id == toAccount!!.id -> DetailsResolution.Skipped(SkipReason.UNSUPPORTED_SHAPE)
            fromAccount.currency == toAccount.currency && details.fromAmountMinor != details.toAmountMinor ->
                DetailsResolution.Skipped(SkipReason.UNSUPPORTED_SHAPE)
            else -> DetailsResolution.Resolved(
                OperationDetails.Transfer(
                    fromAccount.id,
                    details.fromAmountMinor,
                    toAccount.id,
                    details.toAmountMinor,
                    category.first,
                ),
                category.second,
            )
        }
    }

    private class AccountLookup(val value: ResolvedAccount?, val skip: SkipReason?)

    private fun accountOrSkip(zenId: String): AccountLookup {
        val account = accounts[zenId] ?: return AccountLookup(null, SkipReason.ACCOUNT_NOT_IMPORTED)
        return when {
            account.deletedLocally -> AccountLookup(null, SkipReason.ACCOUNT_DELETED_LOCALLY)
            account.currencyLocked -> AccountLookup(null, SkipReason.ACCOUNT_CURRENCY_LOCKED)
            else -> AccountLookup(account, null)
        }
    }

    /** Category id to use and whether the user's deletion of the category was what removed it. */
    private fun resolveCategory(zenId: String?): Pair<CategoryId?, Boolean> {
        val ref = zenId?.let { categories[it] } ?: return null to false
        return if (ref.deletedLocally) null to true else ref.id to false
    }

    /** [currentId] is what an already imported record has now; it stays when a payee by name cannot be told. */
    private suspend fun optionalPayee(ref: PayeeRef?, currentId: PayeeId?, create: Boolean): PayeeId? = when (ref) {
        null -> null
        is PayeeRef.Merchant -> merchants[ref.zenId]?.takeIf { !it.deletedLocally }?.id
        is PayeeRef.Name ->
            if (!create && isLivePayee(currentId)) {
                currentId
            } else {
                when (val named = ensureNamedPayee(ref.text, create)) {
                    is NamedPayee.Live -> named.id
                    NamedPayee.Unresolved -> currentId
                    else -> null
                }
            }
    }

    private sealed interface Counterparty {
        data class Found(val id: PayeeId) : Counterparty
        data class Missing(val reason: SkipReason) : Counterparty
    }

    private suspend fun requiredCounterparty(ref: PayeeRef, currentId: PayeeId?, create: Boolean): Counterparty = when (ref) {
        is PayeeRef.Name -> if (!create && currentId != null && isLivePayee(currentId)) {
            Counterparty.Found(currentId)
        } else when (val named = ensureNamedPayee(ref.text, create)) {
            is NamedPayee.Live -> Counterparty.Found(named.id)
            NamedPayee.Unresolved ->
                currentId?.let { Counterparty.Found(it) } ?: Counterparty.Missing(SkipReason.COUNTERPARTY_MISSING)
            NamedPayee.DeletedLocally -> Counterparty.Missing(SkipReason.COUNTERPARTY_DELETED_LOCALLY)
            NamedPayee.Blank -> Counterparty.Missing(SkipReason.COUNTERPARTY_MISSING)
        }
        is PayeeRef.Merchant -> {
            val merchant = merchants[ref.zenId]
            when {
                merchant == null -> Counterparty.Missing(SkipReason.COUNTERPARTY_MISSING)
                !merchant.deletedLocally -> Counterparty.Found(merchant.id)
                else -> merchantNames[ref.zenId]?.let { payeeRepository.findByName(it) }
                    ?.let { Counterparty.Found(it) }
                    ?: Counterparty.Missing(SkipReason.COUNTERPARTY_DELETED_LOCALLY)
            }
        }
    }

    private var livePayeeIds: Set<PayeeId>? = null

    /** A payee an imported record already points at stays as it is while that payee exists. */
    private suspend fun isLivePayee(id: PayeeId?): Boolean {
        if (id == null) return false
        val known = livePayeeIds ?: payeeRepository.observePayees().first().mapTo(mutableSetOf()) { it.id }
            .also { livePayeeIds = it }
        return id in known
    }

    private sealed interface NamedPayee {
        data class Live(val id: PayeeId) : NamedPayee
        data object DeletedLocally : NamedPayee
        data object Blank : NamedPayee
        data object Unresolved : NamedPayee
    }

    /**
     * A payee known only by name has a synthetic import key, so that one the user deleted or renamed
     * is neither recreated nor duplicated. Without a key match the live payee of that name is reused.
     */
    private suspend fun ensureNamedPayee(text: String, create: Boolean): NamedPayee {
        if (text.isBlank()) return NamedPayee.Blank
        namedPayees[text]?.let { return it }
        val ref = ExternalRef(ExternalSource.ZENMONEY, "name:$text")
        val existing = payeeRepository.findByExternalRef(ref)
        val result = when {
            existing != null && existing.meta.deletedAt != null -> {
                report.deletedHere(EntityKind.PAYEE)
                NamedPayee.DeletedLocally
            }
            existing != null -> {
                report.unchanged(EntityKind.PAYEE)
                NamedPayee.Live(existing.id)
            }
            else -> {
                val byName = payeeRepository.findByName(text)
                if (byName != null) {
                    report.unchanged(EntityKind.PAYEE)
                    NamedPayee.Live(byName)
                } else if (create) {
                    report.created(EntityKind.PAYEE)
                    NamedPayee.Live(payeeRepository.create(text, ref))
                } else {
                    return NamedPayee.Unresolved
                }
            }
        }
        namedPayees[text] = result
        return result
    }

    private fun parentsFirst(items: List<MappedCategory>): List<MappedCategory> {
        val known = items.mapTo(mutableSetOf()) { it.zenId }
        val placed = mutableSetOf<String>()
        val ordered = mutableListOf<MappedCategory>()
        var remaining = items
        while (remaining.isNotEmpty()) {
            val (ready, waiting) = remaining.partition {
                it.parentZenId == null || it.parentZenId !in known || it.parentZenId in placed
            }
            if (ready.isEmpty()) {
                ordered += waiting
                break
            }
            ordered += ready
            placed += ready.map { it.zenId }
            remaining = waiting
        }
        return ordered
    }

    private fun zenRef(zenId: String) = ExternalRef(ExternalSource.ZENMONEY, zenId)

    private fun Account.toInput() =
        AccountInput(name, type, currency, inBudget, archived, startBalance.amountMinor, startDate, loanTerms)

    private fun Category.toInput() = CategoryInput(parentId, name, kind, archived, color, icon)

    private fun Tag.toInput() = TagInput(name, archived)
}
