package app.moneta.feature.operations.table

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.component.ButtonVariant
import app.moneta.core.designsystem.component.MtAnchoredMenu
import app.moneta.core.designsystem.component.MtButton
import app.moneta.core.designsystem.component.MtMenuEntry
import app.moneta.core.designsystem.component.MtShortcut
import app.moneta.core.designsystem.component.RuDatePickerDialog
import app.moneta.core.designsystem.format.RuDates
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.categoryId
import app.moneta.core.model.operation.primaryAccountId
import app.moneta.core.model.tag.TagId
import app.moneta.feature.operations.entry.logic.CategoryMode
import app.moneta.feature.operations.feed.FeedDetail
import app.moneta.feature.operations.feed.FilterChoices
import app.moneta.feature.operations.table.logic.BulkContext
import app.moneta.feature.operations.table.logic.BulkRules
import app.moneta.feature.operations.table.logic.BulkSkip
import app.moneta.feature.operations.table.logic.CategoryMenu
import app.moneta.feature.operations.table.logic.FieldEdit
import app.moneta.feature.operations.table.logic.PostSkip
import app.moneta.feature.operations.table.logic.TableRow
import app.moneta.feature.operations.table.logic.deleteQuestion
import app.moneta.feature.operations.table.logic.skipReasons
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.yearMonth
import kotlin.uuid.Uuid

/** What the bar of the marked rows changes. */
internal enum class BulkField { Category, Account, Tags, Date }

/** A dialog over the marked rows; [keys] — the ones marked when it was asked for. */
internal sealed interface BulkAsk {
    val keys: Set<String>

    class Delete(override val keys: Set<String>, val question: String) : BulkAsk
    class Date(override val keys: Set<String>) : BulkAsk
}

/** The keys that act on the marked rows instead of the current one; `null` — nothing is marked, or the key is another. */
internal fun TableHost.bulkKey(shortcut: MtShortcut): Boolean? {
    if (selected().isEmpty()) return null
    return when (shortcut) {
        MtShortcut(Key.C) -> {
            openBulk(BulkField.Category)
            true
        }
        MtShortcut(Key.Delete), MtShortcut(Key.Backspace, command = true) -> {
            if (!heldDelete()) deleteSelected()
            true
        }
        else -> null
    }
}

internal fun TableHost.openBulk(field: BulkField) {
    val keys = selected().mapTo(mutableSetOf()) { it.key }
    if (keys.isEmpty()) return
    leaveField()
    // The bar may not be drawn yet: the key comes right after the marking one.
    val anchor = barAnchors[field] ?: Rect(tableArea.bottomLeft, tableArea.bottomRight)
    menu = TableMenu.Bulk(field, keys, anchor)
}

/** Of the rows an action was chosen for, those still marked and shown. */
private fun TableHost.picked(keys: Set<String>): List<TableRow> = selected().filter { it.key in keys }

private fun TableHost.apply(keys: Set<String>, edit: FieldEdit) {
    val rows = picked(keys)
    val base = base ?: return
    if (rows.isEmpty()) return
    val operations = rows.mapNotNull { it.operation }
    leaveField()
    edits.bulk.apply(
        operations.mapTo(mutableSetOf()) { it.id }, rows.size - operations.size, edit, base.uncategorizedIds, incomeOnly(operations),
    )
}

private fun incomeOnly(operations: List<Operation>): Boolean = operations.isNotEmpty() && operations.all { it.details is OperationDetails.Income }

internal fun TableHost.deleteSelected() {
    val rows = selected()
    if (rows.isEmpty()) return
    leaveField()
    val keys = rows.mapTo(mutableSetOf()) { it.key }
    val operations = rows.mapNotNull { it.operation }
    val question = deleteQuestion(operations.size, operations.count { it.reconciled })
    if (question == null) deletePicked(keys) else bulkAsk = BulkAsk.Delete(keys, question)
}

private fun TableHost.deletePicked(keys: Set<String>) {
    val rows = picked(keys)
    if (rows.isEmpty()) return
    val ids = rows.mapNotNullTo(mutableSetOf()) { it.operation?.id }
    delete(ids, planned = rows.size - ids.size)
}

