package app.moneta.core.database

import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlCategoryRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlPayeeRepository
import app.moneta.core.database.repository.SqlTagRepository
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.category.CategoryId
import app.moneta.core.model.category.CategoryInput
import app.moneta.core.model.category.CategoryKind
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.RecordMeta
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import app.moneta.core.model.operation.ConversionSource
import app.moneta.core.model.operation.DebtDirection
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.operation.OperationKind
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

private val NOW = Instant.fromEpochMilliseconds(1_700_000_000_000)
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")
private val USD = CurrencyCode("USD")

private val amdAccountUuid = Uuid.parse("00000000-0000-0000-0000-000000000011")
private val usdAccountUuid = Uuid.parse("00000000-0000-0000-0000-000000000012")
private val secondAmdAccountUuid = Uuid.parse("00000000-0000-0000-0000-000000000013")
private val categoryUuid = Uuid.parse("00000000-0000-0000-0000-000000000031")
private val payeeUuid = Uuid.parse("00000000-0000-0000-0000-000000000041")
private val tagUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000051")
private val tagUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000052")
private val operationUuid1 = Uuid.parse("00000000-0000-0000-0000-000000000061")
private val operationUuid2 = Uuid.parse("00000000-0000-0000-0000-000000000062")
private val operationUuid3 = Uuid.parse("00000000-0000-0000-0000-000000000063")

private val amdAccount = AccountId(amdAccountUuid)
private val usdAccount = AccountId(usdAccountUuid)
private val secondAmdAccount = AccountId(secondAmdAccountUuid)
private val category = CategoryId(categoryUuid)
private val payee = PayeeId(payeeUuid)
private val tag1 = TagId(tagUuid1)
private val tag2 = TagId(tagUuid2)

private val zmOperation = ExternalRef(ExternalSource.ZENMONEY, "zm-op-1")
private val date = LocalDate(2026, 11, 10)
private val meta = RecordMeta(NOW, NOW, null, authorId)

private val expenseInput = OperationInput(
    date = date,
    details = OperationDetails.Expense(amdAccount, 1_500, category, payee),
    comment = "lunch",
    tagIds = setOf(tag1),
)
private val incomeInput = OperationInput(
    date = date,
    details = OperationDetails.Income(amdAccount, 250_000, null, null),
    comment = null,
    tagIds = emptySet(),
)
private val transferInput = OperationInput(
    date = date,
    details = OperationDetails.Transfer(usdAccount, 1_000, amdAccount, 403_250, null),
    comment = null,
    tagIds = emptySet(),
)
private val debtInput = OperationInput(
    date = date,
    details = OperationDetails.Debt(amdAccount, 20_000, DebtDirection.GIVEN, payee),
    comment = "loan",
    tagIds = emptySet(),
)
private val givenDebtWithCategory = debtInput.copy(
    details = OperationDetails.Debt(amdAccount, 20_000, DebtDirection.GIVEN, payee, category),
)
private val givenDebtWithSystemCategory = debtInput.copy(
    details = OperationDetails.Debt(amdAccount, 20_000, DebtDirection.GIVEN, payee, CategoryId.UNCATEGORIZED),
)
private val expenseWithOtherTag = expenseInput.copy(tagIds = setOf(tag2))
private val sameCurrencyTransferWithDifferentAmounts = OperationInput(
    date = date,
    details = OperationDetails.Transfer(amdAccount, 1_000, secondAmdAccount, 900, null),
    comment = null,
    tagIds = emptySet(),
)
private val expenseWithSystemCategory = OperationInput(
    date = date,
    details = OperationDetails.Expense(amdAccount, 100, CategoryId.UNCATEGORIZED, null),
    comment = null,
    tagIds = emptySet(),
)
private val usdPurchase = Money(2_500, USD)
private val expenseInDollars = OperationInput(
    date = date,
    details = OperationDetails.Expense(amdAccount, 906_250, category, null, usdPurchase, ConversionSource.BANK_CARD),
    comment = null,
    tagIds = emptySet(),
)
private val expenseInDollarsCorrected = expenseInDollars.copy(
    details = OperationDetails.Expense(amdAccount, 905_000, category, null, usdPurchase, ConversionSource.MANUAL),
)
private val incomeInDollars = OperationInput(
    date = date,
    details = OperationDetails.Income(amdAccount, 3_580_000, null, null, Money(10_000, USD), ConversionSource.CBA),
    comment = null,
    tagIds = emptySet(),
)
private val expenseWithOriginalInAccountCurrency = OperationInput(
    date = date,
    details = OperationDetails.Expense(usdAccount, 2_500, null, null, usdPurchase, ConversionSource.MANUAL),
    comment = null,
    tagIds = emptySet(),
)

