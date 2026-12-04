package app.moneta.feature.widgets

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey

internal val HIDE_AMOUNTS = booleanPreferencesKey("hide_amounts")
internal val CONFIGURED = booleanPreferencesKey("configured")
internal val REFRESH_STAMP = longPreferencesKey("refresh_stamp")