/** «Провести» of the marked payments; a second click while they are being posted does nothing. */
internal fun TableHost.postSelected() {
    val occurrences = selected().mapNotNull { it.occurrence }.filter { busy.add(FeedDetail.Planned(it.key).encode()) }
    if (occurrences.isEmpty()) return
    leaveField()
    val keys = occurrences.map { FeedDetail.Planned(it.key).encode() }
    edits.bulk.post(occurrences.map { it.key }).invokeOnCompletion { keys.forEach(busy::remove) }
}

/** How many of the marked payments «Провести» would post now, and why the rest would wait. */
internal fun postEstimate(base: TableBase, rows: List<TableRow>): Pair<Int, Map<PostSkip, Int>> {
    val skips = rows.mapNotNull { it.occurrence }.map { PostSkip.of(it, base.postWay(it), base.refs.today) }
    return skips.count { it == null } to skips.filterNotNull().groupingBy { it }.eachCount()
}

/**
 * Which of [rows] would take a change of [field], judged by what is on the screen: the write judges again by what is in
 * the database.
 */
internal class BulkEstimate(val fitting: List<Operation>, private val asked: Int, private val skipped: Map<BulkSkip, Int>) {
    /** «Изменится 9 из 11 · 2 сверены»; `null` when all of them would. */
    val header: String?
        get() = if (fitting.size == asked) null else listOfNotNull("Изменится ${fitting.size} из $asked", skipReasons(skipped)).joinToString(" · ")

    companion object {
        fun of(base: TableBase, rows: List<TableRow>, field: BulkField): BulkEstimate {
            val operations = rows.mapNotNull { it.operation }
            val context = BulkContext(
                base.refs.names.accounts, base.refs.names.categories, base.uncategorizedIds, base.goalOperations, base.refs.today,
                incomeOnly(operations),
            )
            val skips = operations.map { it to BulkRules.skip(it, probe(it, field, base.refs.today), context) }
            val skipped = skips.mapNotNull { it.second }.groupingBy { it }.eachCount()
            val planned = rows.size - operations.size
            return BulkEstimate(
                skips.filter { it.second == null }.map { it.first },
                rows.size,
                if (planned > 0) skipped + (BulkSkip.Planned to planned) else skipped,
            )
        }

        /** A change of [field] that the rules judge by the operation alone. */
        private fun probe(operation: Operation, field: BulkField, today: LocalDate): FieldEdit = when (field) {
            BulkField.Category -> FieldEdit.SetCategory(null)
            BulkField.Account -> FieldEdit.SetAccount(operation.details.primaryAccountId())
            BulkField.Date -> FieldEdit.SetDate(today)
            // Any operation takes any tag.
            BulkField.Tags -> FieldEdit.SetTag(anyTag, on = true)
        }
    }
}

@Composable
internal fun BulkMenu(host: TableHost, content: TableUiState.Content, menu: TableMenu.Bulk, close: () -> Unit) {
    val rows = host.selected().filter { it.key in menu.keys }
    val estimate = BulkEstimate.of(content.base, rows, menu.field)
    val header = listOfNotNull(estimate.header?.let(MtMenuEntry::Header))
    when (menu.field) {
        BulkField.Category -> BulkCategory(host, content.base, menu, estimate, header, close)
        BulkField.Account -> MtAnchoredMenu(menu.anchor, header + bulkAccounts(host, content.base, menu, estimate), close, width = 330.dp)
        BulkField.Tags -> {
            val entries = bulkTags(host, content.base, menu, estimate)
            MtAnchoredMenu(menu.anchor, header + entries, close, searchHint = "Метка".takeIf { entries.size > FilterChoices.SEARCH_FROM })
        }
        BulkField.Date -> MtAnchoredMenu(menu.anchor, header + bulkDates(host, content.base, menu), close, width = 260.dp)
    }
}

@Composable
private fun BulkCategory(
    host: TableHost,
    base: TableBase,
    menu: TableMenu.Bulk,
    estimate: BulkEstimate,
    header: List<MtMenuEntry>,
    close: () -> Unit,
) {
    val operations = estimate.fitting
    val month = operations.map { it.date.yearMonth }.distinct().singleOrNull()
    val envelopes = month?.let { remember(host, it) { host.model.envelopes(it) }.collectAsState(emptyMap()).value }.orEmpty()
    val extended = MonetaTheme.extendedColors
    val selected = host.selected().mapNotNull { it.operation }
    val categories = operations.map { it.details.categoryId() }.distinct()
    val entries = CategoryMenu.entries(
        mode = if (incomeOnly(selected)) CategoryMode.Income else CategoryMode.Expense,
        categories = base.refs.categories,
        // Nothing is marked as chosen when they differ.
        current = if (categories.size == 1) categories.single() else CategoryId.UNCATEGORIZED,
        guess = operations.map { base.usualCategory(it) }.distinct().singleOrNull(),
        envelopes = envelopes.mapValues { it.value.available.total },
        colorOf = { extended.category(it) },
        onPick = { host.apply(menu.keys, FieldEdit.SetCategory(it)) },
    )
    MtAnchoredMenu(menu.anchor, header + entries, close, searchHint = "Категория: начните печатать", width = 340.dp)
}

