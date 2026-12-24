package app.moneta.server

import app.moneta.connector.ConnectorTokenVerifier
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
    /** Подмена проверки токенов коннектора в тестах; `null` — настоящий вход. */
    val connectorVerifier: ConnectorTokenVerifier? = null,
)
