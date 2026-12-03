package app.moneta.core.model.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

enum class RowTone { Normal, Primary, Error }

sealed interface RowProgress {
    data class Determinate(val fraction: Float) : RowProgress

    data object Indeterminate : RowProgress
}

/** A ready-made row for the settings screen; the icon names are Material Symbols ligatures. */
data class AppUpdateRow(
    val title: String,
    val subtitle: String,
    val subtitleIcon: String?,
    val tone: RowTone,
    val action: String?,
    val busy: Boolean,
    val progress: RowProgress?,
    val badge: Boolean,
    val clickable: Boolean,
)

/** The app-update row of the settings screen; `null` means there is nothing to show (no in-app updating). */
interface AppUpdates {
    fun observeRow(): Flow<AppUpdateRow?>

    fun onRowClick()

    companion object {
        val None: AppUpdates = object : AppUpdates {
            override fun observeRow(): Flow<AppUpdateRow?> = flowOf(null)

            override fun onRowClick() = Unit
        }
    }
}
