package app.moneta.feature.categories.logic

import app.moneta.core.model.common.DomainException

/** User-facing texts of repository errors, chosen by the action and the exception type, never by its text. */
object CategoryMessages {
    const val ENTER_NAME = "Введите название"
    const val RELEASE_FAILED = "Не удалось вернуть остаток в Свободные"
    const val NOT_SAVED = "Не удалось сохранить"
    const val CATEGORY_GONE = "Категория уже удалена"

    fun nameTaken(name: String): String = "Не вернуть: «$name» уже есть"

    fun saveCategory(error: DomainException, hasParent: Boolean): String = when (error) {
        is DomainException.Conflict ->
            if (hasParent) "У категории есть подкатегории — она может быть только верхнего уровня" else "Категорию нельзя изменить"
        is DomainException.InvalidInput ->
            if (hasParent) "Подкатегории бывают только одного уровня" else ENTER_NAME
        is DomainException.NotFound -> "Категория уже удалена"
    }

    fun deleteCategory(error: DomainException): String = when (error) {
        is DomainException.Conflict -> "Категорию нельзя удалить: в ней есть операции или подкатегории. Её можно отправить в архив."
        is DomainException.NotFound -> "Категория уже удалена"
        is DomainException.InvalidInput -> "Не удалось удалить категорию"
    }

    fun saveTag(error: DomainException): String = when (error) {
        is DomainException.InvalidInput -> ENTER_NAME
        is DomainException.NotFound -> "Метка уже удалена"
        is DomainException.Conflict -> "Не удалось сохранить метку"
    }

    fun deleteTag(error: DomainException): String = when (error) {
        is DomainException.Conflict -> "Метку нельзя удалить: она стоит на операциях. Её можно скрыть."
        is DomainException.NotFound -> "Метка уже удалена"
        is DomainException.InvalidInput -> "Не удалось удалить метку"
    }

    fun renamePayee(error: DomainException): String = when (error) {
        is DomainException.InvalidInput -> ENTER_NAME
        is DomainException.NotFound -> "Получатель уже удалён"
        is DomainException.Conflict -> "Не удалось переименовать получателя"
    }

    fun mergePayee(error: DomainException): String = when (error) {
        is DomainException.NotFound -> "Получатель уже удалён"
        is DomainException.InvalidInput, is DomainException.Conflict -> "Не удалось объединить получателей"
    }

    fun deletePayee(error: DomainException): String = when (error) {
        is DomainException.Conflict -> "Получателя нельзя удалить: у него есть операции или регулярные платежи. Его можно объединить с другим."
        is DomainException.NotFound -> "Получатель уже удалён"
        is DomainException.InvalidInput -> "Не удалось удалить получателя"
    }
}
