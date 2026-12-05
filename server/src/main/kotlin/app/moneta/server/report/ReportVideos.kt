package app.moneta.server.report

import app.moneta.server.ApiException
import app.moneta.sync.protocol.api.ApiErrors
import io.ktor.http.HttpStatusCode
import io.ktor.http.ContentType
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Сбой записи на диск при приёме видео: не ошибка запроса, уходит как 500 с логом. */
class VideoStorageException(cause: Throwable) : Exception(cause)

/** Файлы видео баг-репортов: приём потоком во временный `.part`, проверка по факту, имя итогового файла — `<report_id>-<n>`. */
class ReportVideos(private val dir: Path, private val maxBytes: Long) {
    init {
        Files.createDirectories(dir)
        Files.newDirectoryStream(dir, "*.part").use { stale -> stale.forEach(Files::deleteIfExists) }
    }

    /** Копирует тело части [channel] в `.part`, считая реальные байты; при любой ошибке файл удаляется. */
    suspend fun receive(type: ContentType?, channel: ByteReadChannel): Path {
        if (type == null || !type.match("video/*")) throw unsupported()
        val tmp = dir.resolve("${UUID.randomUUID()}.part")
        try {
            val total = withContext(Dispatchers.IO) {
                var total = 0L
                val buffer = ByteArray(BUFFER_BYTES)
                val out = try {
                    Files.newOutputStream(tmp)
                } catch (e: IOException) {
                    throw VideoStorageException(e)
                }
                out.use {
                    while (true) {
                        val read = channel.readAvailable(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) {
                            throw ApiException(HttpStatusCode.PayloadTooLarge, ApiErrors.BATCH_TOO_LARGE, "Video too large")
                        }
                        try {
                            it.write(buffer, 0, read)
                        } catch (e: IOException) {
                            throw VideoStorageException(e)
                        }
                    }
                }
                total
            }
            if (total == 0L) throw ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Empty video")
            return tmp
        } catch (e: Throwable) {
            Files.deleteIfExists(tmp)
            throw e
        }
    }

    /** Тип по сигнатуре первых байт: mp4/mov/3gp (`ftyp`) или webm (EBML); иначе `null`. */
    fun sniff(file: Path): String? {
        val head = ByteArray(HEAD_BYTES)
        val read = Files.newInputStream(file).use { it.readNBytes(head, 0, HEAD_BYTES) }
        if (read < HEAD_BYTES) return null
        fun at(i: Int, vararg bytes: Int) = bytes.indices.all { head[i + it] == bytes[it].toByte() }
        return when {
            at(4, 0x66, 0x74, 0x79, 0x70) -> {
                val brand = String(head, 8, 4, Charsets.ISO_8859_1)
                when {
                    brand == "qt  " -> "video/quicktime"
                    brand.startsWith("3gp") -> "video/3gpp"
                    else -> "video/mp4"
                }
            }
            at(0, 0x1A, 0x45, 0xDF, 0xA3) -> "video/webm"
            else -> null
        }
    }

    fun commit(tmp: Path, reportId: Long, n: Int) {
        Files.move(tmp, file(reportId, n), StandardCopyOption.ATOMIC_MOVE)
    }

    fun file(reportId: Long, n: Int): Path = dir.resolve("$reportId-$n")

    fun delete(reportId: Long, ns: List<Int>) {
        ns.forEach { Files.deleteIfExists(file(reportId, it)) }
    }

    private fun unsupported() = ApiException(HttpStatusCode.BadRequest, ApiErrors.BAD_REQUEST, "Unsupported video")

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
        const val HEAD_BYTES = 16
    }
}