private val expenseWithOtherAmount = expenseInput.copy(
    details = OperationDetails.Expense(amdAccount, 1_600, category, payee),
)
private val expenseOnOtherDate = expenseInput.copy(date = LocalDate(2026, 11, 11))
private val expenseOnOtherAccount = expenseInput.copy(
    details = OperationDetails.Expense(secondAmdAccount, 1_500, category, payee),
)
private val expenseWithOtherCommentAndCategory = expenseInput.copy(
    details = OperationDetails.Expense(amdAccount, 1_500, null, payee),
    comment = "dinner",
)
private val transferWithOtherTargetAccount = transferInput.copy(
    details = OperationDetails.Transfer(usdAccount, 1_000, secondAmdAccount, 403_250, null),
)

private val expenseFromMissingAccount = OperationInput(
    date = date,
    details = OperationDetails.Expense(AccountId(Uuid.parse("00000000-0000-0000-0000-0000000000ff")), 100, null, null),
    comment = null,
    tagIds = emptySet(),
)

class OperationRepositoryTest {
    private val ids = ArrayDeque(
        listOf(
            amdAccountUuid, usdAccountUuid, secondAmdAccountUuid, categoryUuid, payeeUuid, tagUuid1, tagUuid2,
            operationUuid1, operationUuid2, operationUuid3,
        ),
    )
    private val driver = newTestDriver()
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private val clock = object : Clock {
        override fun now() = NOW
    }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val idGenerator = { ids.removeFirst() }
    private val accounts = SqlAccountRepository(database, writer, idGenerator, dispatcher)
    private val categories = SqlCategoryRepository(database, writer, idGenerator, dispatcher)
    private val payees = SqlPayeeRepository(database, writer, idGenerator, dispatcher)
    private val tags = SqlTagRepository(database, writer, idGenerator, dispatcher)
    private val repository = SqlOperationRepository(database, writer, idGenerator, dispatcher)

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    @BeforeTest
    fun setUp() = runTest(dispatcher) {
        accounts.create(
            AccountInput("Cash AMD", AccountType.CASH, AMD, true, false, 0, LocalDate(2026, 1, 1), null),
        )
        accounts.create(
            AccountInput("Cash USD", AccountType.CASH, USD, false, false, 0, LocalDate(2026, 1, 1), null),
        )
        accounts.create(
            AccountInput("Card AMD", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null),
        )
        categories.create(CategoryInput(null, "Food", CategoryKind.EXPENSE, false, null, null))
        payees.create("Shop")
        tags.create(TagInput("trip", false))
        tags.create(TagInput("work", false))
    }

