package app.moneytracker.imports.zenmoney.api

import app.moneytracker.imports.zenmoney.ZenmoneyDiffSource
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiff
import app.moneytracker.imports.zenmoney.dto.ZenmoneyDiffParser
import app.moneytracker.imports.zenmoney.model.ZenmoneyFetchError
import app.moneytracker.imports.zenmoney.model.ZenmoneyToken
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock

class ZenmoneyApiClient(
    private val httpClient: HttpClient,
    private val clock: Clock,
) : ZenmoneyDiffSource {

    override suspend fun fetchFullDiff(token: ZenmoneyToken): ZenmoneyDiff {
        val requestBody = buildJsonObject {
            put("currentClientTimestamp", clock.now().epochSeconds)
            put("serverTimestamp", 0)
        }.toString()

        val responseText = try {
            val response = httpClient.post(DIFF_URL) {
                header(HttpHeaders.Authorization, "Bearer ${token.value}")
                contentType(ContentType.Application.Json)
                setBody(requestBody)
            }
            val status = response.status
            when {
                status.value == 401 || status.value == 403 -> throw ZenmoneyFetchError.Unauthorized()
                !status.isSuccess() -> throw ZenmoneyFetchError.Server(status.value)
            }
            response.bodyAsText()
        } catch (error: ZenmoneyFetchError) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw ZenmoneyFetchError.Network()
        }

        return try {
            withContext(Dispatchers.Default) { ZenmoneyDiffParser.parse(responseText) }
        } catch (error: SerializationException) {
            throw ZenmoneyFetchError.InvalidResponse()
        } catch (error: IllegalArgumentException) {
            throw ZenmoneyFetchError.InvalidResponse()
        }
    }

    companion object {
        const val DIFF_URL: String = "https://api.zenmoney.ru/v8/diff/"
        const val REQUEST_TIMEOUT_MILLIS: Long = 60_000
    }
}
