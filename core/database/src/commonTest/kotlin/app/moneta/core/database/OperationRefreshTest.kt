package app.moneta.core.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import app.moneta.core.database.internal.OperationJournal
import app.moneta.core.database.internal.OperationJournalDriver
import app.moneta.core.database.internal.RecordWriter
import app.moneta.core.database.repository.SqlAccountRepository
import app.moneta.core.database.repository.SqlOperationRepository
import app.moneta.core.database.repository.SqlPayeeRepository
import app.moneta.core.database.repository.SqlRecurringOperationRepository
import app.moneta.core.database.repository.SqlTagRepository
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.common.AuthorId
import app.moneta.core.model.common.DomainException
import app.moneta.core.model.common.ExternalRef
import app.moneta.core.model.common.ExternalSource
import app.moneta.core.model.common.PeriodUnit
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.operation.NewOperation
import app.moneta.core.model.operation.Operation
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationFilter
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.payee.PayeeId
import app.moneta.core.model.payee.PayeeMerge
import app.moneta.core.model.recurring.RecurrenceRule
import app.moneta.core.model.recurring.RecurringOperationId
import app.moneta.core.model.recurring.RecurringOperationInput
import app.moneta.core.model.repository.DeletedOperation
import app.moneta.core.model.tag.TagId
import app.moneta.core.model.tag.TagInput
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import app.moneta.core.database.Operation as OperationRow

private const val RUNS = 100
private const val STEPS = 40
private const val WHOLE_LIST = "ORDER BY date DESC, created_at DESC, id DESC"
private const val WRITTEN_ROWS = "group_concat"
private val authorId = AuthorId(Uuid.parse("00000000-0000-0000-0000-00000000aaaa"))
private val AMD = CurrencyCode("AMD")
private val firstDay = LocalDate(2026, 11, 1)
private val card = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, LocalDate(2026, 1, 1), null)
private val rule = RecurrenceRule(firstDay, null, PeriodUnit.DAY, 1)

private class RolledBack : Exception()

private class ReadFailed : Exception()

