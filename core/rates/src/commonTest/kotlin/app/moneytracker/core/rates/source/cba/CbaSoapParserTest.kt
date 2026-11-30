package app.moneytracker.core.rates.source.cba

import app.moneytracker.core.model.money.CurrencyCode
import app.moneytracker.core.model.money.FixedDecimal
import app.moneytracker.core.rates.source.FetchedRate
import app.moneytracker.core.rates.source.OfficialSnapshot
import app.moneytracker.core.rates.source.RatesSourceException
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val USD = CurrencyCode("USD")
private val JPY = CurrencyCode("JPY")
private val IRR = CurrencyCode("IRR")
private val RUB = CurrencyCode("RUB")

// Synthetic responses shaped like the real ones recorded in the 0.2 spike; the numbers are made up.
private const val LATEST_XML = """<?xml version="1.0" encoding="utf-8"?><soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><soap:Body><ExchangeRatesLatestResponse xmlns="http://www.cba.am/"><ExchangeRatesLatestResult><CurrentDate>2030-05-17T00:00:00</CurrentDate><NextAvailableDate xsi:nil="true" /><PreviousAvailableDate>2030-05-16T00:00:00</PreviousAvailableDate><Rates><ExchangeRate><ISO>USD</ISO><Amount>1</Amount><Rate>400.5</Rate><Difference>-0.1</Difference></ExchangeRate><ExchangeRate><ISO>JPY</ISO><Amount>10</Amount><Rate>25.678</Rate><Difference>0.01</Difference></ExchangeRate><ExchangeRate><ISO>IRR</ISO><Amount>100</Amount><Rate>0.0123</Rate><Difference>0</Difference></ExchangeRate></Rates></ExchangeRatesLatestResult></ExchangeRatesLatestResponse></soap:Body></soap:Envelope>"""

private const val RANGE_XML = """<?xml version="1.0" encoding="utf-8"?><soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><ExchangeRatesByDateRangeByISOResponse xmlns="http://www.cba.am/"><ExchangeRatesByDateRangeByISOResult><xs:schema id="NewDataSet" xmlns="" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:msdata="urn:schemas-microsoft-com:xml-msdata"><xs:element name="NewDataSet" msdata:IsDataSet="true" msdata:MainDataTable="ExchangeRatesByRange"><xs:complexType><xs:choice minOccurs="0" maxOccurs="unbounded"><xs:element name="ExchangeRatesByRange"><xs:complexType><xs:sequence><xs:element name="Rate" type="xs:decimal" minOccurs="0" /><xs:element name="ISO" minOccurs="0" /></xs:sequence></xs:complexType></xs:element></xs:choice></xs:complexType></xs:element></xs:schema><diffgr:diffgram xmlns:msdata="urn:schemas-microsoft-com:xml-msdata" xmlns:diffgr="urn:schemas-microsoft-com:xml-diffgram-v1"><DocumentElement xmlns=""><ExchangeRatesByRange diffgr:id="ExchangeRatesByRange1" msdata:rowOrder="0"><Rate>500.25</Rate><Amount>1</Amount><ISO>USD</ISO><Diff>1.5</Diff><RateDate>2010-03-01T00:00:00+04:00</RateDate></ExchangeRatesByRange><ExchangeRatesByRange diffgr:id="ExchangeRatesByRange2" msdata:rowOrder="1"><Rate>7.5</Rate><Amount>1</Amount><ISO>RUB</ISO><Diff>0.1</Diff><RateDate>2010-03-02T00:00:00+04:00</RateDate></ExchangeRatesByRange></DocumentElement></diffgr:diffgram></ExchangeRatesByDateRangeByISOResult></ExchangeRatesByDateRangeByISOResponse></soap:Body></soap:Envelope>"""

