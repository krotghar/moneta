package app.moneta.sync.client.api

// Ktor's gzip encoder on native only sets the header and leaves the body as is.
internal actual val compressPushOnPlatform: Boolean = false
