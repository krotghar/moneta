package app.moneta.app.more

import app.moneta.app.palette.ShellOverlayState
import org.koin.dsl.module

val moreModule = module {
    single { MoreRequests() }
    single { ShellOverlayState() }
}
