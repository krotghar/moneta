package app.moneta.feature.operations.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.designsystem.format.ruPlural
import app.moneta.core.model.common.SyncButtonKind
import app.moneta.core.model.common.SyncButtonState
import app.moneta.core.model.common.SyncControl
import app.moneta.core.model.common.SyncNowResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the sync button tells once: changes received from the family, a repeat that failed, or a way to the sync screen. */
internal sealed interface SyncButtonEvent {
    data class Received(val count: Int) : SyncButtonEvent
    data class Failed(val message: String) : SyncButtonEvent
    data object OpenSync : SyncButtonEvent
}

/** The sync button of the feed toolbar and, on a wide window, the sync line of the side panel. */
class SyncButtonViewModel(private val control: SyncControl) : ViewModel() {

    /** `null` — not in a family, no button. */
    val state: StateFlow<SyncButtonState?> = control.observeButton()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    private val eventChannel = Channel<SyncButtonEvent>(Channel.BUFFERED)
    internal val events: Flow<SyncButtonEvent> = eventChannel.receiveAsFlow()

    private var inFlight = false

    internal fun onTap() {
        val tapped = state.value ?: return
        when (tapped.kind) {
            SyncButtonKind.Running -> return
            SyncButtonKind.Attention -> eventChannel.trySend(SyncButtonEvent.OpenSync)
            SyncButtonKind.Done, SyncButtonKind.Pending, SyncButtonKind.Error -> {
                if (inFlight) return
                inFlight = true
                viewModelScope.launch {
                    try {
                        when (val result = control.syncNow()) {
                            is SyncNowResult.Synced -> if (result.received > 0) eventChannel.send(SyncButtonEvent.Received(result.received))
                            is SyncNowResult.Failed -> if (tapped.kind == SyncButtonKind.Error) eventChannel.send(SyncButtonEvent.Failed(result.message))
                        }
                    } finally {
                        inFlight = false
                    }
                }
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/** «Получено 3 изменения от семьи». */
internal fun receivedText(count: Int): String =
    "Получено $count ${ruPlural(count, "изменение", "изменения", "изменений")} от семьи"
