package app.moneta.sync.client

import app.moneta.core.model.common.AppVersion
import app.moneta.core.model.common.ProblemReports
import app.moneta.core.model.common.SyncServerAddress
import app.moneta.core.model.common.issueFormAddress
import app.moneta.core.model.common.issueFormUrl
import app.moneta.sync.client.engine.SyncEngine
import kotlin.coroutines.cancellation.CancellationException

/** The form next to the sync server; in a family the link is signed by this device, otherwise the form asks for a code. */
class SyncProblemReports(
    private val engine: SyncEngine,
    private val address: SyncServerAddress,
    private val version: AppVersion,
) : ProblemReports {

    override suspend fun isAvailable(): Boolean = base() != null

    override suspend fun formUrl(): String? {
        val base = base() ?: return null
        // Offline or the server refused — the form still opens and asks for a personal code.
        val token = try {
            engine.reportLink()?.token
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return issueFormUrl(base, token, version.name())
    }

    private suspend fun base(): String? = address.current()?.let(::issueFormAddress)
}
