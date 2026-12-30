package app.moneta.core.designsystem.text

/** Names of the sections of «Ещё»; [short] — where the full one does not fit. */
enum class SectionName(val title: String, val short: String = title) {
    Categories("Категории и метки"),
    Recurring("Регулярные платежи", "Регулярные"),
    Payees("Получатели"),
    Rates("Курсы валют"),
}
