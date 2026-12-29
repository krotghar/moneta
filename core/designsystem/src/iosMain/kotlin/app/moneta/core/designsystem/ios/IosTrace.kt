package app.moneta.core.designsystem.ios

/** Marks for the measurements of the native side; without a [sink] they cost nothing. */
object IosTrace {
    var sink: ((String) -> Unit)? = null

    fun mark(event: String) {
        sink?.invoke(event)
    }
}
