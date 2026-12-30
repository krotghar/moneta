package app.moneta.core.designsystem.ios

import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.UIKit.UISelectionFeedbackGenerator

object Haptics {
    private val selection = UISelectionFeedbackGenerator()
    private val notification = UINotificationFeedbackGenerator()
    private val impact = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)

    fun selection() = selection.selectionChanged()

    fun success() = notification.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)

    fun impact() = impact.impactOccurred()
}
