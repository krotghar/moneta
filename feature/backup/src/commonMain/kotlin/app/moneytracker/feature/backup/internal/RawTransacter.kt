package app.moneytracker.feature.backup.internal

import app.cash.sqldelight.TransacterImpl
import app.cash.sqldelight.db.SqlDriver

internal class RawTransacter(driver: SqlDriver) : TransacterImpl(driver)
