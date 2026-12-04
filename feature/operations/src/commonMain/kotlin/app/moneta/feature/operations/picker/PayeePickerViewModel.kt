package app.moneta.feature.operations.picker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.repository.CategoryRepository
import app.moneta.core.model.repository.OperationRepository
import app.moneta.core.model.repository.PayeeRepository
import app.moneta.core.rates.RatesCalendar
import app.moneta.feature.operations.picker.logic.CreateRule
import app.moneta.feature.operations.picker.logic.PayeeItem
import app.moneta.feature.operations.picker.logic.PayeeStats
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

internal const val ENTER_NAME_MESSAGE = "Введите название"

internal data class PayeePickerState(
    val isLoading: Boolean = true,
    val query: String = "",
    val today: LocalDate? = null,
    val isSearch: Boolean = false,
    val items: List<PayeeItem> = emptyList(),
    /** The query as a new payee name; `null` when there is nothing to create. */
    val createName: String? = null,
)

internal class PayeePickerViewModel(
    private val payees: PayeeRepository,
    operations: OperationRepository,
    categories: CategoryRepository,
    clock: Clock,
    private val kind: OperationKind,
    private val categoryId: CategoryId?,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val today = RatesCalendar.today(clock)
    private val messageChannel = Channel<String>(Channel.BUFFERED)

    /** A second tap on «Создать» while the first one is still being saved is ignored. */
    private var creating = false

    private val allItems: Flow<List<PayeeItem>> = combine(
        payees.observePayees(),
        operations.observeOperations(),
        categories.observeCategories(includeArchived = true),
    ) { payeeList, operationList, categoryList ->
        PayeeStats.build(payeeList, operationList, categoryList, kind, today, categoryId)
    }

    val state: StateFlow<PayeePickerState> = combine(allItems, query) { items, text ->
        val listing = PayeeStats.visible(items, text)
        PayeePickerState(
            isLoading = false,
            query = text,
            today = today,
            isSearch = listing.isSearch,
            items = listing.items,
            createName = text.trim().takeIf { CreateRule.canCreate(text, items.map(PayeeItem::name)) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), PayeePickerState())

    val messages: Flow<String> = messageChannel.receiveAsFlow()

    fun setQuery(text: String) {
        query.value = text
    }

    fun pickOf(item: PayeeItem): PayeePick = PayeePick(item.id, item.name, item.category?.id)

    /** An existing payee with this name (case-insensitive) is returned instead of a duplicate. */
    suspend fun create(name: String): PayeePick? {
        if (creating) return null
        creating = true
        val clean = name.trim()
        try {
            val existing = payees.findByName(clean)
            if (existing != null) {
                val known = allItems.first().firstOrNull { it.id == existing }
                return known?.let(::pickOf) ?: PayeePick(existing, clean, null)
            }
            return PayeePick(payees.create(clean), clean, null)
        } catch (error: DomainException.InvalidInput) {
            messageChannel.send(ENTER_NAME_MESSAGE)
            return null
        } finally {
            creating = false
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
