package app.moneta.feature.sync

/** Prefill of «Имя устройства»: the phone model on Android, «Компьютер» on desktop. */
internal expect fun defaultDeviceName(): String

/** This app is a browser tab: the server forbids it to invite and to revoke other devices. */
internal expect val isWebTab: Boolean
