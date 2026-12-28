package app.moneta.core.designsystem.undo

import app.moneta.core.model.repository.DeletedOperation
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.RecurringOperationRepository
import kotlinx.coroutines.flow.first

/** «Вернуть» of a deletion: brings [deleted] back only as this deletion has left it, else refuses with the reason. */
suspend fun OperationRepository.takeBack(deleted: DeletedOperation, recurring: RecurringOperationRepository) {
    if (restoreAll(listOf(deleted)).isNotEmpty()) return
    val handled = recurring.observeHandled().first()
    throw UndoRefused(
        if (deleted.occurrences.any { it in handled }) {
            "Не вернуть: этот платёж уже провели или пропустили"
        } else {
            "Не вернуть: операцию или её категорию с тех пор изменили или удалили"
        },
    )
}
