package app.moneta.feature.reconcile.logic

import app.moneta.core.designsystem.format.ruPlural

/** Texts of the reconciliation screens, as on the canvas. */
internal object ReconcileTexts {
    const val START_TITLE = "Сверка с выпиской"
    const val ACCOUNT_LABEL = "Счёт"
    const val PICK_FILE = "Выбрать файл выписки"
    const val PICK_FILE_HINT = "Выписка по карте из интернет-банка, файл .xls. Период и остатки возьмём из файла."
    const val OTHER_FILE = "Другой"
    const val PICK_OTHER_FILE = "Выбрать другой файл"
    const val COMPARE = "Сверить"
    const val COMPARE_HINT =
        "Сравним по сумме в валюте карты. Дата списания в банке бывает позже даты покупки — допускаем разницу до 3 дней."

    const val PERIOD = "Период"
    const val OPENING = "Остаток на начало"
    const val INFLOW = "Зачислено"
    const val OUTFLOW = "Списано"
    const val CLOSING = "Остаток на конец"

    const val ERROR_NO_TABLE_TITLE = "Не нашли в файле таблицу операций"
    const val ERROR_NO_TABLE_TEXT =
        "Похоже, это не выписка по карте. Скачайте в интернет-банке выписку за период в формате .xls и выберите её снова."
    const val ERROR_UNREADABLE_TITLE = "Не удалось прочитать файл"
    const val ERROR_UNREADABLE_TEXT = "Выберите файл выписки ещё раз."

    fun errorCurrency(statement: String, account: String) =
        "Валюта выписки $statement, у счёта $account — выберите другой счёт или файл"

    const val RESULT_TITLE = "Сверка"
    const val DIFFERENCE = "Разница"
    const val BALANCED = "Остаток сходится"
    const val DIFFERENCE_HINT = "Сойдётся, когда разберёте строки ниже."

    fun statementBalance(date: String) = "Остаток по выписке на $date"
    fun appBalance(date: String) = "В приложении на $date"
    fun moreInStatement(amount: String) = "В выписке больше на $amount"
    fun moreInApp(amount: String) = "В приложении больше на $amount"

    const val MISSING_APP_HEADER = "Есть в выписке, нет в приложении"
    const val MISSING_STATEMENT_HEADER = "Есть в приложении, нет в выписке"
    const val MATCHED_HEADER = "Совпали по сумме и дате (±3 дня)."
    const val MATCHED_MARKED = " Отмечены в ленте ✓."
    const val EMPTY_MISSING = "Всё совпало"
    const val EMPTY_MATCHED = "Здесь пусто"

    fun tabMissingApp(count: Int) = "Нет в прил. · $count"
    fun tabMissingStatement(count: Int) = "Нет в выписке · $count"
    fun tabMatched(count: Int) = "Совпало · $count"
    fun markInFeed(count: Int) = "Отметить в ленте · $count"
    fun moreOperations(count: Int) = "Ещё $count ${pluralOperations(count)}"

    private fun pluralOperations(count: Int): String = ruPlural(count, "операция", "операции", "операций")

    const val BANK_FEE = "комиссия банка"
    const val NOT_POSTED_YET = "возможно, ещё не списано"
    const val AMOUNT_DIFFERS = "сумма в выписке другая?"

    fun posted(date: String) = "списано $date"
    fun similarHint(category: String, amount: String, date: String) = "Похоже на «$category» $amount от $date — связать?"
    fun fxLine(original: String, rate: String) = "$original по курсу $rate"
    fun cardAndCount(last4: String?, count: Int): String {
        val operations = "$count ${ruPlural(count, "операция", "операции", "операций")}"
        return if (last4 == null) operations else "карта ····$last4 · $operations"
    }

    const val PICK_ROW = "Выберите строку — здесь будут её подробности, похожая операция и действия"

    const val SHEET_STATEMENT_ROW = "Строка выписки · нет в приложении"
    const val SHEET_APP_OPERATION = "Операция в приложении · нет в выписке"
    const val SHEET_DATE = "Дата операции"
    const val SHEET_AMOUNT = "Сумма операции"
    const val SHEET_AMOUNT_NOTE = "в валюте операции"
    const val SHEET_DESCRIPTION = "Описание"
    const val SHEET_SIMILAR = "Похоже на операцию в приложении"
    fun linkAndFix(amount: String) = "Связать и поправить сумму на $amount"
    const val ADD_AS_OPERATION = "Добавить новой операцией"
    const val IGNORE_ROW = "Не учитывать эту строку"
    const val KEEP = "Оставить — ещё не списано"
    const val MOVE = "Перенести на другой счёт"
    const val MOVE_TITLE = "Перенести на счёт"
    const val DELETE = "Удалить операцию"
    const val NOTE_END_OF_PERIOD =
        "Покупка в конце периода: банк мог списать её позже. Тогда она найдётся в следующей выписке."

    fun noteSimilarRow(name: String, amount: String, date: String) =
        "В выписке есть похожая строка «$name» на $amount от $date — связать можно на вкладке «Нет в прил.»"

    const val OTHER_STATEMENT = "Другой файл"
    const val MEMORY_NOTE = "Выписка и решения помнятся, пока приложение открыто"
    const val ALL_MATCHED = "Всё сошлось"
    const val ALL_SORTED = "Все строки разобраны, остаток не сходится"
    const val COLUMN_DATE = "Дата"
    const val COLUMN_STATEMENT = "В выписке"
    const val COLUMN_APP = "В приложении"
    const val COLUMN_AMOUNT = "Сумма"
    const val NONE = "нет"
    const val ADD = "Добавить"
    const val IGNORE = "Не учитывать"
    const val KEEP_SHORT = "Ещё не списано"
    const val DELETE_SHORT = "Удалить"
    const val MORE = "Другие действия"
    const val ONLY_THIS_SIDE = "Изменится только сумма этого счёта"
    const val ACCOUNT_CHANGED = "Счёт сверки изменён"
    const val STATEMENT_CHANGED = "Выписка заменена"

    fun fix(amount: String) = "Поправить: $amount"
    fun moveTo(account: String) = "Перенести: $account"
    fun todo(count: Int) = "Разобрать $count"
    fun all(count: Int) = "Все $count"
    fun markMatched(count: Int) = "Отметить совпавшие $count"

    const val UNDO = "Вернуть"
    const val MESSAGE_ROW_HIDDEN = "Строка скрыта"
    const val MESSAGE_KEPT = "Оставлена до следующей выписки"
    const val MESSAGE_DELETED = "Операция удалена"
    const val MESSAGE_FAILED = "Не удалось изменить операцию"
    const val CLOSE = "Закрыть"
    const val BACK = "Назад"
}
