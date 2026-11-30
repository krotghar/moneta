package app.moneytracker.feature.backup.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.moneytracker.core.designsystem.component.ButtonVariant
import app.moneytracker.core.designsystem.component.MtButton
import app.moneytracker.core.designsystem.icon.MtIcon

@Composable
internal fun RestoreConfirmDialog(
    confirmation: RestoreConfirmation,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { MtIcon("restore") },
        title = { Text(confirmation.title) },
        text = { Text(confirmation.text) },
        confirmButton = { MtButton("Восстановить", onConfirm, variant = ButtonVariant.Text) },
        dismissButton = { MtButton("Отмена", onCancel, variant = ButtonVariant.Text) },
    )
}
