package app.moneytracker.imports.zenmoney.model

sealed class ZenmoneyFetchError(message: String) : Exception(message) {
    class Unauthorized : ZenmoneyFetchError("Zenmoney rejected the token")
    class Network : ZenmoneyFetchError("Zenmoney is unreachable")
    class Server(val code: Int) : ZenmoneyFetchError("Zenmoney server error: $code")
    class InvalidResponse : ZenmoneyFetchError("Zenmoney response could not be parsed")
}
