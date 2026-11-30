package app.moneytracker.imports.zenmoney.importer

import kotlin.time.Instant

internal enum class LwwDecision { UNCHANGED, UPDATE, LOCAL_EDIT_NEWER }

/**
 * Last-write-wins between a live record of ours and the same record in Zenmoney:
 * identical content needs nothing, otherwise the side changed later wins.
 */
internal fun lwwDecision(ourUpdatedAt: Instant, zenChanged: Instant, sameContent: Boolean): LwwDecision = when {
    sameContent -> LwwDecision.UNCHANGED
    zenChanged > ourUpdatedAt -> LwwDecision.UPDATE
    else -> LwwDecision.LOCAL_EDIT_NEWER
}
