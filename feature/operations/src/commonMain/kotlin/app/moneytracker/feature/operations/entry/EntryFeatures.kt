package app.moneytracker.feature.operations.entry

/**
 * Tags row on the entry screen (chips and «+ метка»). The brief said there are no tags on entry, the canvas
 * draws them; the canvas wins (manager's decision). With `false` the row is hidden and a new operation is
 * created without tags; editing still keeps the tags the operation already has.
 */
internal const val TAGS_ON_ENTRY = true
