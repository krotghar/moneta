package app.moneta.core.model.operation

import app.moneta.core.model.account.AccountId
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.tag.TagId
import kotlinx.datetime.LocalDate
import kotlin.jvm.JvmInline
import kotlin.time.Instant
import kotlin.uuid.Uuid

@JvmInline
value class OperationId(val value: Uuid)

data class OperationInput(
    val date: LocalDate,
    val details: OperationDetails,
    val comment: String?,
    val tagIds: Set<TagId>,
)

data class Operation(
    val id: OperationId,
    val date: LocalDate,
    val details: OperationDetails,
    val comment: String?,
    val tagIds: Set<TagId>,
    val recurringOperationId: RecurringOperationId?,
    val originalPayee: String?,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
    /** Set by a statement reconciliation; cleared when the amount, date or account changes. */
    val reconciled: Boolean = false,
)

data class NewOperation(
    val input: OperationInput,
    val externalRef: ExternalRef?,
    val originalPayee: String?,
    val recurringOperationId: RecurringOperationId?,
    /** Creation time to keep for an imported record; `null` means "now". */
    val createdAt: Instant? = null,
)

data class OperationFilter(
    val accountId: AccountId? = null,
    val categoryId: CategoryId? = null,
    val onlyUncategorized: Boolean = false,
    val payeeId: PayeeId? = null,
    val tagId: TagId? = null,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val kind: OperationKind? = null,
)
