package app.moneta.feature.widgets

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

internal val HIDE_AMOUNTS = booleanPreferencesKey("hide_amounts")
internal val CONFIGURED = booleanPreferencesKey("configured")
internal val REFRESH_STAMP = longPreferencesKey("refresh_stamp")
/** The «Счёт» instance: its account (UUID string; null — the first budget account) and whether the balance is hidden. */
internal val ACCOUNT_ID = stringPreferencesKey("account_id")
internal val BALANCE_HIDDEN = booleanPreferencesKey("balance_hidden")
