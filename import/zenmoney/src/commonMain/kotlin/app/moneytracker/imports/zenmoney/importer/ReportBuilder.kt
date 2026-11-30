package app.moneytracker.imports.zenmoney.importer

import app.moneytracker.imports.zenmoney.model.EntityCounters
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.SkipReason

internal class ReportBuilder {
    private class Counters {
        var created = 0
        var updated = 0
        var unchanged = 0
        var deletedHere = 0
        val skipped = mutableMapOf<SkipReason, Int>()
    }

    private val counters = EntityKind.entries.associateWith { Counters() }

    fun created(kind: EntityKind, count: Int = 1) {
        counters.getValue(kind).created += count
    }

    fun updated(kind: EntityKind, count: Int = 1) {
        counters.getValue(kind).updated += count
    }

    fun unchanged(kind: EntityKind, count: Int = 1) {
        counters.getValue(kind).unchanged += count
    }

    /** The record was deleted by the user in this app and is deliberately not brought back. */
    fun deletedHere(kind: EntityKind, count: Int = 1) {
        counters.getValue(kind).deletedHere += count
    }

    fun skipped(kind: EntityKind, reason: SkipReason, count: Int = 1) {
        val skipped = counters.getValue(kind).skipped
        skipped[reason] = (skipped[reason] ?: 0) + count
    }

    fun build(): Map<EntityKind, EntityCounters> = counters.mapValues { (_, value) ->
        EntityCounters(value.created, value.updated, value.unchanged, value.deletedHere, value.skipped.toMap())
    }
}
