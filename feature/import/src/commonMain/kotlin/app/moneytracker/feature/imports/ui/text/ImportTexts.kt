package app.moneytracker.feature.imports.ui.text

import app.moneytracker.feature.imports.FetchErrorUi
import app.moneytracker.feature.imports.ImportFailure
import app.moneytracker.imports.zenmoney.model.EntityKind
import app.moneytracker.imports.zenmoney.model.ImportWarningKind
import app.moneytracker.imports.zenmoney.model.SkipReason

internal object ImportTexts {
    const val SCREEN_TITLE = "Импорт из Дзен-мани"
    const val RULES_TITLE = "Регулярные операции"
    const val RULES_INTRO =
        "Отмеченные правила станут регулярными операциями: они видны в ленте как запланированные и " +
            "проводятся только вашим подтверждением. В конверты бюджета они не входят — у конверта " +
            "показываются справочно. Будущие напоминания Дзен-мани не переносятся, уже проведённые " +
            "пришли обычными операциями."

    const val BACK = "Назад"
    const val CANCEL = "Отмена"
    const val START_IMPORT = "Начать импорт"
    const val RETRY = "Повторить"
    const val DONE = "Готово"
    const val SELECT_ALL = "Выбрать все"
    const val CLEAR_ALL = "Снять все"
    const val CONTINUE_WITHOUT_RULES = "Продолжить без правил"
    const val FORGET_TOKEN = "Забыть токен"
    const val SAVED_TOKEN_HINT = "Сохранённый токен будет использован, если поле пустое"
    const val SHOW_TOKEN = "Показать токен"
    const val HIDE_TOKEN = "Скрыть токен"
    const val PASTE_TOKEN = "Вставить из буфера"

    const val RULES_NOTICE = "После загрузки покажем правила регулярных операций — вы выберете, какие перенести."

    const val SUMMARY_STATUS = "Импорт завершён"
    const val SUMMARY_STATUS_NOTE = "Повторный импорт подтянет только новое, без дублей."
    const val SUMMARY_TRANSFERRED = "Перенесено"
    const val SUMMARY_TRANSFERRED_COLUMN = "новых"
    const val SUMMARY_SKIPPED = "Не перенесено"
    const val SUMMARY_NOTICES = "Обратите внимание"
    const val SUMMARY_BALANCE_MISMATCH = "Баланс не сошёлся с Дзен-мани"
    const val SUMMARY_RATES = "Курсы валют"
    const val SUMMARY_RATES_LOADED = "история загружена"
    const val SUMMARY_RATES_UNAVAILABLE =
        "Историю курсов валют загрузить не удалось. Повторите импорт позже — данные не задублируются"
    const val SUMMARY_TOKEN_NOT_SAVED =
        "Токен не удалось сохранить на устройстве — в следующий раз введите его снова"
    const val SUMMARY_OPERATIONS_WITHOUT_CATEGORY =
        "Операции перенесены без категории: категорию вы удалили здесь"
    const val ACCOUNT_WITHOUT_NAME = "Счёт без названия"

    const val NOTE_UPDATED = "обновлено"
    const val NOTE_UNCHANGED = "без изменений"
    const val NOTE_DELETED_HERE = "вы удалили здесь — не восстановлено"
    const val NOTE_REFERENCE_ALLOCATIONS = "из них справочно"
    const val NOTE_REFERENCE_ALLOCATIONS_SUFFIX = "(прошлые месяцы)"
}

/** Russian plural form: [one] for 1, 21…, [few] for 2–4, 22…, [many] for the rest (incl. 11–14). */
internal fun pluralRu(count: Int, one: String, few: String, many: String): String {
    val abs = if (count < 0) -count else count
    val lastTwo = abs % 100
    val last = abs % 10
    return when {
        lastTwo in 11..14 -> many
        last == 1 -> one
        last in 2..4 -> few
        else -> many
    }
}

internal fun EntityKind.title(): String = when (this) {
    EntityKind.ACCOUNT -> "Счета"
    EntityKind.CATEGORY -> "Категории"
    EntityKind.LABEL -> "Метки"
    EntityKind.PAYEE -> "Получатели"
    EntityKind.OPERATION -> "Операции"
    EntityKind.ALLOCATION -> "Бюджеты"
    EntityKind.RECURRING -> "Регулярные операции"
}

