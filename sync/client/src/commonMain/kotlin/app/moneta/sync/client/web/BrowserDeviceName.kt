package app.moneta.sync.client.web

/** «Chrome · macOS» from the browser's user agent: the name the phone shows before approving the sign-in. */
fun browserDeviceName(userAgent: String): String {
    val browser = when {
        "Edg" in userAgent -> "Edge"
        "OPR/" in userAgent -> "Opera"
        "Firefox/" in userAgent || "FxiOS/" in userAgent -> "Firefox"
        "Chrome/" in userAgent || "CriOS/" in userAgent -> "Chrome"
        "Safari/" in userAgent -> "Safari"
        else -> null
    }
    val os = when {
        "iPhone" in userAgent -> "iPhone"
        "iPad" in userAgent -> "iPad"
        "Android" in userAgent -> "Android"
        "Mac OS X" in userAgent || "Macintosh" in userAgent -> "macOS"
        "Windows" in userAgent -> "Windows"
        "CrOS" in userAgent -> "ChromeOS"
        "Linux" in userAgent -> "Linux"
        else -> null
    }
    return listOfNotNull(browser ?: "Браузер", os).joinToString(" · ")
}

/** «ABC 123»: the code in two halves, easier to read off the screen; the phone ignores the space. */
fun formatWebCode(code: String): String =
    if (code.length < 6) code else code.substring(0, code.length / 2) + " " + code.substring(code.length / 2)
