package app.moneta.core.model.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Общий поток на всех подписчиков: источник собирается, пока есть хоть один, а когда ушёл последний, источник
 * отменяется и значение забывается сразу же (следующая подписка начнёт новое поколение). Ошибки источника проходят
 * через [Result], чтобы упасть у подписчика, а не в [scope].
 */
fun <T> Flow<T>.shareLatest(scope: CoroutineScope): Flow<T> {
    val upstream = this
    val mutex = Mutex()
    var count = 0
    var generation: Generation<T>? = null
    return flow {
        val mine = mutex.withLock {
            count++
            generation ?: Generation<T>().also { created ->
                created.job = scope.launch {
                    upstream.map { Result.success(it) }
                        .catch { emit(Result.failure(it)) }
                        .collect { created.values.emit(it) }
                }
                generation = created
            }
        }
        try {
            emitAll(mine.values.map { it.getOrThrow() })
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    count--
                    if (count == 0) {
                        mine.job.cancel()
                        generation = null
                    }
                }
            }
        }
    }
}

private class Generation<T> {
    val values = MutableSharedFlow<Result<T>>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    lateinit var job: Job
}