/** Live accounts in the currencies of the operations that can move. */
private fun bulkAccounts(host: TableHost, base: TableBase, menu: TableMenu.Bulk, estimate: BulkEstimate): List<MtMenuEntry> {
    val accounts = base.refs.names.accounts
    val own = estimate.fitting.map { it.details.primaryAccountId() }.distinct()
    val currencies = own.mapNotNull { accounts[it]?.currency }.distinct()
    return base.refs.accounts.filter { !it.archived && it.currency in currencies }.map { account ->
        MtMenuEntry.Item(
            account.name,
            trailing = account.currency.value.takeIf { currencies.size > 1 },
            selected = own.singleOrNull() == account.id,
        ) { host.apply(menu.keys, FieldEdit.SetAccount(account.id)) }
    }
}

/** A tag all of them have is taken off by a click; otherwise it is put on those without it. */
private fun bulkTags(host: TableHost, base: TableBase, menu: TableMenu.Bulk, estimate: BulkEstimate): List<MtMenuEntry> {
    val operations = estimate.fitting
    val tags = base.refs.names.tags.values.filter { tag -> !tag.archived || operations.any { tag.id in it.tagIds } }
        .sortedBy { it.name.lowercase() }
    if (tags.isEmpty()) return listOf(MtMenuEntry.Header("Меток пока нет: новая добавляется в форме"))
    return tags.map { tag ->
        val having = operations.count { tag.id in it.tagIds }
        val all = operations.isNotEmpty() && having == operations.size
        MtMenuEntry.Item(
            tag.name,
            icon = if (tag.name == ASSISTANT_TAG) "smart_toy" else "sell",
            trailing = "у $having из ${operations.size}".takeIf { having in 1..<operations.size },
            selected = all,
        ) { host.apply(menu.keys, FieldEdit.SetTag(tag.id, !all)) }
    }
}

private fun bulkDates(host: TableHost, base: TableBase, menu: TableMenu.Bulk): List<MtMenuEntry> {
    val today = base.refs.today
    val days = listOf("Сегодня" to 0, "Вчера" to 1, "Позавчера" to 2, "Неделю назад" to 7)
    return days.map { (title, ago) ->
        val date = today.minus(DatePeriod(days = ago))
        MtMenuEntry.Item(title, trailing = RuDates.dayMonthShort(date, today)) { host.apply(menu.keys, FieldEdit.SetDate(date)) }
    } + MtMenuEntry.Item("Выбрать…", icon = "calendar_month") { host.bulkAsk = BulkAsk.Date(menu.keys) }
}

@Composable
internal fun BulkDialogs(host: TableHost, content: TableUiState.Content) {
    val ask = host.bulkAsk ?: return
    val close = {
        if (host.bulkAsk === ask) host.bulkAsk = null
        host.table.focus()
    }
    // Without its rows the dialog would still hold back the keys of the section.
    if (host.selected().none { it.key in ask.keys }) {
        LaunchedEffect(ask) { close() }
        return
    }
    when (ask) {
        is BulkAsk.Delete -> {
            val colors = MonetaTheme.colors
            AlertDialog(
                onDismissRequest = close,
                text = { Text(ask.question) },
                confirmButton = {
                    MtButton("Удалить", { close(); host.deletePicked(ask.keys) }, variant = ButtonVariant.Text, contentColor = colors.error)
                },
                dismissButton = { MtButton("Отмена", close, variant = ButtonVariant.Text) },
            )
        }
        is BulkAsk.Date -> RuDatePickerDialog(
            initial = content.base.refs.today,
            onPick = { date ->
                close()
                host.apply(ask.keys, FieldEdit.SetDate(date))
            },
            onDismiss = close,
            maxDate = content.base.refs.today,
        )
    }
}

private val anyTag = TagId(Uuid.fromLongs(0, 0))
