package app.moneta.connector.tool

import app.moneta.connector.ConnectorPrincipal
import kotlinx.serialization.json.JsonObject
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** Что делать с изменяющим вызовом, у которого такой `request_id`. */
internal sealed interface Claim {
    /** Выполнять; [afterUnknown] — прошлая попытка могла сохраниться, но повтор с `createOnce` дубля не даст. */
    data class Run(val afterUnknown: Boolean) : Claim

    /** Уже выполнено: прежний ответ. */
    data class Answered(val response: JsonObject) : Claim

    /** Прошлая попытка могла сохраниться, а повторять её нельзя. */
    data object Unsafe : Claim

    data object Running : Claim
}

/**
 * Изменяющие вызовы по участникам: повтор с тем же `request_id` не должен провести правку дважды.
 * Только в памяти: ответы содержат данные семьи.
 */
internal class ReplayGuard(private val clock: Clock, private val ttl: Duration = 24.hours, private val max: Int = 200) {
    private sealed interface State {
        data class Running(val afterUnknown: Boolean) : State
        data class Done(val response: JsonObject) : State
        data class Unknown(val createdOnce: Boolean) : State
    }

    /** [owner] — чьё устройство занимало `request_id`: при его отзыве запись удаляется. */
    private class Entry(val owner: ConnectorPrincipal, val args: JsonObject, val state: State, val at: Instant)

    private val members = HashMap<UUID, LinkedHashMap<Pair<String, String>, Entry>>()

    /** Занимает `request_id` до конца вызова, если ответ [Claim.Run]: дальше обязателен [done], [unknown], [release] или [forget]. */
    @Synchronized
    fun claim(principal: ConnectorPrincipal, tool: String, requestId: String, args: JsonObject): Claim {
        val previous = peek(principal.memberId, tool, requestId, args)
        if (previous != null && previous !is Claim.Run) return previous
        return run(principal, tool to requestId, args, afterUnknown = previous != null)
    }

    @Synchronized
    fun done(memberId: UUID, tool: String, requestId: String, response: JsonObject) =
        update(memberId, tool to requestId) { State.Done(response) }

    /** Отправка началась, а чем кончилась — неизвестно. */
    @Synchronized
    fun unknown(memberId: UUID, tool: String, requestId: String, createdOnce: Boolean) =
        update(memberId, tool to requestId) { State.Unknown(createdOnce) }

    /** Вызов кончился до отправки: всё как до [claim]. */
    @Synchronized
    fun release(memberId: UUID, tool: String, requestId: String) =
        update(memberId, tool to requestId) { if ((it as? State.Running)?.afterUnknown == true) State.Unknown(true) else null }

    /** Сервер отклонил всё: не сохранено ничего. */
    @Synchronized
    fun forget(memberId: UUID, tool: String, requestId: String) = update(memberId, tool to requestId) { null }

    /** Что известно о прошлых вызовах с этим `request_id`, не занимая его; `null` — не было. */
    @Synchronized
    fun peek(memberId: UUID, tool: String, requestId: String, args: JsonObject): Claim? {
        val entry = entry(memberId, tool to requestId) ?: return null
        if (entry.args != args) {
            throw ToolError("Этот request_id уже использован с другими параметрами; для нового действия задай новый")
        }
        return when (val state = entry.state) {
            is State.Unknown -> if (state.createdOnce) Claim.Run(afterUnknown = true) else Claim.Unsafe
            is State.Done -> Claim.Answered(state.response)
            is State.Running -> Claim.Running
        }
    }

    /** Чьи записи здесь есть: их отзыв проверяет уборка, даже если реплики уже нет. */
    @Synchronized
    fun owners(): List<ConnectorPrincipal> = members.values.flatMap { entries -> entries.values.map { it.owner } }.distinct()

    /** Отозванное устройство: его ответы и параметры не хранить. Идущий вызов не трогается — уйдёт следующей уборкой. */
    @Synchronized
    fun forgetDevice(deviceId: UUID) {
        members.values.forEach { entries -> entries.values.removeIf { it.owner.deviceId == deviceId && it.state !is State.Running } }
    }

    private fun entry(memberId: UUID, key: Pair<String, String>): Entry? {
        val entries = members[memberId] ?: return null
        val now = clock.now()
        entries.values.removeIf { now - it.at >= ttl }
        return entries[key]
    }

    private fun run(owner: ConnectorPrincipal, key: Pair<String, String>, args: JsonObject, afterUnknown: Boolean): Claim {
        val entries = members.getOrPut(owner.memberId) { LinkedHashMap() }
        entries[key] = Entry(owner, args, State.Running(afterUnknown), clock.now())
        while (entries.size > max) {
            // Забыть «неизвестный» — значит разрешить провести правку второй раз: сначала выполненные.
            val victim = entries.entries.firstOrNull { it.value.state is State.Done }
                ?: entries.entries.firstOrNull { it.value.state is State.Unknown }
                ?: break
            entries.remove(victim.key)
        }
        return Claim.Run(afterUnknown)
    }

    private fun update(memberId: UUID, key: Pair<String, String>, next: (State) -> State?) {
        val entries = members[memberId] ?: return
        val entry = entries[key] ?: return
        val state = next(entry.state)
        if (state == null) entries.remove(key) else entries[key] = Entry(entry.owner, entry.args, state, clock.now())
    }
}
