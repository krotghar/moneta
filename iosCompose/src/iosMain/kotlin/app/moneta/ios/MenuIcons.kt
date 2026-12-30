package app.moneta.ios

import app.moneta.core.designsystem.ios.NativeIcons
import platform.UIKit.UIImage

/** How the icons of the system menus opened from Compose are drawn; called once at the start. */
fun drawMenuIcons(draw: (String) -> UIImage?) {
    NativeIcons.draw = draw
}