private const val EMPTY_RANGE_XML = """<?xml version="1.0" encoding="utf-8"?><soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><ExchangeRatesByDateRangeByISOResponse xmlns="http://www.cba.am/"><ExchangeRatesByDateRangeByISOResult><xs:schema id="NewDataSet" xmlns="" xmlns:xs="http://www.w3.org/2001/XMLSchema"></xs:schema><diffgr:diffgram xmlns:diffgr="urn:schemas-microsoft-com:xml-diffgram-v1" /></ExchangeRatesByDateRangeByISOResult></ExchangeRatesByDateRangeByISOResponse></soap:Body></soap:Envelope>"""

private const val FAULT_XML = """<?xml version="1.0" encoding="utf-8"?><soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body><soap:Fault><faultcode>soap:Server</faultcode><faultstring>Server was unable to process request. ---&gt; Nullable object must have a value.</faultstring><detail /></soap:Fault></soap:Body></soap:Envelope>"""

private const val MALFORMED_RATE_XML = """<ExchangeRatesLatestResult><CurrentDate>2030-05-17T00:00:00</CurrentDate><Rates><ExchangeRate><ISO>USD</ISO><Amount>1</Amount><Rate>4O0.5</Rate></ExchangeRate></Rates></ExchangeRatesLatestResult>"""

private const val ONE_BAD_ROW_XML = """<ExchangeRatesLatestResult><CurrentDate>2030-05-17T00:00:00</CurrentDate><Rates><ExchangeRate><ISO>USD</ISO><Amount>1</Amount><Rate>400.5</Rate></ExchangeRate><ExchangeRate><ISO>XXQ1</ISO><Amount>1</Amount><Rate>0</Rate></ExchangeRate></Rates></ExchangeRatesLatestResult>"""

class CbaSoapParserTest {

    @Test
    fun `WHEN latest response parsed EXPECT response date and rates divided by nominal`() {
        // Prepare
        val date = LocalDate(2030, 5, 17)
        val expected = OfficialSnapshot(
            date,
            listOf(
                FetchedRate(USD, date, FixedDecimal.parse("400.5")),
                FetchedRate(JPY, date, FixedDecimal.parse("2.5678")),
                FetchedRate(IRR, date, FixedDecimal.parse("0.000123")),
            ),
        )

        // Do
        val actual = CbaSoapParser.parseLatest(LATEST_XML)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN range response parsed EXPECT schema skipped and Yerevan dates taken from RateDate`() {
        // Prepare
        val expected = listOf(
            FetchedRate(USD, LocalDate(2010, 3, 1), FixedDecimal.parse("500.25")),
            FetchedRate(RUB, LocalDate(2010, 3, 2), FixedDecimal.parse("7.5")),
        )

        // Do
        val actual = CbaSoapParser.parseRange(RANGE_XML)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN range response has no rows EXPECT empty list`() {
        // Prepare
        val expected = emptyList<FetchedRate>()

        // Do
        val actual = CbaSoapParser.parseRange(EMPTY_RANGE_XML)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN response is SOAP fault EXPECT source exception with unescaped server reason`() {
        // Prepare
        val expected = "CBA fault: Server was unable to process request. ---> Nullable object must have a value."

        // Do
        val actual = assertFailsWith<RatesSourceException> { CbaSoapParser.parseRange(FAULT_XML) }.message

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rate is not a number EXPECT source exception`() {
        // Prepare
        val expected = "Malformed rate '4O0.5'"

        // Do
        val actual = assertFailsWith<RatesSourceException> { CbaSoapParser.parseLatest(MALFORMED_RATE_XML) }.message

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN one row is unreadable EXPECT it skipped and other rows kept`() {
        // Prepare
        val date = LocalDate(2030, 5, 17)
        val expected = OfficialSnapshot(date, listOf(FetchedRate(USD, date, FixedDecimal.parse("400.5"))))

        // Do
        val actual = CbaSoapParser.parseLatest(ONE_BAD_ROW_XML)

        // Check
        assertEquals(expected, actual)
    }
}
