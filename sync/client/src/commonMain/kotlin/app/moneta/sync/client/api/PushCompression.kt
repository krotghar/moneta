package app.moneta.sync.client.api

/** Gzip of push bodies; the browser sends them as is (the server accepts both). */
internal expect val compressPushOnPlatform: Boolean
