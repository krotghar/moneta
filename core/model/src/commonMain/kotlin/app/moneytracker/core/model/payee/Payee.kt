package app.moneytracker.core.model.payee

import app.moneytracker.core.model.common.ExternalRef
import app.moneytracker.core.model.common.RecordMeta
import kotlin.jvm.JvmInline
import kotlin.uuid.Uuid

@JvmInline
value class PayeeId(val value: Uuid)

data class Payee(
    val id: PayeeId,
    val name: String,
    val externalRef: ExternalRef?,
    val meta: RecordMeta,
)
