package app.moneta.sync.client.engine

import app.moneta.sync.protocol.merge.EntityType

/** Fields added to already synced types, with the revision that added them; a new field is one line here. */
internal object FieldRevisions {
    private val added: Map<Pair<EntityType, String>, Int> = mapOf(
        (EntityType.ACCOUNT to "goalAmount") to 1,
        (EntityType.ACCOUNT to "goalDate") to 1,
        (EntityType.ACCOUNT to "loanAmount") to 1,
        (EntityType.ACCOUNT to "loanPaymentKind") to 1,
        (EntityType.ACCOUNT to "loanPayment") to 1,
        (EntityType.OPERATION to "reconciled") to 2,
    )

    val CURRENT: Int = added.values.maxOrNull() ?: 0

    fun hasFields(type: EntityType): Boolean = added.keys.any { it.first == type }

    /** The field is not trusted locally until a full re-pull at [applied] or later reaches its revision. */
    fun isPending(type: EntityType, field: String, applied: Int): Boolean = (added[type to field] ?: 0) > applied
}
