package app.moneta.ios

import app.moneta.feature.widgets.ios.WidgetFeed
import app.moneta.feature.widgets.ios.WidgetFile
import kotlinx.coroutines.launch

/** The numbers of the widgets, kept in the [shared] folder; [onChange] is called when the widgets must be redrawn, on any thread. */
class WidgetsIos(moneta: MonetaIos, shared: String, onChange: () -> Unit) {
    init {
        if (moneta.failure == null) {
            val koin = moneta.koin
            val feed = WidgetFeed(koin.get(), koin.get(), koin.get(), koin.get(), WidgetFile(shared), onChange)
            moneta.beforeRest(feed::writeNow)
            moneta.scope.launch { feed.follow() }
        }
    }
}
