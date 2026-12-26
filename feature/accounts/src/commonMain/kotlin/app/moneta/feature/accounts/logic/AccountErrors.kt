package app.moneta.feature.accounts.logic

import app.moneta.core.model.common.DomainException

/** User-facing texts of repository errors, chosen by the action and the exception type, not by its text. */
internal object AccountErrors {
    const val NOT_FOUND = "Счёт не найден"
    const val SAVE_FAILED = "Не удалось сохранить счёт"
    const val SAVED_IN_PART = "Счёт создан, но сохранилось не всё. Нажмите «Сохранить» ещё раз"

    fun forSave(error: DomainException): String = when (error) {
        is DomainException.Conflict -> "Валюту нельзя сменить: у счёта есть операции. Заведите новый счёт в нужной валюте."
        is DomainException.InvalidInput -> "Проверьте поля счёта"
        is DomainException.NotFound -> NOT_FOUND
    }

    fun forDelete(error: DomainException): String = when (error) {
        is DomainException.Conflict -> "Счёт нельзя удалить: на него ссылаются операции. Его можно скрыть."
        is DomainException.InvalidInput -> "Проверьте поля счёта"
        is DomainException.NotFound -> NOT_FOUND
    }
}
