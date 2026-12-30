package app.moneta.app.more

import app.moneta.core.designsystem.text.SectionName

enum class MoreTab(val title: String) {
    Categories(SectionName.Categories.title),
    Recurring(SectionName.Recurring.short),
    Payees(SectionName.Payees.title),
    Currencies("Валюты"),
    Settings("Настройки"),
}
