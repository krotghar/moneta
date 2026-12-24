package app.moneta.connector.tool

import app.moneta.connector.ConnectorPrincipal
import app.moneta.connector.replica.AccessRevokedException
import app.moneta.connector.replica.PushNotSentException
import app.moneta.connector.replica.PushRejectedException
import app.moneta.connector.replica.PushUnconfirmedException
import app.moneta.connector.replica.RefreshFailedException
import app.moneta.connector.replica.Replica
import app.moneta.connector.replica.Replicas
import app.moneta.core.model.common.DomainException
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.slf4j.LoggerFactory
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

private val log = LoggerFactory.getLogger("app.moneta.connector")

private val REQUEST_ID_FORMAT = Regex("[A-Za-z0-9_-]{8,64}")

private const val REFRESH_FAILED = "Не удалось получить свежие данные. Ничего не изменено, попробуйте ещё раз."
private const val NOT_SENT = "Не удалось отправить изменение. Ничего не изменено, попробуйте ещё раз."
private const val UNCONFIRMED_SAFE =
    "Не удалось подтвердить запись: она могла сохраниться. Повторите с тем же request_id — дубля не будет — или проверьте."
private const val UNCONFIRMED_EDIT =
    "Не удалось подтвердить запись: она могла сохраниться. Проверьте текущее значение; для нового изменения нужен новый request_id."
private const val MAYBE_SAVED =
    "Прошлая попытка могла сохраниться, проверьте текущее значение; для нового изменения нужен новый request_id"
private const val RUNNING = "Это действие ещё выполняется. Повторите с тем же request_id чуть позже."
private const val REVOKED = "Доступ отозван в приложении. Подключите moneta заново."
private const val BUSY = "Сервер занят, попробуйте позже."
private const val BUSY_NOT_CHANGED = "Сервер занят, попробуйте позже. Ничего не изменено."
private const val INTERNAL = "Внутренняя ошибка"

private fun unconfirmed(createdOnce: Boolean) = if (createdOnce) UNCONFIRMED_SAFE else UNCONFIRMED_EDIT

// Текст самого исключения — английский и с id записей: наружу только вид отказа.
private fun refusal(e: DomainException) = when (e) {
    is DomainException.NotFound -> "Запись не найдена: возможно, её уже удалили. Ничего не изменено."
    is DomainException.InvalidInput -> "Приложение не принимает такое значение. Ничего не изменено."
    is DomainException.Conflict -> "Изменение противоречит связанным записям. Ничего не изменено."
}

/**
 * Жизнь одного вызова: реплика участника, свежие данные, обработчик, для записи — отправка с проверкой.
 * Наружу из обработчика не выходит ничего, кроме отмены; в лог не попадают параметры, тексты и id.
 */
