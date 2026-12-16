package app.moneta.web

import org.koin.core.Koin

/** The distribution: no demo data, always the sign-in. */
internal suspend fun seedDemo(koin: Koin): Boolean = false
