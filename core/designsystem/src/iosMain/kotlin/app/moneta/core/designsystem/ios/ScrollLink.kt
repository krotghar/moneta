package app.moneta.core.designsystem.ios

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/** An action of a row: a swipe button, a line of its menu and an action of VoiceOver. [symbol] — a name of Material Symbols. */
class RowAction(val title: String, val symbol: String, val destructive: Boolean = false, val run: () -> Unit)

/** The menu of a held row; the place of the row is in points from the top left corner of the screen of the list. */
class RowMenu(val actions: List<RowAction>, val top: Double, val height: Double)

/**
 * The link between a native `UIScrollView` and the Compose content pinned inside it. The scroll view owns the gesture,
 * the inertia and the bounce, so the tab bar, the large title and a tap on the status bar behave as in any iOS app; the
 * content only follows its offset. All values are in points.
 */
@Stable
class ScrollLink {
    /** Set by the native side: the full height of the content changed. */
    var onContentHeight: (Double) -> Unit = {}
        set(value) {
            field = value
            // The native side may be built anew over the same content.
            if (contentHeight > 0) value(contentHeight)
        }

    /** Set by the native side: rows above the screen came, went or turned out higher; the offset follows without a move. */
    var onAdjust: (Double) -> Unit = {}

    /** Set by the native side: the content asks to stand at this offset (VoiceOver, a jump to the top). */
    var onScrollRequest: (Double, Boolean) -> Unit = { _, _ -> }

    /**
     * Set by the native side: the list goes to its anchor. Never at once: the anchor moves while the content is composed, and
     * the offset that comes back must not measure it again in the middle of that.
     */
    var onStand: () -> Unit = {}

    /** The list stands at its anchor and stays there whatever comes above; a touch of the list lets it go. */
    var standing: Boolean = false

    /** Where the anchor lies in the content: the list opens there; 0 — nothing is above it. */
    var anchorTop: Double = 0.0
        internal set(value) {
            if (field == value) return
            field = value
            if (standing) onStand()
        }

    /** Back to the anchor. */
    fun stand() {
        standing = true
        onStand()
    }

    /** Set by the native side: a row moves sideways, the list must stand still. */
    var onHold: (Boolean) -> Unit = {}

    /** The field with the cursor is the last thing of the content: once the keyboard is up, the end has to be seen. */
    var revealsEnd: Boolean = false

    /** The user took hold of the list. */
    var onDragStart: () -> Unit = {}

    internal var offset by mutableFloatStateOf(0f)
        private set
    internal var topInset by mutableFloatStateOf(0f)
        private set
    internal var bottomInset by mutableFloatStateOf(0f)
        private set

    /** What the bar at the top takes, in points. */
    val topBar: Float get() = topInset

    /** What lies over the bottom of the content: a keypad, a keyboard, the home indicator. */
    val bottomBar: Float get() = bottomInset

    /** The height of the screen of the content, under the bars too; set by [LinkedColumn]. */
    var screenHeight by mutableFloatStateOf(0f)
        internal set
    /** Outlives the composition: another tab takes the Compose content out of the window. */
    internal val heights = HeightIndex()
    internal var contentHeight = 0.0
        set(value) {
            if (field == value) return
            field = value
            onContentHeight(value)
        }
    internal var follow: (Float) -> Unit = {}
    internal var menu: (Float) -> RowMenu? = { null }

    /** The distance the content has moved up from its resting place; negative while it is pulled down. */
    fun scrolled(offset: Double) {
        this.offset = offset.toFloat()
        follow(this.offset)
    }

    fun insets(top: Double, bottom: Double) {
        topInset = top.toFloat()
        bottomInset = bottom.toFloat()
    }

    /** The menu of the row at [y]; `null` — the row has none. */
    fun menuAt(y: Double): RowMenu? = menu(y.toFloat())
}
