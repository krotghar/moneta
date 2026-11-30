package app.moneytracker.feature.backup.model

sealed interface ExportTarget {
    /** Android: Uri from ActivityResultContracts.CreateDocument, Uri.toString(). Desktop: absolute file path. */
    data class Document(val location: String) : ExportTarget

    /** Desktop: chosen directory, the file name is generated. Not supported on Android. */
    data class Directory(val path: String) : ExportTarget
}

/** Android: Uri from ActivityResultContracts.OpenDocument. Desktop: absolute file path. */
data class RestoreSource(val location: String)
