package app.moneytracker.core.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

class AndroidDatabasePlatform(private val context: Context) : DatabasePlatform {
    override val dispatcher: CoroutineDispatcher = Dispatchers.IO

    override fun createDriver(): SqlDriver = AndroidSqliteDriver(
        schema = MoneyTrackerDatabase.Schema,
        context = context,
        name = "money-tracker.db",
        callback = object : AndroidSqliteDriver.Callback(MoneyTrackerDatabase.Schema) {
            override fun onConfigure(db: SupportSQLiteDatabase) {
                db.setForeignKeyConstraintsEnabled(true)
            }
        },
    )
}
