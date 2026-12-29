package app.moneta.ios

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * The link between a native `UIScrollView` and the Compose list pinned inside it. The scroll view owns the gesture, the
 * inertia and the bounce, so the tab bar, the large title and a tap on the status bar behave as in any iOS app; the list
 * only follows its offset. All values are in points.
 */
@Stable
class ScrollLink {
    /** Set by the native side: the full height of the content changed. */
    var onContentHeight: (Double) -> Unit = {}

    /** Set by the native side: the list wants to stand at this offset (VoiceOver, a jump to the top). */
    var onScrollRequest: (Double, Boolean) -> Unit = { _, _ -> }

    internal var offset by mutableFloatStateOf(0f)
        private set
    internal var topInset by mutableFloatStateOf(0f)
        private set
    internal var bottomInset by mutableFloatStateOf(0f)
        private set
    internal var follow: (Float) -> Unit = {}

    /** The distance the content has moved up from its resting place; negative while it is pulled down. */
    fun scrolled(offset: Double) {
        this.offset = offset.toFloat()
        follow(this.offset)
    }

    fun insets(top: Double, bottom: Double) {
        topInset = top.toFloat()
        bottomInset = bottom.toFloat()
    }
}
