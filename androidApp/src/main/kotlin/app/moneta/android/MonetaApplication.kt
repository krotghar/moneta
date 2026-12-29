package app.moneta.android

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import app.moneta.app.startAppKoin
import app.moneta.core.database.AndroidDatabasePlatform
import app.moneta.core.model.common.UpdateServerAddress
import app.moneta.core.model.common.JoinLinkInbox
import app.moneta.core.model.common.WebLoginLinkInbox
import app.moneta.feature.reminders.AwaitingReminderWorker
import app.moneta.feature.widgets.di.widgetsModule
import org.koin.dsl.module

/**
 * One Koin graph per process, for the UI, the widgets and `SyncWorker` alike. WorkManager is initialized on demand
 * (its startup initializer is removed in the manifest): otherwise it starts before [onCreate] and may run a worker
 * before the graph exists.
 */
class MonetaApplication : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        val appContext = applicationContext
        startAppKoin(
            AndroidDatabasePlatform(appContext),
            listOf(
                module {
                    single<Context> { appContext }
                    single { JoinLinkInbox() }
                    single { WebLoginLinkInbox() }
                    single<UpdateServerAddress> { UpdateServerAddress { BuildConfig.UPDATE_SERVER_URL } }
                },
                widgetsModule,
            ),
        )
        AwaitingReminderWorker.schedule(appContext)
    }
}
