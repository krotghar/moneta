package app.moneta.feature.update

// Never called: [WebUpdatePlatform.supported] is false.
actual class Sha256Hasher actual constructor() {
    actual fun update(bytes: ByteArray, offset: Int, length: Int): Unit = error("No self-update in the browser")

    actual fun digestHex(): String = error("No self-update in the browser")
}