/** The reason is shown inside the group of [entity]; only [SkipReason.ACCOUNT_CURRENCY_LOCKED] reads differently. */
internal fun SkipReason.text(entity: EntityKind): String = when (this) {
    SkipReason.ZEN_DELETED -> "Удалены в Дзен-мани — здесь их и не было"
    SkipReason.ACCOUNT_DELETED_LOCALLY -> "Счёт удалён здесь — по нему ничего не переносится"
    SkipReason.ACCOUNT_NOT_IMPORTED -> "Счёт не перенесён, поэтому не перенесены и его записи"
    SkipReason.CATEGORY_DELETED_LOCALLY -> "Категория удалена здесь"
    SkipReason.COUNTERPARTY_MISSING -> "Долг без контрагента — не с кем связать"
    SkipReason.COUNTERPARTY_DELETED_LOCALLY -> "Контрагент долга удалён здесь"
    SkipReason.UNSUPPORTED_SHAPE -> "Запись такого вида пока не поддерживается"
    SkipReason.CURRENCY_MISMATCH -> "Валюта суммы не совпадает с валютой счёта"
    SkipReason.UNKNOWN_INSTRUMENT -> "Неизвестная валюта"
    SkipReason.INVALID_AMOUNT -> "Некорректная сумма"
    SkipReason.BUDGET_ZERO -> "Пустые строки бюджета (нулевые суммы)"
    SkipReason.BUDGET_INCOME_NOT_MOVED -> "Плановые доходы — доход и так попадает в «Свободные»"
    SkipReason.BUDGET_TOTAL_ROW -> "Общий бюджет месяца — здесь итог считается сам"
    SkipReason.BUDGET_NO_CATEGORY -> "Бюджет без категории или с неперенесённой категорией"
    SkipReason.BUDGET_BEFORE_HISTORY -> "Месяцы до первой операции"
    SkipReason.BUDGET_USER_VALUE_KEPT -> "Сумму в конверте вы задали здесь — оставлена ваша"
    SkipReason.REMINDER_NOT_SELECTED -> "Не отмечены при выборе"
    SkipReason.REMINDER_ONE_TIME -> "Разовые напоминания — переносятся только повторяющиеся"
    SkipReason.LOCAL_EDIT_NEWER -> "Вы изменили их здесь позже — оставлена ваша версия"
    SkipReason.ACCOUNT_CURRENCY_LOCKED -> when (entity) {
        EntityKind.OPERATION ->
            "Операции счёта не перенесены: валюта счёта в Дзен-мани другая, а здесь по нему уже есть операции"
        else -> "Валюта счёта в Дзен-мани другая, а здесь по нему уже есть операции — оставлен как есть"
    }
    SkipReason.ACCOUNT_KEPT_LOCAL -> "Счёт уже есть здесь — импорт существующие счета не меняет"
    SkipReason.BUDGET_CURRENCY_DIFFERS -> "Бюджет в валюте, отличной от основной"
    SkipReason.RECORD_REJECTED -> "Не прошли проверку при записи"
}

internal fun ImportWarningKind.text(): String = when (this) {
    ImportWarningKind.MAIN_CURRENCY_DIFFERS ->
        "Основная валюта здесь отличается от Дзен-мани — оставлена ваша"
    ImportWarningKind.BUDGET_INCLUDES_PLANNED ->
        "В Дзен-мани бюджет включал плановые операции. В конверты перенесены только вписанные суммы, " +
            "регулярные показываются справочно"
    ImportWarningKind.LOAN_TERMS_INCOMPLETE ->
        "У вкладов и кредитов не хватает параметров — проверьте их в счетах"
    ImportWarningKind.AMOUNTS_ROUNDED -> "Суммы с лишними знаками после запятой округлены"
    ImportWarningKind.REMINDER_POINTS_IGNORED ->
        "В правилах регулярных операций перенесено только основное расписание, дополнительные дни повтора — нет"
    ImportWarningKind.RECURRING_LINK_ONLY_ON_CREATE ->
        "Связь с регулярным правилом ставится только новым операциям, у уже перенесённых она не менялась"
    ImportWarningKind.TRANSFER_TAGS_AS_LABELS ->
        "Переводы с учётных счетов в бюджет: теги стали метками, категория не ставится"
}

internal fun FetchErrorUi.text(): String = when (this) {
    FetchErrorUi.UNAUTHORIZED ->
        "Дзен-мани не принял токен. Проверьте, что он скопирован целиком, или получите новый"
    FetchErrorUi.NETWORK -> "Нет связи с Дзен-мани. Проверьте интернет и попробуйте ещё раз"
    FetchErrorUi.SERVER -> "Сервер Дзен-мани ответил ошибкой. Попробуйте позже"
    FetchErrorUi.INVALID_RESPONSE -> "Не удалось разобрать ответ Дзен-мани. Попробуйте позже"
}

internal fun ImportFailure.title(): String = when (this) {
    ImportFailure.PREPARE_FAILED -> "Не удалось подготовить импорт"
    ImportFailure.WRITE_FAILED -> "Импорт прервался"
}

internal fun ImportFailure.text(): String = when (this) {
    ImportFailure.PREPARE_FAILED -> "Данные из Дзен-мани загрузились, но разобрать их не вышло. Попробуйте ещё раз."
    ImportFailure.WRITE_FAILED -> "Часть данных уже перенесена. Повторите — недостающее допишется без дублей."
}
