package app.moneta.core.model.payee

import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.recurring.RecurringOperationId
import kotlin.time.Instant

/**
 * What a merge of [from] into [into] moved, deleted rows included; enough to take it back. [movedKey] is the import key
 * [into] got from [from]. [namesakes] are the live payees that had the name of [from] already then ([into] may be one
 * of them): they do not stand in the way of its return. [intoDeletedAt] — [into] was deleted but still had operations; the
 * merge made it live for good.
 */
data class PayeeMerge(
    val from: PayeeId,
    val into: PayeeId,
    val operations: Set<OperationId>,
    val rules: Set<RecurringOperationId>,
    val movedKey: ExternalRef?,
    val namesakes: Set<PayeeId>,
    val intoDeletedAt: Instant? = null,
)

/** [returned] — operations and rules given back, [skipped] — left alone: their payee was changed after the merge. */
data class PayeeUnmerge(val returned: Int, val skipped: Int)