    @Test
    fun `WHEN expense with tag and original payee created EXPECT full operation observed`() = runTest(dispatcher) {
        // Prepare
        val expected = Operation(
            id = OperationId(operationUuid1),
            date = date,
            details = OperationDetails.Expense(amdAccount, 1_500, category, payee),
            comment = "lunch",
            tagIds = setOf(tag1),
            recurringOperationId = null,
            originalPayee = "SHOP 123 YEREVAN",
            externalRef = zmOperation,
            meta = meta,
        )

        // Do
        val id = repository.create(expenseInput, zmOperation, "SHOP 123 YEREVAN")
        val actual = repository.observeOperation(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income created EXPECT full operation observed`() = runTest(dispatcher) {
        // Prepare
        val expected = Operation(
            id = OperationId(operationUuid1),
            date = date,
            details = OperationDetails.Income(amdAccount, 250_000, null, null),
            comment = null,
            tagIds = emptySet(),
            recurringOperationId = null,
            originalPayee = null,
            externalRef = null,
            meta = meta,
        )

        // Do
        val id = repository.create(incomeInput)
        val actual = repository.observeOperation(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cross-currency transfer created EXPECT both amounts observed`() = runTest(dispatcher) {
        // Prepare
        val expected = Operation(
            id = OperationId(operationUuid1),
            date = date,
            details = OperationDetails.Transfer(usdAccount, 1_000, amdAccount, 403_250, null),
            comment = null,
            tagIds = emptySet(),
            recurringOperationId = null,
            originalPayee = null,
            externalRef = null,
            meta = meta,
        )

        // Do
        val id = repository.create(transferInput)
        val actual = repository.observeOperation(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt created EXPECT counterparty and direction observed`() = runTest(dispatcher) {
        // Prepare
        val expected = Operation(
            id = OperationId(operationUuid1),
            date = date,
            details = OperationDetails.Debt(amdAccount, 20_000, DebtDirection.GIVEN, payee),
            comment = "loan",
            tagIds = emptySet(),
            recurringOperationId = null,
            originalPayee = null,
            externalRef = null,
            meta = meta,
        )

        // Do
        val id = repository.create(debtInput)
        val actual = repository.observeOperation(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt with category created EXPECT category observed`() = runTest(dispatcher) {
        // Prepare
        val expected = givenDebtWithCategory.details

        // Do
        val id = repository.create(givenDebtWithCategory)
        val actual = repository.observeOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN given debt uses system category EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> { repository.create(givenDebtWithSystemCategory) }
    }

    @Test
    fun `WHEN filtered by debt kind EXPECT only debts`() = runTest(dispatcher) {
        // Prepare
        repository.create(expenseInput)
        val debtId = repository.create(debtInput)
        val expected = listOf(debtId)

        // Do
        val actual = repository.observeOperations(OperationFilter(kind = OperationKind.DEBT)).first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation updated with other tags EXPECT tag set replaced`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        val expected = setOf(tag2)

        // Do
        repository.update(id, expenseWithOtherTag)
        val actual = repository.observeOperation(id).first()?.tagIds

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation updated EXPECT create and update entries logged for it`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf("CREATE", "UPDATE")

        // Do
        val id = repository.create(expenseInput)
        repository.update(id, expenseWithOtherTag)
        val actual = database.changeLogQueries.selectAll().executeAsList()
            .filter { it.entity_type == "OPERATION" }
            .map { it.change_type }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation deleted EXPECT it is not observed`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(incomeInput)
        val expected = emptyList<Operation>()

        // Do
        repository.delete(id)
        val actual = repository.observeOperations().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN same-currency transfer has different amounts EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> {
            repository.create(sameCurrencyTransferWithDifferentAmounts)
        }
    }

    @Test
    fun `WHEN operation refers to missing account EXPECT NotFound`() = runTest(dispatcher) {
        // Prepare / Do / Check
        assertFailsWith<DomainException.NotFound> { repository.create(expenseFromMissingAccount) }
    }

    @Test
    fun `WHEN operation refers to missing account EXPECT no operation log entries`() = runTest(dispatcher) {
        // Prepare
        val expected = emptyList<String>()

        // Do
        runCatching { repository.create(expenseFromMissingAccount) }
        val actual = database.changeLogQueries.selectAll().executeAsList()
            .filter { it.entity_type == "OPERATION" }
            .map { it.change_type }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN three operations created at once EXPECT three operations observed`() = runTest(dispatcher) {
        // Prepare
        val expected = setOf(OperationId(operationUuid1), OperationId(operationUuid2), OperationId(operationUuid3))

        // Do
        repository.createAll(
            listOf(
                NewOperation(expenseInput, null, null, null),
                NewOperation(incomeInput, null, null, null),
                NewOperation(debtInput, null, null, null),
            ),
        )
        val actual = repository.observeOperations().first().map { it.id }.toSet()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN three operations created at once EXPECT three create entries logged`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf("CREATE", "CREATE", "CREATE")

        // Do
        repository.createAll(
            listOf(
                NewOperation(expenseInput, null, null, null),
                NewOperation(incomeInput, null, null, null),
                NewOperation(debtInput, null, null, null),
            ),
        )
        val actual = database.changeLogQueries.selectAll().executeAsList()
            .filter { it.entity_type == "OPERATION" }
            .map { it.change_type }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation uses system category EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare / Do / Check
        assertFailsWith<DomainException.InvalidInput> { repository.create(expenseWithSystemCategory) }
    }

    @Test
    fun `WHEN operations of same day created at same moment EXPECT descending id order`() = runTest(dispatcher) {
        // Prepare
        ids.clear()
        ids.addAll(listOf(operationUuid2, operationUuid1))
        val expected = listOf(OperationId(operationUuid2), OperationId(operationUuid1))

        // Do
        repository.create(incomeInput)
        repository.create(incomeInput)
        val actual = repository.observeOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation created with explicit createdAt EXPECT it kept and updatedAt is now`() = runTest(dispatcher) {
        // Prepare
        val earlier = Instant.fromEpochMilliseconds(1_600_000_000_000)
        val expected = meta.copy(createdAt = earlier)

        // Do
        val ids = repository.createAll(listOf(NewOperation(expenseInput, null, null, null, earlier)))
        val actual = repository.observeOperation(ids.single()).first()?.meta

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations of same day have different createdAt EXPECT later created first`() = runTest(dispatcher) {
        // Prepare
        val earlier = Instant.fromEpochMilliseconds(1_600_000_000_000)
        val later = Instant.fromEpochMilliseconds(1_600_000_100_000)
        val expected = listOf(OperationId(operationUuid1), OperationId(operationUuid2))

        // Do
        repository.createAll(
            listOf(
                NewOperation(incomeInput, null, null, null, later),
                NewOperation(incomeInput, null, null, null, earlier),
            ),
        )
        val actual = repository.observeOperations().first().map { it.id }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation deleted EXPECT findByExternalRef still returns it with deletedAt`() = runTest(dispatcher) {
        // Prepare
        val expected = Operation(
            id = OperationId(operationUuid1),
            date = date,
            details = OperationDetails.Expense(amdAccount, 1_500, category, payee),
            comment = "lunch",
            tagIds = setOf(tag1),
            recurringOperationId = null,
            originalPayee = null,
            externalRef = zmOperation,
            meta = RecordMeta(NOW, NOW, NOW, authorId),
        )
        val id = repository.create(expenseInput, zmOperation)

        // Do
        repository.delete(id)
        val actual = repository.findByExternalRef(zmOperation)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN expense with original amount created EXPECT original and source read back`() = runTest(dispatcher) {
        // Prepare
        val expected = expenseInDollars.details

        // Do
        val id = repository.create(expenseInDollars)
        val actual = repository.observeOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN income with original amount created in batch EXPECT original and source read back`() = runTest(dispatcher) {
        // Prepare
        val expected = listOf(incomeInDollars.details)

        // Do
        repository.createAll(listOf(NewOperation(incomeInDollars, null, null, null)))
        val actual = repository.observeOperations().first().map { it.details }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN prefilled amount corrected by update EXPECT new amount and source`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInDollars)
        val expected = expenseInDollarsCorrected.details

        // Do
        repository.update(id, expenseInDollarsCorrected)
        val actual = repository.observeOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN original amount removed by update EXPECT plain operation`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInDollars)
        val plain = expenseInDollars.copy(details = OperationDetails.Expense(amdAccount, 906_250, category, null))
        val expected = plain.details

        // Do
        repository.update(id, plain)
        val actual = repository.observeOperation(id).first()?.details

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN original amount is in account currency EXPECT InvalidInput`() = runTest(dispatcher) {
        // Prepare
        val input = expenseWithOriginalInAccountCurrency

        // Do
        val action: suspend () -> Unit = { repository.create(input) }

        // Check
        assertFailsWith<DomainException.InvalidInput> { action() }
    }

    @Test
    fun `WHEN deleted operation restored EXPECT it observed with same id, meta, import key and tags`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput, zmOperation, "SHOP 123 YEREVAN")
        val expected = listOf(repository.observeOperation(id).first())
        repository.delete(id)

        // Do
        repository.restore(id)
        val actual = repository.observeOperations().first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN live operation restored EXPECT it unchanged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        val expected = repository.observeOperation(id).first()

        // Do
        repository.restore(id)
        val actual = repository.observeOperation(id).first()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unknown operation restored EXPECT NotFound`() = runTest(dispatcher) {
        // Prepare
        val unknown = OperationId(Uuid.parse("00000000-0000-0000-0000-0000000000fe"))

        // Do / Check
        assertFailsWith<DomainException.NotFound> { repository.restore(unknown) }
    }

    @Test
    fun `WHEN operation restored after its tag deleted EXPECT both back`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        repository.delete(id)
        tags.delete(tag1)
        val expected = mapOf(id to expenseInput) to listOf("trip", "work")

        // Do
        repository.restore(id)
        val actual = observedInputs() to tags.observeTags().first().map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun reconciledAfterUpdate(original: OperationInput, edited: OperationInput?): Pair<Boolean?, List<String>> {
        val id = repository.create(original)
        repository.markReconciled(setOf(id))
        if (edited != null) repository.update(id, edited)
        return repository.observeOperation(id).first()?.reconciled to operationLog()
    }

    private fun operationLog(): List<String> = database.changeLogQueries.selectAll().executeAsList()
        .filter { it.entity_type == "OPERATION" }
        .map { it.change_type }

    @Test
    fun `WHEN operation marked reconciled EXPECT flag set and update logged`() = runTest(dispatcher) {
        // Prepare
        val expected = true to listOf("CREATE", "UPDATE")

        // Do
        val actual = reconciledAfterUpdate(expenseInput, null)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation marked again EXPECT no second log entry`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        repository.markReconciled(setOf(id))
        val expected = listOf("CREATE", "UPDATE")

        // Do
        repository.markReconciled(setOf(id))
        val actual = operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleted operation marked reconciled EXPECT no update logged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        repository.delete(id)
        val expected = listOf("CREATE", "DELETE")

        // Do
        repository.markReconciled(setOf(id))
        val actual = operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the mark is set EXPECT the changed operations returned and only they logged`() = runTest(dispatcher) {
        // Prepare
        val plain = repository.create(expenseInput)
        val marked = repository.create(expenseInput)
        repository.markReconciled(setOf(marked))
        val expected = setOf(plain) to listOf("CREATE", "CREATE", "UPDATE", "UPDATE")

        // Do
        val changed = repository.setReconciled(setOf(plain, marked), true)
        val actual = changed to operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the mark is cleared EXPECT it gone and the update logged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        repository.markReconciled(setOf(id))
        val expected = Triple(setOf(id), false, listOf("CREATE", "UPDATE", "UPDATE"))

        // Do
        val changed = repository.setReconciled(setOf(id), false)
        val actual = Triple(changed, repository.observeOperation(id).first()?.reconciled, operationLog())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the mark is refused for an operation EXPECT it neither written nor returned`() = runTest(dispatcher) {
        // Prepare
        val first = repository.create(expenseInput)
        val second = repository.create(incomeInput)
        val expected = Triple(setOf(first), mapOf(first to true, second to false), listOf("CREATE", "CREATE", "UPDATE"))

        // Do
        val changed = repository.setReconciled(setOf(first, second), true) { it.id == first }
        val actual = Triple(changed, repository.observeOperations().first().associate { it.id to it.reconciled }, operationLog())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a deleted operation is given the mark EXPECT nothing changed or logged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        repository.delete(id)
        val expected = emptySet<OperationId>() to listOf("CREATE", "DELETE")

        // Do
        val changed = repository.setReconciled(setOf(id), true)
        val actual = changed to operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation gets other comment and category EXPECT flag kept`() = runTest(dispatcher) {
        // Prepare
        val expected = true to listOf("CREATE", "UPDATE", "UPDATE")

        // Do
        val actual = reconciledAfterUpdate(expenseInput, expenseWithOtherCommentAndCategory)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation gets other amount EXPECT flag cleared and update logged`() = runTest(dispatcher) {
        // Prepare
        val expected = false to listOf("CREATE", "UPDATE", "UPDATE")

        // Do
        val actual = reconciledAfterUpdate(expenseInput, expenseWithOtherAmount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation gets other date EXPECT flag cleared`() = runTest(dispatcher) {
        // Prepare
        val expected = false to listOf("CREATE", "UPDATE", "UPDATE")

        // Do
        val actual = reconciledAfterUpdate(expenseInput, expenseOnOtherDate)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operation gets other account EXPECT flag cleared`() = runTest(dispatcher) {
        // Prepare
        val expected = false to listOf("CREATE", "UPDATE", "UPDATE")

        // Do
        val actual = reconciledAfterUpdate(expenseInput, expenseOnOtherAccount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled transfer gets other second account EXPECT flag cleared`() = runTest(dispatcher) {
        // Prepare
        val expected = false to listOf("CREATE", "UPDATE", "UPDATE")

        // Do
        val actual = reconciledAfterUpdate(transferInput, transferWithOtherTargetAccount)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN unreconciled operation gets other amount EXPECT flag stays off`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        val expected = false

        // Do
        repository.update(id, expenseWithOtherAmount)
        val actual = repository.observeOperation(id).first()?.reconciled

        // Check
        assertEquals(expected, actual)
    }

    private suspend fun observedInputs(): Map<OperationId, OperationInput> = repository.observeOperations().first()
        .associate { it.id to OperationInput(it.date, it.details, it.comment, it.tagIds) }

    @Test
    fun `WHEN two operations updated at once EXPECT each gets its own input and one log entry`() = runTest(dispatcher) {
        // Prepare
        val first = repository.create(expenseInput)
        val second = repository.create(incomeInput)
        val untouched = repository.create(transferInput)
        val expected = mapOf(first to expenseWithOtherTag, second to expenseOnOtherDate, untouched to transferInput) to
            listOf("CREATE", "CREATE", "CREATE", "UPDATE", "UPDATE")

        // Do
        repository.updateAll(mapOf(first to expenseWithOtherTag, second to expenseOnOtherDate))
        val actual = observedInputs() to operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of the operations updated at once is unknown EXPECT NotFound and nothing changed or logged`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        val unknown = OperationId(operationUuid3)
        val expected = mapOf(id to expenseInput) to listOf("CREATE")

        // Do
        assertFailsWith<DomainException.NotFound> {
            repository.updateAll(mapOf(id to expenseWithOtherAmount, unknown to expenseInput))
        }
        val actual = observedInputs() to operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of the inputs updated at once is invalid EXPECT InvalidInput and nothing changed or logged`() = runTest(dispatcher) {
        // Prepare
        val first = repository.create(expenseInput)
        val second = repository.create(incomeInput)
        val expected = mapOf(first to expenseInput, second to incomeInput) to listOf("CREATE", "CREATE")

        // Do
        assertFailsWith<DomainException.InvalidInput> {
            repository.updateAll(mapOf(first to expenseWithOtherTag, second to sameCurrencyTransferWithDifferentAmounts))
        }
        val actual = observedInputs() to operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reconciled operations updated at once EXPECT flag cleared only where the amount changed`() = runTest(dispatcher) {
        // Prepare
        val first = repository.create(expenseInput)
        val second = repository.create(expenseInput)
        repository.markReconciled(setOf(first, second))
        val expected = mapOf(first to true, second to false)

        // Do
        repository.updateAll(mapOf(first to expenseWithOtherCommentAndCategory, second to expenseWithOtherAmount))
        val actual = repository.observeOperations().first().associate { it.id to it.reconciled }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operation was updated before the change EXPECT the change made from the latest version`() = runTest(dispatcher) {
        // Prepare
        val id = repository.create(expenseInput)
        val snapshot = repository.observeOperation(id).first()!!
        repository.update(id, expenseInput.copy(comment = "dinner"))
        val latest = snapshot.copy(comment = "dinner")
        val expected = listOf(latest) to mapOf(id to expenseWithOtherTag.copy(comment = "dinner"))

        // Do
        val before = repository.change(setOf(id)) { OperationInput(it.date, it.details, it.comment, setOf(tag2)) }
        val actual = before to observedInputs()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN change gives nothing for one operation EXPECT it neither written nor logged nor returned`() = runTest(dispatcher) {
        // Prepare
        val first = repository.create(expenseInput)
        val second = repository.create(incomeInput)
        val expected = Triple(listOf(first), mapOf(first to expenseWithOtherTag, second to incomeInput), listOf("CREATE", "CREATE", "UPDATE"))

        // Do
        val before = repository.change(setOf(first, second)) { if (it.id == first) expenseWithOtherTag else null }
        val actual = Triple(before.map { it.id }, observedInputs(), operationLog())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one of the changed operations is deleted EXPECT it skipped and the other written`() = runTest(dispatcher) {
        // Prepare
        val deleted = repository.create(incomeInput)
        val alive = repository.create(expenseInput)
        repository.delete(deleted)
        val expected = Triple(listOf(alive), mapOf(alive to expenseWithOtherTag), listOf("CREATE", "CREATE", "DELETE", "UPDATE"))

        // Do
        val before = repository.change(setOf(deleted, alive)) { expenseWithOtherTag }
        val actual = Triple(before.map { it.id }, observedInputs(), operationLog())

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN change fails on the second operation EXPECT the first one left as it was`() = runTest(dispatcher) {
        // Prepare
        val first = repository.create(expenseInput)
        val second = repository.create(incomeInput)
        val expected = mapOf(first to expenseInput, second to incomeInput) to listOf("CREATE", "CREATE")

        // Do
        assertFailsWith<IllegalStateException> {
            repository.change(linkedSetOf(first, second)) { if (it.id == first) expenseWithOtherTag else error("refused") }
        }
        val actual = observedInputs() to operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN deleting several fails on the second EXPECT both left alive and nothing logged`() = runTest(dispatcher) {
        // Prepare
        val first = repository.create(expenseInput)
        val second = repository.create(incomeInput)
        val expected = mapOf(first to expenseInput, second to incomeInput) to listOf("CREATE", "CREATE")

        // Do
        assertFailsWith<IllegalStateException> {
            repository.deleteAll(linkedSetOf(first, second)) { if (it.id == first) true else error("refused") }
        }
        val actual = observedInputs() to operationLog()

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN several are deleted EXPECT the accepted live ones deleted and returned as left`() = runTest(dispatcher) {
        // Prepare
        val taken = repository.create(expenseInput)
        val refused = repository.create(incomeInput)
        val gone = repository.create(transferInput)
        repository.delete(gone)

        // Do
        val deleted = repository.deleteAll(setOf(taken, refused, gone)) { it.id != refused }

        // Check
        val expected = Triple(
            listOf(taken to NOW),
            mapOf(refused to incomeInput),
            listOf("CREATE", "CREATE", "CREATE", "DELETE", "DELETE"),
        )
        val actual = Triple(deleted.map { it.operation.id to it.operation.meta.deletedAt }, observedInputs(), operationLog())
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the category of one deleted operation is gone EXPECT all restored with it`() = runTest(dispatcher) {
        // Prepare
        val tagged = repository.create(expenseInput)
        val plain = repository.create(incomeInput)
        val deleted = repository.deleteAll(linkedSetOf(tagged, plain))
        categories.delete(category)

        // Do
        val restored = repository.restoreAll(deleted)

        // Check
        val expected = Triple(
            setOf(tagged, plain), mapOf(tagged to expenseInput, plain to incomeInput), listOf("CREATE", "CREATE", "DELETE", "DELETE", "UPDATE", "UPDATE"),
        )
        val actual = Triple(restored, observedInputs(), operationLog())
        assertEquals(expected, actual)
    }
}
