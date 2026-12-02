package app.moneytracker.feature.accounts.card

import app.moneytracker.core.designsystem.component.OperationAvatar
import app.moneytracker.core.designsystem.theme.CategoryColor
import app.moneytracker.core.model.category.Category
import app.moneytracker.core.model.category.CategoryId
import app.moneytracker.core.model.category.CategoryKind
import app.moneytracker.core.model.common.AuthorId
import app.moneytracker.core.model.common.RecordMeta
import app.moneytracker.core.model.operation.Operation
import app.moneytracker.core.model.operation.OperationDetails
import app.moneytracker.core.model.operation.OperationId
import app.moneytracker.feature.accounts.cashAmd
import app.moneytracker.feature.accounts.today
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val categoryMeta = RecordMeta(
    Instant.fromEpochSeconds(0),
    Instant.fromEpochSeconds(0),
    null,
    AuthorId(Uuid.parse("00000000-0000-0000-0000-0000000000a1")),
)
private val homeId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000031"))
private val internetId = CategoryId(Uuid.parse("00000000-0000-0000-0000-000000000032"))
private val home = Category(homeId, null, "Жильё", CategoryKind.EXPENSE, false, false, 2, "home", null, categoryMeta)
private val internet = Category(internetId, homeId, "Интернет", CategoryKind.EXPENSE, false, false, 5, null, null, categoryMeta)
private val categoriesById = listOf(home, internet).associateBy { it.id }
private val internetExpense = Operation(
    OperationId(Uuid.parse("00000000-0000-0000-0000-000000000101")), today,
    OperationDetails.Expense(cashAmd.id, 1_000, internetId, null), null, emptySet(), null, null, null, categoryMeta,
)

class AccountOperationsMapperTest {

    @Test
    fun `WHEN an operation has a subcategory without icon EXPECT the row avatar draws the parent's icon and colour`() {
        // Prepare
        val expected = OperationAvatar.Category("home", CategoryColor.Ochre)

        // Do
        val actual = AccountOperationsMapper.map(listOf(internetExpense), cashAmd.id, mapOf(cashAmd.id to cashAmd), categoriesById, today)
            .single().rows.single().avatar

        // Check
        assertEquals(expected, actual)
    }
}
