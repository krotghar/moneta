package app.moneytracker.core.model.common

enum class ExternalSource { ZENMONEY }

data class ExternalRef(val source: ExternalSource, val id: String)
