package app.moneta.feature.operations.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosText
import app.moneta.core.designsystem.ios.IosTheme
import platform.Foundation.NSUserDefaults

/** Probe: what is done so that the keypad does not cut the form, by the argument of the launch `-entryForm chips` or `leave`. */
enum class IosEntryFit {
    AsIs,

    /** The payee, the tags and the comment are chips in one row: the whole form stands over the keypad. */
    Chips,

    /** The keypad leaves when the form is scrolled. */
    Leave,
    ;

    internal companion object {
        fun chosen(): IosEntryFit = when (NSUserDefaults.standardUserDefaults.stringForKey("entryForm")) {
            "chips" -> Chips
            "leave" -> Leave
            else -> AsIs
        }
    }
}

internal class FieldChip(val title: String, val symbol: String, val value: String, val onClick: () -> Unit)

/** The words of the empty ones are shown while all are empty: a value takes their room. */
@Composable
internal fun FieldChips(chips: List<FieldChip>) {
    val colors = IosTheme.colors
    val width = LocalWindowInfo.current.containerSize.width / LocalDensity.current.density
    val type = if (width < 390) IosTheme.type.footnote else IosTheme.type.subheadline
    val words = chips.all { it.value.isEmpty() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        chips.forEach { chip ->
            val filled = chip.value.isNotEmpty()
            val text = if (filled) chip.value else chip.title.takeIf { words }
            Row(
                (if (filled) Modifier.weight(1f, fill = false) else Modifier)
                    .clip(CircleShape)
                    .background(colors.cell)
                    .clickable(interactionSource = null, indication = null, onClick = chip.onClick)
                    .heightIn(min = 36.dp)
                    .padding(horizontal = 9.dp)
                    .clearAndSetSemantics {
                        contentDescription = listOf(chip.title, chip.value).filter { it.isNotEmpty() }.joinToString(", ")
                        role = Role.Button
                        onClick { chip.onClick(); true }
                    },
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MtIcon(chip.symbol, size = 18.dp, tint = if (filled) colors.tint else colors.secondary)
                if (text != null) IosText(text, type, if (filled) colors.label else colors.secondary, maxLines = 1)
            }
        }
    }
}
