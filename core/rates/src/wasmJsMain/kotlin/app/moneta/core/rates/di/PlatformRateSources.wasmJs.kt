package app.moneta.core.rates.di

// The web gets the rates only from the sync server.
internal actual val rateSourcesReachable: Boolean = false
