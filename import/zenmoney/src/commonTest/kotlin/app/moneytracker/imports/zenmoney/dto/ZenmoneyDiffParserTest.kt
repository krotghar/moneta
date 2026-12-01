package app.moneytracker.imports.zenmoney.dto

import kotlin.test.Test
import kotlin.test.assertEquals

private const val TRANSACTION_IN_DOLLARS = """{"serverTimestamp":1,"transaction":[{"id":"tx-1","date":"2026-11-30",""" +
    """"income":0,"outcome":9062.5,"incomeAccount":"acc","outcomeAccount":"acc","incomeInstrument":3,""" +
    """"outcomeInstrument":3,"opIncome":null,"opIncomeInstrument":null,"opOutcome":25,"opOutcomeInstrument":1}]}"""

class ZenmoneyDiffParserTest {

    @Test
    fun `WHEN transaction has op fields EXPECT original amount and instrument read`() {
        // Prepare
        val expected = listOf(listOf(null, null, ZenAmount("25"), 1))

        // Do
        val actual = ZenmoneyDiffParser.parse(TRANSACTION_IN_DOLLARS).transaction
            .map { listOf(it.opIncome, it.opIncomeInstrument, it.opOutcome, it.opOutcomeInstrument) }

        // Check
        assertEquals(expected, actual)
    }
}