internal class ToolRunner(
    private val replicas: Replicas,
    private val replay: ReplayGuard,
    private val clock: Clock,
    // У Claude предел вызова 240 с.
    private val timeout: Duration = 120.seconds,
) {
    /** Что известно о вызове, когда он уже прерван. */
    private class Attempt {
        var cold = false
        var requestId: String? = null
        var args = JsonObject(emptyMap())

        /** Отправка началась и не подтвердилась; значение — был ли `createOnce`. */
        var unconfirmed: Boolean? = null

        /** Ответ подтверждённой записи. */
        var response: JsonObject? = null
    }

    suspend fun call(principal: ConnectorPrincipal, tool: ConnectorTool, arguments: JsonObject?): CallToolResult {
        val name = tool.definition.name
        val start = TimeSource.Monotonic.markNow()
        val attempt = Attempt()
        val result = try {
            withTimeoutOrNull(timeout) { success(run(principal, tool, arguments ?: JsonObject(emptyMap()), attempt)) }
                // Время могло выйти уже после подтверждения.
                ?: attempt.response?.let(::success)
                ?: timedOut(principal, tool, attempt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ToolError) {
            failure(e.message.orEmpty())
        } catch (e: DomainException) {
            failure(refusal(e))
        } catch (e: Throwable) {
            // Без message и стека: в них может быть содержимое операций.
            log.error("Tool {} failed: {}", name, e.javaClass.name)
            failure(INTERNAL)
        }
        log.info(
            "Tool {}: {} in {} ms{}",
            name, if (result.isError == true) "error" else "ok", start.elapsedNow().inWholeMilliseconds,
            if (attempt.cold) ", cold" else "",
        )
        return result
    }

    private fun timedOut(principal: ConnectorPrincipal, tool: ConnectorTool, attempt: Attempt): CallToolResult {
        if (!tool.writes) return failure(BUSY)
        attempt.unconfirmed?.let { return failure(unconfirmed(it)) }
        val previous = attempt.requestId?.let { replay.peek(principal.memberId, tool.definition.name, it, attempt.args) }
        return when (previous) {
            is Claim.Answered -> success(repeated(previous.response))
            is Claim.Run -> failure(UNCONFIRMED_SAFE)
            Claim.Unsafe -> failure(MAYBE_SAVED)
            Claim.Running -> failure(RUNNING)
            null -> failure(BUSY_NOT_CHANGED)
        }
    }

    private fun repeated(response: JsonObject) = JsonObject(response + ("repeated" to JsonPrimitive(true)))

    private suspend fun run(principal: ConnectorPrincipal, tool: ConnectorTool, arguments: JsonObject, attempt: Attempt): JsonObject {
        val args = Args(arguments, tool.definition.inputSchema)
        if (!tool.writes) {
            return replicas.use(principal) { replica ->
                attempt.cold = replica.cold
                refresh(replica, tool.definition.name)
                val result = tool.run(ToolContext(replica, clock), args)
                checkSize(result)
                respond(replica, result)
            }
        }
        val requestId = args.requireText(REQUEST_ID)
        if (!REQUEST_ID_FORMAT.matches(requestId)) throw ToolError("request_id — 8–64 символа A-Z a-z 0-9 _ -")
        attempt.requestId = requestId
        val significant = JsonObject(arguments - REQUEST_ID)
        attempt.args = significant
        return replicas.use(principal) { replica ->
            // Внутри use: параллельный повтор ждёт первый вызов.
            when (val claim = replay.claim(principal, tool.definition.name, requestId, significant)) {
                is Claim.Answered -> repeated(claim.response)
                Claim.Unsafe -> throw ToolError(MAYBE_SAVED)
                Claim.Running -> throw ToolError(RUNNING)
                is Claim.Run -> write(principal, tool, args, requestId, replica, claim.afterUnknown, attempt)
            }
        }
    }

    private suspend fun write(
        principal: ConnectorPrincipal,
        tool: ConnectorTool,
        args: Args,
        requestId: String,
        replica: Replica,
        afterUnknown: Boolean,
        attempt: Attempt,
    ): JsonObject {
        val name = tool.definition.name
        val context = WriteContext(replica, clock, principal, name, requestId)
        var sending = false
        var confirmed = false
        try {
            attempt.cold = replica.cold
            try {
                refresh(replica, name)
            } catch (e: ToolError) {
                // «Ничего не изменено» нельзя говорить о повторе: прошлая попытка могла сохраниться.
                throw if (afterUnknown && e.message == REFRESH_FAILED) ToolError(UNCONFIRMED_SAFE) else e
            }
            replica.beginWrite()
            val result = try {
                tool.run(context, args).also(::checkSize)
            } catch (e: Exception) {
                if (e is ToolError || e is DomainException) replica.abandonWrite()
                throw e
            }
            sending = true
            send(replica, context)
            confirmed = true
            val response = respond(replica, result, repeated = context.repeated)
            replay.done(principal.memberId, name, requestId, response)
            attempt.response = response
            return response
        } finally {
            if (!confirmed) {
                when {
                    // Что-то принято, а что-то нет: повтор увидел бы принятое и ответил бы «готово».
                    sending && replica.partlyRejected -> replay.unknown(principal.memberId, name, requestId, createdOnce = false)
                    sending && replica.fullyRejected -> replay.forget(principal.memberId, name, requestId)
                    sending && replica.pushStarted -> {
                        replay.unknown(principal.memberId, name, requestId, context.createdOnce)
                        attempt.unconfirmed = context.createdOnce
                    }
                    else -> replay.release(principal.memberId, name, requestId)
                }
            }
        }
    }

    // До отправки: ошибка здесь значит, что ничего не сохранено.
    private fun checkSize(result: JsonObject) {
        if (result.toString().length > MAX_RESPONSE_CHARS) throw ToolError("Ответ слишком большой — уточните запрос.")
    }

    private fun respond(replica: Replica, result: JsonObject, repeated: Boolean = false): JsonObject {
        val response = LinkedHashMap(result)
        if (repeated) response["repeated"] = JsonPrimitive(true)
        val skipped = replica.skippedRecords()
        if (skipped > 0) {
            response["warning"] = JsonPrimitive("$skipped записей не удалось прочитать, цифры могут отличаться от телефона")
        }
        return JsonObject(response)
    }

    private suspend fun refresh(replica: Replica, tool: String) {
        try {
            replica.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (_: AccessRevokedException) {
            throw ToolError(REVOKED)
        } catch (_: RefreshFailedException) {
            throw ToolError(REFRESH_FAILED)
        } catch (e: Exception) {
            log.error("Tool {}: refresh failed: {}", tool, e.javaClass.name)
            throw ToolError(REFRESH_FAILED)
        }
    }

    private suspend fun send(replica: Replica, context: WriteContext) {
        val tool = context.tool
        try {
            replica.send()
        } catch (e: CancellationException) {
            throw e
        } catch (_: AccessRevokedException) {
            throw ToolError(REVOKED)
        } catch (e: PushRejectedException) {
            log.warn("Tool {}: rejected {} {}", tool, e.record.type, e.record.reason)
            val partial = if (replica.partlyRejected) " Часть изменений могла сохраниться — проверьте." else ""
            throw ToolError("Сервер не принял изменение (${e.record.type}: ${e.record.reason}).$partial")
        } catch (_: PushNotSentException) {
            throw ToolError(NOT_SENT)
        } catch (_: PushUnconfirmedException) {
            throw ToolError(unconfirmed(context.createdOnce))
        } catch (e: Exception) {
            log.error("Tool {}: send failed: {}", tool, e.javaClass.name)
            throw ToolError(if (replica.pushStarted) unconfirmed(context.createdOnce) else NOT_SENT)
        }
    }

    private fun success(response: JsonObject) = CallToolResult(content = listOf(TextContent(response.toString())))

    private fun failure(message: String) = CallToolResult(content = listOf(TextContent(message)), isError = true)
}
