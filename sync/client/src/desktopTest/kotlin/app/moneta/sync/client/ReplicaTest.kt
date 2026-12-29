package app.moneta.sync.client

import app.cash.sqldelight.Query
import app.cash.sqldelight.db.SqlDriver
import app.moneta.core.model.account.AccountId
import app.moneta.core.model.account.AccountGoal
import app.moneta.core.model.account.AccountInput
import app.moneta.core.model.account.AccountType
import app.moneta.core.model.account.LoanPaymentKind
import app.moneta.core.model.account.LoanPlan
import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.FixedDecimal
import app.moneta.core.model.operation.OperationDetails
import app.moneta.core.model.operation.OperationId
import app.moneta.core.model.operation.OperationInput
import app.moneta.core.model.rate.ExchangeRateInput
import app.moneta.core.model.rate.RateSource
import app.moneta.core.model.repository.ExchangeRateRepository
import app.moneta.core.model.repository.SettingsRepository
import app.moneta.core.rates.ServerOfficialRate
import app.moneta.core.rates.ServerRatesWriter
import app.moneta.core.rates.di.ratesModule
import app.moneta.sync.client.engine.FieldRevisions
import app.moneta.sync.client.engine.Replica
import app.moneta.sync.client.engine.Stamps
import app.moneta.sync.client.store.SyncStore
import app.moneta.sync.protocol.Hlc
import app.moneta.sync.protocol.merge.EntityType
import app.moneta.sync.protocol.merge.FieldValue
import app.moneta.sync.protocol.merge.SyncRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private const val NODE = "device-a"
private const val AUTHOR = "00000000-0000-0000-0000-00000000a001"
private const val T0 = 1_900_000_000_000L
private val day = LocalDate(2026, 12, 1)
private val AMD = CurrencyCode("AMD")

/** Capture, queue and merge with unsent local edits on one device, without a server. */
class ReplicaTest {
    private val client = TestClient("replica", T0)
    private val q = client.database.syncQueries
    private val store = SyncStore(q)
    private val stamps = Stamps(NODE) { client.clock.millis }
    private val replica = Replica(q, client.get<SqlDriver>(), store, stamps, FieldRevisions.CURRENT) { "00000000-0000-0000-0000-00000000ffff" }
    private val oldReplica = Replica(q, client.get<SqlDriver>(), store, stamps, 0) { "00000000-0000-0000-0000-00000000ffff" }

    @AfterTest
    fun tearDown() = client.close()

    private fun <T> tx(block: () -> T): T = client.database.transactionWithResult { block() }

