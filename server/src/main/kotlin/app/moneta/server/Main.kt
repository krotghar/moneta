package app.moneta.server

import app.moneta.core.rates.source.RatesSourceFactory
import app.moneta.server.db.Db
import app.moneta.server.rates.RatesSources
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlin.system.exitProcess
import kotlin.time.Clock

fun main() {
    val config = try {
        ServerConfig.fromEnv()
    } catch (e: ConfigException) {
        System.err.println(e.message)
        exitProcess(1)
    }
    val dataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = config.dbUrl
            username = config.dbUser
            password = config.dbPassword
            maximumPoolSize = 10
        },
    )
    Db.migrate(dataSource)
    val client = HttpClient(OkHttp) {
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000
            connectTimeoutMillis = 15_000
        }
    }
    val rates = RatesSources(RatesSourceFactory.official(client), RatesSourceFactory.market(client), RatesSourceFactory.banks(client))
    val deps = ServerDeps(Db(dataSource), Clock.System, config, rates)
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") { module(deps) }.start(wait = true)
}
