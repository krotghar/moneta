package app.moneytracker.imports.zenmoney.dto

import kotlinx.serialization.json.Json

object ZenmoneyDiffParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
    }

    fun parse(text: String): ZenmoneyDiff = json.decodeFromString(ZenmoneyDiff.serializer(), text)
}
