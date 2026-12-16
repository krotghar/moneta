package app.moneta.core.model.common

/**
 * The time zone database for kotlinx-datetime in the browser: without it `TimeZone.of("Asia/Yerevan")` fails.
 * Importing the module registers the zones; the browser entry point touches [loadTimeZones] before anything else.
 */
@JsModule("@js-joda/timezone")
private external object JsJodaTimeZoneModule : JsAny

fun loadTimeZones(): JsAny = JsJodaTimeZoneModule
