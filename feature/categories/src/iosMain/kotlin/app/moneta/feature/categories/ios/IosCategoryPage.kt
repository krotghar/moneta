package app.moneta.feature.categories.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import app.moneta.core.designsystem.ios.ActionRow
import app.moneta.core.designsystem.ios.FieldRow
import app.moneta.core.designsystem.ios.FormColumn
import app.moneta.core.designsystem.ios.FormGroup
import app.moneta.core.designsystem.ios.Haptics
import app.moneta.core.designsystem.ios.IosAvatar
import app.moneta.core.designsystem.ios.IosFormPage
import app.moneta.core.designsystem.ios.IosMetrics
import app.moneta.core.designsystem.ios.IosPageBar
import app.moneta.core.designsystem.ios.IosPageHost
import app.moneta.core.designsystem.ios.IosTheme
import app.moneta.core.designsystem.ios.MenuChoice
import app.moneta.core.designsystem.ios.MenuRow
import app.moneta.core.designsystem.ios.SfSymbol
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.designsystem.mapping.categoryVisualOf
import app.moneta.core.designsystem.theme.CategoryColor
import app.moneta.core.model.category.Category
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryKind
import app.moneta.feature.categories.logic.CategoryForm
import app.moneta.feature.categories.logic.CategoryIcons
import app.moneta.feature.categories.logic.PLACEHOLDER_ICON
import app.moneta.feature.categories.state.CategoryEditorState
import app.moneta.feature.categories.state.CategoryEditorViewModel
import app.moneta.feature.categories.state.CategoryOutcome
import app.moneta.feature.categories.state.DirectoryViewModel
import kotlinx.coroutines.launch
import org.koin.core.Koin
import org.koin.core.parameter.parametersOf
import platform.UIKit.UIViewController
import kotlin.uuid.Uuid

private const val NO_GROUP = "Без группы"
private const val ICONS_IN_LINE = 7

