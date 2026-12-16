package app.moneta.core.rates.di

/** The rate sources (the central bank, the market, the banks) answer this platform; the browser is refused by CORS. */
internal expect val rateSourcesReachable: Boolean