    private suspend fun syncedOperation(comment: String): Pair<AccountId, OperationId> {
        val account = client.accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null))
        val operation = client.operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, null, null), comment, emptySet()))
        tx {
            replica.stageEverything(NODE)
            replica.acknowledge(replica.pushBatch(client.clock.millis), emptySet())
        }
        return account to operation
    }

    private suspend fun syncedCardWithGoal(): AccountId {
        val card = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null)
        val id = client.accounts.create(card)
        client.accounts.updatePlanning(id, AccountGoal(3_000, null), null)
        tx {
            replica.stageEverything(NODE)
            replica.acknowledge(replica.pushBatch(client.clock.millis), emptySet())
        }
        client.get<SqlDriver>().execute(null, "UPDATE account SET goal_amount = NULL, goal_date = NULL", 0)
        client.advance(10)
        client.accounts.update(id, card.copy(name = "Renamed"))
        return id
    }

    private fun outboxFields(type: EntityType, id: String) = tx { store.outbox(type, id)?.fields }

    @Test
    fun `WHEN one field edited after sync EXPECT only that field queued with the edit time`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        client.advance(10)
        val current = client.operations.observeOperation(operation).first()!!

        // Do
        client.operations.update(operation, OperationInput(current.date, current.details, "dinner", current.tagIds))
        tx { replica.capture() }

        // Check
        val expected = mapOf("comment" to FieldValue(JsonPrimitive("dinner"), Hlc(client.clock.millis, 0, NODE)))
        assertEquals(expected, outboxFields(EntityType.OPERATION, operation.value.toString()))
    }

    @Test
    fun `WHEN two operations edited at once after sync EXPECT only the edited field of each queued with the edit time`() = runBlocking {
        // Prepare
        val (_, first) = syncedOperation("lunch")
        val (_, second) = syncedOperation("taxi")
        client.advance(10)
        val edits = mapOf(first to "dinner", second to "bus").mapValues { (id, comment) ->
            val current = client.operations.observeOperation(id).first()!!
            OperationInput(current.date, current.details, comment, current.tagIds)
        }
        val expected = listOf("dinner", "bus").mapIndexed { index, comment ->
            mapOf("comment" to FieldValue(JsonPrimitive(comment), Hlc(client.clock.millis, index, NODE)))
        }

        // Do
        client.operations.updateAll(edits)
        tx { replica.capture() }
        val actual = listOf(first, second).map { outboxFields(EntityType.OPERATION, it.value.toString()) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN changes are captured EXPECT processed log rows removed and unsynced ones kept`() = runBlocking {
        // Prepare
        val good = client.accounts.create(AccountInput("Good", AccountType.CARD, AMD, true, false, 0, day, null))
        val brokenId = "00000000-0000-0000-0000-00000000bad0"
        client.get<SqlDriver>().execute(
            null,
            "INSERT INTO recurring_operation (id, kind, start_date, interval_unit, interval_step, created_at, updated_at, author_id, weekdays) " +
                "VALUES ('$brokenId', 'EXPENSE', 20261201, 'WEEK', 1, 1, 1, '$AUTHOR', 'x')",
            0,
        )
        client.database.changeLogQueries.insert(EntityType.RECURRING_OPERATION.name, brokenId, "INSERT", T0)
        val expected = Pair(
            setOf(brokenId),
            listOf(good.value.toString()),
        )

        // Do
        tx { replica.capture() }
        val actual = Pair(
            client.database.changeLogQueries.selectAll().executeAsList().map { it.entity_id }.toSet(),
            tx { store.pendingOutbox().map { it.id } },
        )

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a stuck log row is captured again EXPECT no change_log notification`() = runBlocking {
        // Prepare
        val brokenId = "00000000-0000-0000-0000-00000000bad0"
        client.get<SqlDriver>().execute(
            null,
            "INSERT INTO recurring_operation (id, kind, start_date, interval_unit, interval_step, created_at, updated_at, author_id, weekdays) " +
                "VALUES ('$brokenId', 'EXPENSE', 20261201, 'WEEK', 1, 1, 1, '$AUTHOR', 'x')",
            0,
        )
        client.database.changeLogQueries.insert(EntityType.RECURRING_OPERATION.name, brokenId, "INSERT", T0)
        tx { replica.capture() }
        var notifications = 0
        val listener = Query.Listener { notifications++ }
        val query = q.countUnsyncedChanges()
        query.addListener(listener)

        // Do
        tx { replica.capture() }
        query.removeListener(listener)

        // Check
        assertEquals(0, notifications)
    }

    private val rates get() = client.get<ExchangeRateRepository>()

    private suspend fun rate(source: RateSource, value: String, date: LocalDate = day, currency: String = "USD") =
        rates.upsert(ExchangeRateInput(date, CurrencyCode(currency), AMD, FixedDecimal.parse(value), source))

    private fun logged() = client.database.changeLogQueries.selectAll().executeAsList()

    private fun captureAndPush() = tx {
        replica.capture()
        replica.pushBatch(client.clock.millis)
    }

    /** What a rate record says to the server: key, rate, source and whether it is deleted. */
    private fun SyncRecord.rateContent() = listOf(
        id, fields.getValue("rate").v.toString(), fields.getValue("source").v.toString(), (fields.getValue("deletedAt").v !is JsonNull).toString(),
    )

    private fun key(date: LocalDate = day, currency: String = "USD") = "$date|$currency|AMD"

    private fun scaled(value: String) = FixedDecimal.parse(value).scaled.toString()

    @Test
    fun `WHEN manual rates are set and one deleted EXPECT both pushed with their content`() = runBlocking {
        // Prepare
        rate(RateSource.MANUAL, "400")
        val deleted = rate(RateSource.MANUAL, "430", currency = "EUR")
        rates.delete(deleted)

        // Do
        val actual = captureAndPush().map { it.rateContent() }

        // Check
        val expected = listOf(
            listOf(key(currency = "EUR"), scaled("430"), "\"MANUAL\"", "true"),
            listOf(key(), scaled("400"), "\"MANUAL\"", "false"),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN only official and market rates are logged EXPECT nothing pushed and the log emptied`() = runBlocking {
        // Prepare
        rate(RateSource.CBA, "390")
        rate(RateSource.MARKET, "420", currency = "EUR")
        rates.delete(rate(RateSource.MARKET, "5", currency = "RUB"))

        // Do
        val actual = captureAndPush() to logged()

        // Check
        assertEquals(emptyList<SyncRecord>() to emptyList(), actual)
    }

    @Test
    fun `WHEN rates and other records share the log EXPECT all the others and manual rates pushed in order and the log emptied`() = runBlocking {
        // Prepare
        rate(RateSource.CBA, "390")
        val account = client.accounts.create(AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null))
        rate(RateSource.MARKET, "420", currency = "EUR")
        val operation = client.operations.create(OperationInput(day, OperationDetails.Expense(account, 1_000, null, null), "lunch", emptySet()))
        rate(RateSource.MANUAL, "5", currency = "RUB")
        rate(RateSource.CBA, "391", date = LocalDate(2026, 12, 2))
        client.get<SettingsRepository>().setMainCurrency(AMD)

        // Do
        val pushed = captureAndPush()
        val actual = Triple(
            pushed.map { it.type to it.id },
            pushed.single { it.type == EntityType.OPERATION }.fields.getValue("comment").v.toString(),
            logged(),
        )

        // Check
        val expected = Triple(
            listOf(
                EntityType.ACCOUNT to account.value.toString(),
                EntityType.EXCHANGE_RATE to key(currency = "RUB"),
                EntityType.OPERATION to operation.value.toString(),
                EntityType.SETTING to "main_currency",
            ),
            "\"lunch\"",
            emptyList<Any>(),
        )
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a manual rate is set over a downloaded one EXPECT the manual rate pushed`() = runBlocking {
        // Prepare
        rate(RateSource.CBA, "390")
        rate(RateSource.MANUAL, "400")

        // Do
        val actual = captureAndPush().map { it.rateContent() }

        // Check
        assertEquals(listOf(listOf(key(), scaled("400"), "\"MANUAL\"", "false")), actual)
    }

    @Test
    fun `WHEN a downloaded rate arrives over a manual one EXPECT the manual rate pushed`() = runBlocking {
        // Prepare
        client.koin.loadModules(listOf(ratesModule))
        rate(RateSource.MANUAL, "400")
        client.get<ServerRatesWriter>().writeOfficial(listOf(ServerOfficialRate(day, CurrencyCode("USD"), FixedDecimal.parse("390"), market = false)))

        // Do
        val actual = captureAndPush().map { it.rateContent() }

        // Check
        assertEquals(listOf(listOf(key(), scaled("400"), "\"MANUAL\"", "false")), actual)
    }

    @Test
    fun `WHEN a downloaded rate is made manual after a capture EXPECT it pushed by the next one`() = runBlocking {
        // Prepare
        rate(RateSource.CBA, "390")
        captureAndPush()
        rate(RateSource.MANUAL, "400")

        // Do
        val actual = captureAndPush().map { it.rateContent() }

        // Check
        assertEquals(listOf(listOf(key(), scaled("400"), "\"MANUAL\"", "false")), actual)
    }

    @Test
    fun `WHEN a downloaded rate takes the date of a deleted manual one EXPECT the deletion still pushed and the log emptied`() = runBlocking {
        // Prepare
        rates.delete(rate(RateSource.MANUAL, "400"))
        rate(RateSource.CBA, "390")

        // Do
        val actual = captureAndPush().map { it.rateContent() } to logged()

        // Check
        val expected = listOf(listOf(key(), scaled("400"), "\"MANUAL\"", "true")) to emptyList<Any>()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN downloaded rates are marked in bulk EXPECT manual rates and rows without a rate left unsynced`() = runBlocking {
        // Prepare
        rate(RateSource.CBA, "390")
        val manual = rate(RateSource.MANUAL, "430", currency = "EUR")
        val orphan = "00000000-0000-0000-0000-00000000bad1"
        client.database.changeLogQueries.insert(EntityType.EXCHANGE_RATE.name, orphan, "CREATE", T0)

        // Do
        q.markDownloadedRatesSynced()
        val actual = client.database.changeLogQueries.selectUnsynced().executeAsList().map { it.entity_id }

        // Check
        assertEquals(listOf(manual.value.toString(), orphan), actual)
    }

    @Test
    fun `WHEN the log is empty EXPECT capture to send no change_log notification`() {
        // Prepare
        var notifications = 0
        val listener = Query.Listener { notifications++ }
        val query = q.countUnsyncedChanges()
        query.addListener(listener)

        // Do
        tx { replica.capture() }
        query.removeListener(listener)

        // Check
        assertEquals(0, notifications)
    }

    @Test
    fun `WHEN amount edited EXPECT push carries the whole shape group with known stamps`() = runBlocking {
        // Prepare
        val (account, operation) = syncedOperation("lunch")
        client.advance(10)

        // Do
        client.operations.update(operation, OperationInput(day, OperationDetails.Expense(account, 2_000, null, null), "lunch", emptySet()))
        val record = tx {
            replica.capture()
            replica.pushBatch(client.clock.millis).single()
        }

        // Check
        val shape = setOf(
            "kind", "outcomeAccountId", "outcomeAmount", "incomeAccountId", "incomeAmount", "categoryId", "payeeId",
            "originalAmount", "originalCurrency", "conversionSource",
        )
        val edit = Hlc(client.clock.millis, 0, NODE)
        val expected = shape to setOf("outcomeAmount")
        val actual = record.fields.keys to record.fields.filterValues { it.t == edit }.keys
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server brings older value of a pending field EXPECT local edit kept and still queued`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        client.advance(10)
        val current = client.operations.observeOperation(operation).first()!!
        client.operations.update(operation, OperationInput(current.date, current.details, "mine", current.tagIds))
        tx { replica.capture() }
        val id = operation.value.toString()
        val server = tx { store.shadow(EntityType.OPERATION, id)!! } +
            ("comment" to FieldValue(JsonPrimitive("theirs"), Hlc(T0 + 60_000, 0, "device-b")))

        // Do
        tx {
            store.addInbox(listOf(SyncRecord(EntityType.OPERATION, id, server, T0, AUTHOR, revision = 1)))
            replica.applyInbox(AUTHOR, T0)
        }

        // Check
        val expected = "mine" to setOf("comment")
        val actual = client.operations.observeOperation(operation).first()!!.comment to outboxFields(EntityType.OPERATION, id)!!.keys
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server brings newer value of a pending field EXPECT server value written and queue emptied`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        client.advance(10)
        val current = client.operations.observeOperation(operation).first()!!
        client.operations.update(operation, OperationInput(current.date, current.details, "mine", current.tagIds))
        tx { replica.capture() }
        val id = operation.value.toString()
        val server = tx { store.shadow(EntityType.OPERATION, id)!! } +
            ("comment" to FieldValue(JsonPrimitive("theirs"), Hlc(client.clock.millis + 60_000, 0, "device-b")))

        // Do
        tx {
            store.addInbox(listOf(SyncRecord(EntityType.OPERATION, id, server, T0, AUTHOR, revision = 1)))
            replica.applyInbox(AUTHOR, T0)
        }

        // Check
        val expected = "theirs" to null
        val actual = client.operations.observeOperation(operation).first()!!.comment to outboxFields(EntityType.OPERATION, id)
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN server record has no reconciled field EXPECT operation applied as not reconciled`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        val id = operation.value.toString()
        val newId = "00000000-0000-0000-0000-00000000b002"
        val server = tx { store.shadow(EntityType.OPERATION, id)!! } - "reconciled"

        // Do
        tx {
            store.addInbox(listOf(SyncRecord(EntityType.OPERATION, newId, server, T0, AUTHOR, revision = 1)))
            replica.applyInbox(AUTHOR, T0)
        }

        // Check
        val expected = false
        val actual = client.operations.observeOperation(OperationId(kotlin.uuid.Uuid.parse(newId))).first()?.reconciled
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN record applied from server EXPECT no local change captured afterwards`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        val id = operation.value.toString()
        val server = tx { store.shadow(EntityType.OPERATION, id)!! } +
            ("comment" to FieldValue(JsonPrimitive("theirs"), Hlc(T0 + 60_000, 0, "device-b")))
        tx {
            store.addInbox(listOf(SyncRecord(EntityType.OPERATION, id, server, T0, AUTHOR, revision = 1)))
            replica.applyInbox(AUTHOR, T0)
        }

        // Do
        val pushed = tx {
            replica.capture()
            replica.pushBatch(client.clock.millis)
        }

        // Check
        assertEquals(emptyList(), pushed)
    }

    @Test
    fun `WHEN server rejected a record EXPECT it is not pushed again until edited`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        client.advance(1)
        val current = client.operations.observeOperation(operation).first()!!
        client.operations.update(operation, OperationInput(current.date, current.details, "bad", current.tagIds))
        val id = operation.value.toString()
        tx {
            replica.capture()
            replica.acknowledge(replica.pushBatch(client.clock.millis), setOf(EntityType.OPERATION to id))
        }

        // Do
        val again = tx {
            replica.capture()
            replica.pushBatch(client.clock.millis)
        }
        client.advance(1)
        client.operations.update(operation, OperationInput(current.date, current.details, "fixed", current.tagIds))
        val afterEdit = tx {
            replica.capture()
            replica.pushBatch(client.clock.millis)
        }

        // Check
        val expected = emptyList<String?>() to listOf<String?>("\"fixed\"")
        val actual = again.map { it.fields["comment"]?.v?.toString() } to afterEdit.map { it.fields["comment"]?.v?.toString() }
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN everything staged EXPECT official rates and the import cursor left out`() = runBlocking {
        // Prepare
        client.get<ExchangeRateRepository>().upsert(ExchangeRateInput(day, CurrencyCode("USD"), AMD, FixedDecimal.parse("390"), RateSource.CBA))
        client.get<SettingsRepository>().setLastImportAt(Instant.fromEpochMilliseconds(1))
        client.get<SettingsRepository>().setMainCurrency(AMD)

        // Do
        val staged = tx {
            replica.stageEverything(NODE)
            replica.pushBatch(client.clock.millis)
        }

        // Check
        val expected = listOf(EntityType.CATEGORY to "00000000-0000-0000-0000-000000000001", EntityType.SETTING to "main_currency")
        val actual = staged.map { it.type to it.id }.sortedBy { it.first }
        assertEquals(expected, actual)
    }
    @Test
    fun `WHEN local amount beats server amount and currency EXPECT whole local group kept and pushed`() = runBlocking {
        // Prepare
        val food = client.categories.create(
            app.moneta.core.model.category.CategoryInput(null, "Food", app.moneta.core.model.category.CategoryKind.EXPENSE, false, null, null),
        )
        val month = kotlinx.datetime.YearMonth(2026, 12)
        val budget = client.get<app.moneta.core.model.repository.BudgetRepository>()
        budget.setAllocations(listOf(app.moneta.core.model.budget.AllocationChange(food, month, app.moneta.core.model.money.Money(100, CurrencyCode("USD")))))
        tx {
            replica.stageEverything(NODE)
            replica.acknowledge(replica.pushBatch(client.clock.millis), emptySet())
        }
        val id = "${food.value}|2026-12"
        val theirs = Hlc(T0 + 60_000, 0, "device-b")
        val server = tx { store.shadow(EntityType.BUDGET_ALLOCATION, id)!! } +
            mapOf("amount" to FieldValue(JsonPrimitive(50_000), theirs), "currency" to FieldValue(JsonPrimitive("AMD"), theirs))
        client.advance(10)
        budget.setAllocations(listOf(app.moneta.core.model.budget.AllocationChange(food, month, app.moneta.core.model.money.Money(200, CurrencyCode("USD")))))

        // Do
        val pushed = tx {
            replica.capture()
            store.addInbox(listOf(SyncRecord(EntityType.BUDGET_ALLOCATION, id, server, T0, AUTHOR, revision = 1)))
            replica.applyInbox(AUTHOR, T0)
            replica.pushBatch(client.clock.millis).single()
        }

        // Check
        val expected = "200" to "\"USD\""
        val actual = pushed.fields.getValue("amount").v.toString() to pushed.fields.getValue("currency").v.toString()
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account renamed before the goal is pulled EXPECT only the name queued`() = runBlocking {
        // Prepare
        val id = syncedCardWithGoal()
        val expected = setOf("name")

        // Do
        tx { oldReplica.capture() }
        val actual = outboxFields(EntityType.ACCOUNT, id.value.toString())!!.keys

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN account renamed after the goal is pulled EXPECT the emptied goal queued too`() = runBlocking {
        // Prepare
        val id = syncedCardWithGoal()
        val expected = setOf("name", "goalAmount")

        // Do
        tx { replica.capture() }
        val actual = outboxFields(EntityType.ACCOUNT, id.value.toString())!!.keys

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan amount queued before the plan is pulled EXPECT push does not complete the plan group`() = runBlocking {
        // Prepare
        val card = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null)
        val id = client.accounts.create(card)
        client.accounts.updatePlanning(id, null, LoanPlan(5_000, LoanPaymentKind.ANNUITY, 100))
        tx {
            replica.stageEverything(NODE)
            replica.acknowledge(replica.pushBatch(client.clock.millis), emptySet())
        }
        val key = id.value.toString()
        tx { store.setOutbox(EntityType.ACCOUNT, key, mapOf("loanAmount" to FieldValue(JsonPrimitive(7_000L), Hlc(T0, 0, NODE)))) }
        val expected = setOf("loanAmount")

        // Do
        val actual = tx { oldReplica.pushBatch(client.clock.millis).single().fields.keys }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN loan amount queued after the plan is pulled EXPECT push completes the plan group`() = runBlocking {
        // Prepare
        val card = AccountInput("Card", AccountType.CARD, AMD, true, false, 0, day, null)
        val id = client.accounts.create(card)
        client.accounts.updatePlanning(id, null, LoanPlan(5_000, LoanPaymentKind.ANNUITY, 100))
        tx {
            replica.stageEverything(NODE)
            replica.acknowledge(replica.pushBatch(client.clock.millis), emptySet())
        }
        val key = id.value.toString()
        tx { store.setOutbox(EntityType.ACCOUNT, key, mapOf("loanAmount" to FieldValue(JsonPrimitive(7_000L), Hlc(T0, 0, NODE)))) }
        val expected = setOf("loanAmount", "loanPaymentKind", "loanPayment")

        // Do
        val actual = tx { replica.pushBatch(client.clock.millis).single().fields.keys }

        // Check
        assertEquals(expected, actual)
    }

    /** Edits the comment, captures it with [stamps] and returns the queued stamp. */
    private suspend fun commentStamp(id: OperationId, comment: String, stamps: Stamps): Hlc {
        val current = client.operations.observeOperation(id).first()!!
        client.operations.update(id, OperationInput(current.date, current.details, comment, current.tagIds))
        tx { Replica(q, client.get<SqlDriver>(), store, stamps, FieldRevisions.CURRENT) { error("No new ids") }.capture() }
        return outboxFields(EntityType.OPERATION, id.value.toString())!!.getValue("comment").t
    }

    @Test
    fun `WHEN the device clock is moved back or restarts EXPECT every new stamp above the queued and the known one`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        val seen = mutableListOf<Hlc>()
        val expected = List(6) { true }

        // Do
        // Two edits in one millisecond, each after a restart that forgot the last stamp; then the same with a known stamp.
        client.advance(4)
        seen += commentStamp(operation, "ahead", Stamps(NODE) { client.clock.millis })
        client.advance(-4)
        seen += commentStamp(operation, "same", Stamps(NODE) { client.clock.millis })
        seen += commentStamp(operation, "same again", Stamps(NODE) { client.clock.millis })
        tx { replica.acknowledge(replica.pushBatch(T0), emptySet()) }
        seen += commentStamp(operation, "known", Stamps(NODE) { client.clock.millis })
        client.advance(-60)
        seen += commentStamp(operation, "behind", Stamps(NODE) { client.clock.millis })
        client.advance(60 * 24)
        seen += commentStamp(operation, "ahead again", Stamps(NODE) { client.clock.millis })
        val aligned = tx { replica.pushBatch(T0) }.single().fields.getValue("comment").t
        val actual = seen.zipWithNext { earlier, later -> later > earlier } + (aligned > seen[2])

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN a rejected record is stamped far ahead EXPECT its stamp brought to the time of the server`() = runBlocking {
        // Prepare
        val (_, operation) = syncedOperation("lunch")
        val id = operation.value.toString()
        client.advance(60)
        val queued = commentStamp(operation, "dinner", stamps)
        tx { store.setOutbox(EntityType.OPERATION, id, store.outbox(EntityType.OPERATION, id)!!.fields, rejected = true) }
        val expected = Hlc(T0 + 1, queued.counter, NODE) to true

        // Do
        tx { replica.pushBatch(T0 + 1) }
        val actual = tx { store.outbox(EntityType.OPERATION, id)!! }.let { it.fields.getValue("comment").t to it.rejected }

        // Check
        assertEquals(expected, actual)
    }
}