/** Counts the readings of the whole list, fails any reading on demand and lets a write in just before one. */
private class ProbeDriver(private val delegate: SqlDriver) : SqlDriver by delegate {
    var wholeReads = 0
    var failing = false
    var beforeRowsRead: (() -> Unit)? = null

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> {
        if (failing) throw ReadFailed()
        if (WHOLE_LIST in sql) wholeReads++
        if (WRITTEN_ROWS in sql) beforeRowsRead?.also { beforeRowsRead = null }?.invoke()
        return delegate.executeQuery(identifier, sql, mapper, parameters, binders)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class OperationRefreshTest {
    private val probe = ProbeDriver(newTestDriver())
    private val journal = OperationJournal()
    private val driver: SqlDriver = OperationJournalDriver(probe, journal)
    private val database = MonetaDatabase(driver)
    private val dispatcher = StandardTestDispatcher()
    private var random = Random(0)
    private var now = 1_700_000_000_000
    private val clock = object : Clock {
        override fun now() = Instant.fromEpochMilliseconds(now)
    }
    private val nextId = { Uuid.fromLongs(random.nextLong(), random.nextLong()) }
    private val writer = RecordWriter(database, clock, { authorId }, dispatcher)
    private val accounts = SqlAccountRepository(database, writer, nextId, dispatcher)
    private val payees = SqlPayeeRepository(database, writer, nextId, dispatcher)
    private val tags = SqlTagRepository(database, writer, nextId, dispatcher)
    private val rules = SqlRecurringOperationRepository(database, writer, nextId, dispatcher)
    private val operations = SqlOperationRepository(database, writer, nextId, dispatcher, journal = journal)

    private var account = AccountId(Uuid.NIL)
    private var payeeIds = listOf<PayeeId>()
    private var tagIds = listOf<TagId>()
    private var ruleId = RecurringOperationId(Uuid.NIL)
    private var seen: List<Operation>? = null
    private var watcher: Job? = null
    private var deleted = listOf<DeletedOperation>()
    private var merges = listOf<PayeeMerge>()

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    private suspend fun prepare() {
        account = accounts.create(card)
        payeeIds = List(4) { payees.create("payee $it") }
        tagIds = List(4) { tags.create(TagInput("tag $it", false)) }
        ruleId = rules.create(RecurringOperationInput(OperationDetails.Expense(account, 100, null, null), null, rule))
    }

    private fun TestScope.watch() {
        watcher?.cancel()
        runCurrent()
        watcher = backgroundScope.launch { operations.observeOperations().collect { seen = it } }
    }

    private suspend fun readAnew(): List<Operation> =
        SqlOperationRepository(database, writer, nextId, dispatcher).observeOperations().first()

    private fun day() = LocalDate.fromEpochDays(firstDay.toEpochDays() + random.nextInt(5))

    private fun input() = OperationInput(
        day(),
        OperationDetails.Expense(account, random.nextLong(1, 1_000), null, payeeIds.randomOrNull(random)),
        "comment ${random.nextInt(100)}",
        tagIds.filter { random.nextInt(3) == 0 }.toSet(),
    )

    private fun ids(): List<OperationId> =
        database.syncQueries.allOperations().executeAsList().map { OperationId(Uuid.parse(it.id)) }.sortedBy { it.value.toString() }

    private fun someIds(): Set<OperationId> = ids().filter { random.nextInt(3) == 0 }.toSet()

    private fun pulledRow(id: String = nextId().toString()) = OperationRow(
        id = id, kind = "EXPENSE", date = 20261100L + random.nextInt(1, 6), outcome_account_id = account.value.toString(),
        outcome_amount = random.nextLong(1, 1_000), income_account_id = null, income_amount = null, category_id = null, payee_id = null,
        comment = "pulled", recurring_operation_id = null, original_payee = null, external_source = null, external_id = null,
        created_at = now - random.nextInt(3), updated_at = now, deleted_at = if (random.nextInt(4) == 0) now else null,
        author_id = authorId.value.toString(), original_amount = null, original_currency = null, conversion_source = null, reconciled = 0,
    )

    private fun pullOne() {
        val q = database.syncQueries
        val existing = q.allOperations().executeAsList().randomOrNull(random)
        val row = if (existing == null || random.nextBoolean()) pulledRow() else pulledRow(existing.id)
        if (row.id == existing?.id) {
            q.updateOperationRow(
                row.kind, row.date, row.outcome_account_id, row.outcome_amount, row.income_account_id, row.income_amount,
                row.category_id, row.payee_id, row.comment, row.recurring_operation_id, row.original_payee, row.external_source,
                row.external_id, row.created_at, row.updated_at, row.deleted_at, row.author_id, row.original_amount,
                row.original_currency, row.conversion_source, row.reconciled, row.id,
            )
        } else {
            q.insertOperationRow(row)
        }
        q.deleteOperationTags(row.id)
        tagIds.filter { random.nextBoolean() }.forEach { q.insertOperationTag(row.id, it.value.toString()) }
    }

    private fun pull(size: Int) = database.transaction {
        repeat(size) {
            driver.execute(null, "SAVEPOINT sync_record", 0)
            pullOne()
            if (random.nextInt(5) == 0) driver.execute(null, "/* savepoint */ ROLLBACK TO sync_record", 0)
            driver.execute(null, "RELEASE sync_record", 0)
        }
    }

    private fun wipe() = database.transaction {
        database.syncQueries.wipeOperationTags()
        database.syncQueries.wipeRecurringOccurrences()
        database.syncQueries.wipeOperations()
    }

    /** The way a backup is restored: raw SQL with quoted names, listeners notified by hand. */
    private fun restoreBackup() {
        val kept = database.syncQueries.allOperations().executeAsList().filter { random.nextBoolean() }
        database.transaction {
            driver.execute(null, "PRAGMA defer_foreign_keys = ON", 0)
            driver.execute(null, "DELETE FROM \"operation_tag\"", 0)
            driver.execute(null, "DELETE FROM \"recurring_occurrence\"", 0)
            driver.execute(null, "DELETE FROM \"operation\"", 0)
            for (row in kept) {
                driver.execute(
                    null,
                    "INSERT INTO \"operation\" (\"kind\", \"id\", \"date\", \"outcome_account_id\", \"outcome_amount\", \"created_at\", " +
                        "\"updated_at\", \"author_id\") VALUES ('EXPENSE', ?, ?, ?, 7, ?, 1, ?)",
                    5,
                ) {
                    bindString(0, row.id)
                    bindLong(1, row.date)
                    bindString(2, account.value.toString())
                    bindLong(3, row.created_at)
                    bindString(4, row.author_id)
                }
            }
        }
        driver.notifyListeners("operation", "operation_tag", "recurring_occurrence")
    }

    /** Statements nobody in the application makes: a write the journal has never seen. */
    private fun writePastRepositories() {
        driver.execute(null, "UPDATE operation SET comment = comment || '!', deleted_at = NULL WHERE date > ? AND outcome_amount < 500", 1) {
            bindLong(0, 20261102)
        }
        driver.execute(null, "DELETE FROM operation_tag WHERE operation_id IN (SELECT id FROM operation WHERE date = 20261101)", 0)
        driver.notifyListeners("operation", "operation_tag")
    }

    private fun rollBack(meanwhile: () -> Unit) {
        try {
            database.transaction {
                repeat(3) { pullOne() }
                meanwhile()
                pullOne()
                throw RolledBack()
            }
        } catch (_: RolledBack) {
        }
    }

    private suspend fun TestScope.act() {
        now += random.nextInt(2)
        val some = ids().randomOrNull(random) ?: OperationId(nextId())
        when (random.nextInt(26)) {
            0, 1 -> operations.create(input())
            2 -> operations.createAll(
                List(random.nextInt(1, 6)) {
                    NewOperation(
                        input(), ExternalRef(ExternalSource.ZENMONEY, nextId().toString()), "bank", null,
                        Instant.fromEpochMilliseconds(now - random.nextInt(5)),
                    )
                },
            )
            3, 4 -> operations.update(some, input())
            5 -> operations.updateAll(someIds().associateWith { input() })
            6 -> operations.change(someIds()) { current ->
                if (random.nextBoolean()) OperationInput(day(), current.details, current.comment, current.tagIds) else null
            }
            7 -> operations.markReconciled(someIds())
            8, 9 -> operations.delete(some)
            10, 11 -> operations.restore(some)
            22 -> deleted = operations.deleteAll(someIds()) { random.nextInt(4) != 0 }
            23 -> operations.restoreAll(deleted)
            24 -> merges.lastOrNull()?.let {
                merges = merges - it
                payees.unmerge(it)
            }
            25 -> operations.setReconciled(someIds(), random.nextBoolean()) { random.nextInt(4) != 0 }
            12 -> rules.plan(some, input())
            13 -> rules.post(ruleId, day(), input())
            14 -> if (payeeIds.size > 1) {
                val (from, into) = payeeIds.shuffled(random)
                payeeIds = payeeIds - from
                merges = merges + payees.merge(from, into)
            }
            15 -> tagIds.randomOrNull(random)?.let {
                tags.delete(it)
                tagIds = tagIds - it
            }
            16, 17 -> pull(random.nextInt(1, 8))
            18 -> rollBack {}
            19 -> rollBack {
                watch()
                runCurrent()
            }.also { operations.create(input()) }
            20 -> database.transaction {
                pullOne()
                watch()
                runCurrent()
                pullOne()
            }
            else -> when (random.nextInt(6)) {
                0 -> wipe()
                1 -> restoreBackup()
                2 -> database.operationQueries.deleteTagsFor(some.value.toString())
                3 -> writePastRepositories()
                4 -> database.syncQueries.reassignAuthorOperation(nextId().toString(), authorId.value.toString())
                else -> watch()
            }
        }
    }

    @Test
    fun `WHEN operations written in any way and order EXPECT the observed list equal to a new reading after every step`() =
        runTest(dispatcher) {
            repeat(RUNS) { run ->
                // Prepare
                random = Random(run)
                wipe()
                prepare()
                watch()
                runCurrent()

                repeat(STEPS) { step ->
                    // Do
                    repeat(random.nextInt(1, 4)) {
                        try {
                            act()
                        } catch (_: DomainException) {
                        }
                    }
                    runCurrent()
                    val actual = seen

                    // Check
                    val expected = readAnew()
                    assertEquals(expected, actual, "run $run, step $step")
                }
            }
        }

    private suspend fun TestScope.wholeReadsOf(write: suspend () -> Unit): Int {
        watch()
        runCurrent()
        val before = probe.wholeReads
        write()
        runCurrent()
        return probe.wholeReads - before
    }

    @Test
    fun `WHEN one operation edited EXPECT the whole list not read`() = runTest(dispatcher) {
        // Prepare
        prepare()
        val id = operations.create(input())
        val expected = 0

        // Do
        val actual = wholeReadsOf { operations.update(id, input()) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 200 operations with tags edited at once EXPECT the whole list not read`() = runTest(dispatcher) {
        // Prepare
        prepare()
        val created = operations.createAll(List(200) { NewOperation(input(), null, null, null) })
        val expected = 0

        // Do
        val actual = wholeReadsOf { operations.updateAll(created.associateWith { input().copy(tagIds = tagIds.toSet()) }) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 200 operations deleted and restored at once EXPECT the whole list not read`() = runTest(dispatcher) {
        // Prepare
        prepare()
        val created = operations.createAll(List(200) { NewOperation(input(), null, null, null) }).toSet()
        val expected = 0 to created

        // Do
        var restored = emptySet<OperationId>()
        val reads = wholeReadsOf {
            val taken = operations.deleteAll(created)
            runCurrent()
            restored = operations.restoreAll(taken)
        }
        val actual = reads to restored

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a pulled batch applied EXPECT the whole list not read`() = runTest(dispatcher) {
        // Prepare
        prepare()
        operations.createAll(List(20) { NewOperation(input(), null, null, null) })
        val expected = 0

        // Do
        val actual = wholeReadsOf { pull(50) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN operations written past every known way EXPECT the observed list equal to a new reading`() = runTest(dispatcher) {
        // Prepare
        prepare()
        operations.createAll(List(30) { NewOperation(input(), null, null, null) })
        watch()
        runCurrent()
        val before = seen

        // Do
        writePastRepositories()
        runCurrent()
        val actual = seen to (seen != before)

        // Check
        val expected = readAnew() to true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a transaction rolled back EXPECT its rows not read again and again`() = runTest(dispatcher) {
        // Prepare
        prepare()
        rollBack {}

        // Do
        val actual = journal.since(journal.since(null).cursor).ids

        // Check
        val expected = emptySet<String>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rows written by a statement without ids EXPECT the whole list read once`() = runTest(dispatcher) {
        // Prepare
        prepare()
        operations.create(input())
        val expected = 1

        // Do
        val actual = wholeReadsOf { database.syncQueries.reassignAuthorOperation(nextId().toString(), authorId.value.toString()) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN 50 edits in a row and a slow subscriber EXPECT a few lists and the last one right`() = runTest(dispatcher) {
        // Prepare
        prepare()
        val id = operations.create(input())
        val whole = mutableListOf<String?>()
        val filtered = mutableListOf<String?>()
        listOf(OperationFilter() to whole, OperationFilter(from = firstDay) to filtered).forEach { (filter, comments) ->
            backgroundScope.launch {
                operations.observeOperations(filter).collect {
                    comments += it.single().comment
                    delay(1_000)
                }
            }
        }
        runCurrent()

        // Do
        repeat(50) {
            operations.update(id, input().copy(comment = "edit $it"))
            delay(10)
        }
        delay(10_000)
        val actual = listOf(whole, filtered).map { (it.size <= 5) to it.last() }

        // Check
        val expected = List(2) { true to "edit 49" }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN reading fails after a write EXPECT the error and the written row in the next subscription`() = runTest(dispatcher) {
        // Prepare
        prepare()
        val id = operations.create(input())
        val watching = backgroundScope.launch { assertFailsWith<ReadFailed> { operations.observeOperations().collect { seen = it } } }
        runCurrent()
        val edited = input()
        database.transaction { database.operationQueries.softDelete(now, now, id.value.toString()) }
        probe.failing = true
        runCurrent()
        probe.failing = false

        // Do
        val second = operations.create(edited)
        val actual = operations.observeOperations().first().map { it.id } to watching.isCompleted

        // Check
        val expected = listOf(second) to true
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a write of two operations lands while one of them is read EXPECT no list with half of it`() = runTest(dispatcher) {
        // Prepare
        prepare()
        val old = input().copy(comment = "old")
        val (first, second) = operations.createAll(List(2) { NewOperation(old, null, null, null) })
        val lists = mutableListOf<Set<String?>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            operations.observeOperations().collect { list -> lists += list.map { it.comment }.toSet() }
        }
        runCurrent()
        probe.beforeRowsRead = {
            database.transaction {
                listOf(first, second).forEach { id ->
                    val row = database.operationQueries.selectById(id.value.toString()).executeAsOne()
                    database.operationQueries.reassignComment(row, "new")
                }
            }
        }

        // Do
        operations.update(first, old.copy(date = firstDay))
        runCurrent()
        val actual = lists.toSet()

        // Check
        val expected = setOf(setOf<String?>("old"), setOf<String?>("new"))
        assertEquals(expected, actual)
    }
}

private fun OperationQueries.reassignComment(row: OperationRow, comment: String) = update(
    row.kind, row.date, row.outcome_account_id, row.outcome_amount, row.income_account_id, row.income_amount, row.category_id,
    row.payee_id, comment, row.original_amount, row.original_currency, row.conversion_source, row.reconciled, row.updated_at, row.id,
)
