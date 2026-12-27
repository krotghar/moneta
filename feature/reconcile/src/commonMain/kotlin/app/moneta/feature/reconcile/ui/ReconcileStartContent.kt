package app.moneta.feature.reconcile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtExtendedFab
import app.moneta.core.designsystem.component.MtFilterChip
import app.moneta.core.designsystem.component.dashedBorder
import app.moneta.core.designsystem.component.isWideLayout
import app.moneta.core.designsystem.icon.MtIcon
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.designsystem.theme.MtShapes
import app.moneta.core.designsystem.theme.Spacing
import app.moneta.core.designsystem.theme.withCurrencyGlyphs
import app.moneta.core.model.account.AccountId
import app.moneta.feature.reconcile.logic.FileLine
import app.moneta.feature.reconcile.logic.FileLineKind
import app.moneta.feature.reconcile.logic.FileUi
import app.moneta.feature.reconcile.logic.ReconcileTexts
import app.moneta.feature.reconcile.logic.ReconcileUiState

/** «Сверка с выпиской: загрузка»: the account, the file and the FAB «Сверить». */
@Composable
internal fun ReconcileStartContent(
    state: ReconcileUiState,
    onClose: () -> Unit,
    onSelectAccount: (AccountId) -> Unit,
    onPick: () -> Unit,
    onCompare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // On a wide screen the form stays a readable column in the middle, «Сверить» at its corner.
    val bodyWidth = if (isWideLayout()) Modifier.widthIn(max = WIDE_BODY_WIDTH) else Modifier
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = Spacing.space1), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                MtIcon("close", contentDescription = ReconcileTexts.CLOSE, tint = MonetaTheme.colors.onSurface)
            }
            Text(ReconcileTexts.START_TITLE, style = MonetaTheme.typography.titleLarge, color = MonetaTheme.colors.onSurface)
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Box(bodyWidth.fillMaxHeight()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.space4),
                    verticalArrangement = Arrangement.spacedBy(Spacing.space4),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                        Text(
                            ReconcileTexts.ACCOUNT_LABEL.uppercase(),
                            style = MonetaTheme.typography.labelSmall,
                            color = MonetaTheme.colors.onSurfaceVariant,
                        )
                        val chips = @Composable {
                            state.accounts.forEach { chip ->
                                MtFilterChip(
                                    label = chip.name,
                                    selected = chip.id == state.selectedAccountId,
                                    onClick = { onSelectAccount(chip.id) },
                                    leadingIcon = chip.icon,
                                )
                            }
                        }
                        val gap = Arrangement.spacedBy(Spacing.space2)
                        // A mouse does not scroll sideways: there every account has to be on screen.
                        if (isWideLayout()) {
                            FlowRow(horizontalArrangement = gap, verticalArrangement = gap) { chips() }
                        } else {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = gap) { chips() }
                        }
                    }
                    when (val file = state.file) {
                        FileUi.Empty -> EmptyZone(onPick)
                        FileUi.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = Spacing.space6), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        is FileUi.Loaded -> {
                            LoadedCard(file, onPick)
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space2)) {
                                MtIcon("info", size = 18.dp, tint = MonetaTheme.colors.onSurfaceVariant)
                                Text(
                                    ReconcileTexts.COMPARE_HINT,
                                    style = MonetaTheme.typography.bodySmall,
                                    color = MonetaTheme.colors.onSurfaceVariant,
                                )
                            }
                        }
                        is FileUi.Error -> ErrorCard(file, onPick)
                    }
                    Box(Modifier.height(88.dp))
                }
                if (state.canCompare && state.file is FileUi.Loaded) {
                    MtExtendedFab(
                        ReconcileTexts.COMPARE,
                        onCompare,
                        Modifier.align(Alignment.BottomEnd).padding(Spacing.space4),
                        icon = "compare_arrows",
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyZone(onPick: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MtShapes.lg)
            .clickable(role = Role.Button, onClick = onPick)
            .dashedBorder(1.5.dp, colors.outline, MtShapes.lg)
            .padding(horizontal = Spacing.space4, vertical = Spacing.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.space2),
    ) {
        MtIcon("upload_file", size = 40.dp, tint = colors.primary)
        Text(ReconcileTexts.PICK_FILE, style = MonetaTheme.typography.titleMedium, color = colors.onSurface)
        Text(
            ReconcileTexts.PICK_FILE_HINT,
            style = MonetaTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoadedCard(file: FileUi.Loaded, onPick: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(MtShapes.lg).background(colors.surfaceContainerLow).padding(Spacing.space4),
        verticalArrangement = Arrangement.spacedBy(Spacing.space3),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
            MtIcon("description", tint = colors.primary)
            Column(Modifier.weight(1f)) {
                Text(
                    file.fileName,
                    style = MonetaTheme.typography.titleSmall,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(file.subtitle, style = MonetaTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            MtButton(ReconcileTexts.OTHER_FILE, onPick, variant = ButtonVariant.Text)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            file.lines.forEach { FileLineRow(it) }
        }
    }
}

@Composable
private fun FileLineRow(line: FileLine) {
    val colors = MonetaTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.space3), verticalAlignment = Alignment.CenterVertically) {
        Text(line.label, style = MonetaTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        val color = if (line.kind == FileLineKind.Income) MonetaTheme.extendedColors.amountIncome else colors.onSurface
        val style = if (line.kind == FileLineKind.Text) MonetaTheme.typography.bodyMedium else MonetaTheme.amountTypography.small
        Text(withCurrencyGlyphs(line.value), style = style, color = color, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun ErrorCard(error: FileUi.Error, onPick: () -> Unit) {
    val colors = MonetaTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.space4)) {
        Row(
            Modifier.fillMaxWidth().clip(MtShapes.lg).background(colors.errorContainer).padding(Spacing.space4),
            horizontalArrangement = Arrangement.spacedBy(Spacing.space3),
        ) {
            MtIcon("error", tint = colors.onErrorContainer)
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.space1)) {
                Text(error.title, style = MonetaTheme.typography.titleSmall, color = colors.onErrorContainer)
                error.text?.let { Text(it, style = MonetaTheme.typography.bodySmall, color = colors.onErrorContainer) }
            }
        }
        MtButton(ReconcileTexts.PICK_OTHER_FILE, onPick, variant = ButtonVariant.Outlined, icon = "upload_file")
    }
}

private val WIDE_BODY_WIDTH = 640.dp