/** A new category, in the group [parentId] if there is one, or the category [categoryId]. */
class IosCategoryPage(
    koin: Koin,
    categoryId: String?,
    parentId: String?,
    private val income: Boolean,
    host: IosPageHost,
    private val onSaved: (id: String) -> Unit = {},
) : IosFormPage(host) {
    private val id = categoryId?.let { CategoryId(Uuid.parse(it)) }
    private val model: CategoryEditorViewModel = keep(
        "editor",
        koin.get { parametersOf(id, parentId?.let { CategoryId(Uuid.parse(it)) }, if (income) CategoryKind.INCOME else CategoryKind.EXPENSE) },
    )
    private val directory: DirectoryViewModel = keep("directory", koin.get())
    private var saving by mutableStateOf(false)

    init {
        scope.launch { directory.messages.collect(host::showMessage) }
    }

    override fun save() {
        if (saving) return
        saving = true
        model.submit { outcome ->
            saving = false
            when (outcome) {
                is CategoryOutcome.Saved -> {
                    Haptics.success()
                    onSaved(outcome.id.value.toString())
                    host.close()
                }
                is CategoryOutcome.Invalid -> host.showMessage(outcome.text)
                is CategoryOutcome.Failed -> host.showMessage(outcome.text)
            }
        }
    }

    /** The sheet goes when the write has ended; a refusal is said in it. */
    private fun write(action: ((Boolean) -> Unit) -> Unit) {
        if (saving) return
        saving = true
        action { done ->
            saving = false
            if (done) host.close()
        }
    }

    override val controller: UIViewController = content(sheet = true) {
        val state by model.state.collectAsState()
        val dirty by model.dirty.collectAsState()
        val usage by directory.state.collectAsState()
        if (state == CategoryEditorState.NotFound) LaunchedEffect(Unit) { host.close() }
        val ready = state as? CategoryEditorState.Ready ?: return@content
        val form = ready.form
        val title = when {
            form.kind == CategoryKind.INCOME -> if (ready.isEdit) "Категория дохода" else "Новая категория дохода"
            ready.hasChildren -> "Группа"
            else -> if (ready.isEdit) "Категория" else "Новая категория"
        }
        val bar = IosPageBar(title, canSave = form.name.isNotBlank(), edited = dirty, saving = saving)
        LaunchedEffect(bar) { host.showPageBar(bar) }
        val stored = usage.categories.firstOrNull { it.category.id == id }?.category
        FormColumn(link) {
            Preview(form, ready.parents)
            FormGroup(
                { FieldRow("Название", form.name, model::setName, takesFocus = !ready.isEdit) },
                if (form.kind == CategoryKind.INCOME || ready.hasChildren) null else ({ GroupMenu(form, ready.parents) }),
            )
            // A subcategory is of the colour of its group.
            if (form.parentId == null) Colors(form.colorIndex)
            Icons(form)
            if (ready.isEdit && stored != null) {
                FormGroup(
                    if (stored.archived) {
                        ({ ActionRow("Вернуть из архива") { leave(dirty) { write { directory.unarchive(stored.id, it) } } } })
                    } else {
                        ({ ActionRow("В архив", destructive = true) {
                            host.ask(archiveQuestion(stored.name, ready.recurringCount, unsaved = dirty) { write { directory.archive(stored.id, it) } })
                        } })
                    },
                    if (ready.canDelete) ({ ActionRow("Удалить", destructive = true) { leave(dirty) { write { directory.deleteCategory(stored.id, it) } } } }) else null,
                )
            }
        }
    }

    @Composable
    private fun GroupMenu(form: CategoryForm, parents: List<Category>) {
        val choices = listOf(MenuChoice(NO_GROUP, form.parentId == null) { model.setParent(null) }) +
            parents.map { parent -> MenuChoice(parent.name, parent.id == form.parentId) { model.setParent(parent.id) } }
        MenuRow("Группа", parents.firstOrNull { it.id == form.parentId }?.name ?: NO_GROUP, choices)
    }

    @Composable
    private fun Preview(form: CategoryForm, parents: List<Category>) {
        val parent = parents.firstOrNull { it.id == form.parentId }?.let { categoryVisualOf(it, emptyMap()) }
        val color = parent?.color ?: CategoryColor.entries[form.colorIndex]
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            IosAvatar(sfSymbolOf(form.icon ?: parent?.icon ?: PLACEHOLDER_ICON), IosTheme.colors.category(color), 76.dp)
        }
    }

    @Composable
    private fun Colors(chosen: Int) {
        Row(Modifier.fillMaxWidth().padding(horizontal = IosMetrics.Margin).padding(top = 16.dp)) {
            CategoryColor.entries.forEach { slot ->
                val color = IosTheme.colors.category(slot)
                Box(Modifier.weight(1f).height(44.dp).choice("Цвет ${slot.ordinal + 1}", slot.ordinal == chosen) { model.setColor(slot.ordinal) }, contentAlignment = Alignment.Center) {
                    if (slot.ordinal == chosen) Box(Modifier.size(40.dp).border(2.5.dp, color, CircleShape))
                    Box(Modifier.size(31.dp).background(color, CircleShape))
                }
            }
        }
    }

    @Composable
    private fun Icons(form: CategoryForm) {
        val colors = IosTheme.colors
        Column(Modifier.padding(horizontal = IosMetrics.Margin).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CategoryIcons.chunked(ICONS_IN_LINE).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    line.forEach { icon ->
                        val chosen = icon == form.icon
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp)).background(if (chosen) colors.tint else colors.cell)
                                .choice(iconNames[icon] ?: "Значок", chosen) { model.setIcon(icon) },
                            contentAlignment = Alignment.Center,
                        ) { SfSymbol(sfSymbolOf(icon), 17f, if (chosen) colors.onTint else colors.secondary) }
                    }
                    repeat(ICONS_IN_LINE - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private fun Modifier.choice(name: String, chosen: Boolean, run: () -> Unit): Modifier {
    val choose = {
        Haptics.selection()
        run()
    }
    return clickable(interactionSource = null, indication = null, onClick = choose).clearAndSetSemantics {
        contentDescription = name
        role = Role.Button
        selected = chosen
        onClick { choose(); true }
    }
}

/** What VoiceOver calls the icons: the pictures say nothing to it. */
internal val iconNames = mapOf(
    "shopping_cart" to "Тележка", "restaurant" to "Вилка и нож", "local_cafe" to "Чашка", "local_taxi" to "Такси", "directions_car" to "Машина",
    "local_gas_station" to "Заправка", "home" to "Дом", "bolt" to "Молния", "wifi" to "Интернет", "medication" to "Лекарства",
    "subscriptions" to "Подписки", "sports_esports" to "Игры", "checkroom" to "Одежда", "pets" to "Лапа", "school" to "Учёба", "flight" to "Самолёт",
    "beach_access" to "Пляж", "redeem" to "Подарок", "payments" to "Деньги", "work" to "Портфель", "savings" to "Банк", "percent" to "Процент",
    "fitness_center" to "Спорт", "child_care" to "Ребёнок", "celebration" to "Праздник", "build" to "Инструменты", "phone_iphone" to "Телефон",
    "local_hospital" to "Больница", "theaters" to "Кино", "menu_book" to "Книга", "volunteer_activism" to "Сердце", PLACEHOLDER_ICON to "Без значка",
)
