package app.moneta.core.designsystem.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.CategoryColor

/** The part of the circle its icon takes, as in `CategoryAvatar`. */
private const val ICON_PART = 0.6f

/** The round sign of a category, a transfer or a debt; [icon] — a name of Material Symbols. */
@Composable
fun IosAvatar(icon: String, color: CategoryColor, size: Dp = 32.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(IosTheme.colors.circle(color), CircleShape), contentAlignment = Alignment.Center) {
        MtIcon(icon, size = size * ICON_PART, tint = IosTheme.colors.onCircle)
    }
}

/** The sign at the start of a row; none at the accessibility sizes, where the text needs the whole width. */
@Composable
fun RowAvatar(icon: String, color: CategoryColor) {
    if (!IosTheme.type.huge) IosAvatar(icon, color)
}
