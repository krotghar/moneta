package app.moneta.server

import app.moneta.server.auth.TokenGenerator
import app.moneta.server.db.Db
import app.moneta.server.rates.RatesSources
import kotlin.time.Clock

class ServerDeps(
    val db: Db,
    val clock: Clock,
    val config: ServerConfig,
    val rates: RatesSources? = null,
    val tokens: TokenGenerator = TokenGenerator(),
)
