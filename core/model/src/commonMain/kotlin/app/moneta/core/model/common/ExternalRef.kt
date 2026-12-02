package app.moneta.core.model.common

enum class ExternalSource { ZENMONEY }

data class ExternalRef(val source: ExternalSource, val id: String)
