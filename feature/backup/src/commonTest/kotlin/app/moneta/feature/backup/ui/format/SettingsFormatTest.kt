package app.moneta.feature.backup.ui.format

import app.moneta.core.model.money.CurrencyCode
import app.moneta.feature.backup.settings.ColorSource
import app.moneta.feature.backup.settings.ThemeMode
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

private val yerevan = TimeZone.of("Asia/Yerevan")
private val exportedAt = Instant.parse("2026-11-28T17:40:00Z")
private val todayInSameYear = LocalDate(2026, 11, 30)
private val todayInNextYear = LocalDate(2027, 1, 5)

class SettingsFormatTest {

    @Test
    fun `WHEN backup made in current year EXPECT date without year`() {
        // Prepare
        val expected = "28 ноября, 21:40"

        // Do
        val actual = formatBackupDate(exportedAt, yerevan, todayInSameYear)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup made in another year EXPECT date with year`() {
        // Prepare
        val expected = "28 ноября 2026, 21:40"

        // Do
        val actual = formatBackupDate(exportedAt, yerevan, todayInNextYear)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN backup made near midnight UTC EXPECT date in given time zone`() {
        // Prepare
        val instant = Instant.parse("2026-11-28T20:30:00Z")
        val expected = "29 ноября, 00:30"

        // Do
        val actual = formatBackupDate(instant, yerevan, todayInSameYear)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN hour and minute are single digit EXPECT leading zeros`() {
        // Prepare
        val instant = Instant.parse("2026-03-05T09:05:00Z")
        val expected = "5 марта, 09:05"

        // Do
        val actual = formatBackupDate(instant, TimeZone.UTC, todayInSameYear)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN plural form chosen for several counts EXPECT russian forms`() {
        // Prepare
        val expected = listOf("one", "few", "many", "many", "one", "few", "many", "many")

        // Do
        val actual = listOf(1, 2, 5, 11, 21, 22, 25, 111).map { pluralRu(it, "one", "few", "many") }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN categories subtitle built for several counts EXPECT agreed forms`() {
        // Prepare
        val expected = listOf("38 категорий · 12 меток", "1 категория · 2 метки", "0 категорий · 0 меток")

        // Do
        val actual = listOf(categoriesSubtitle(38, 12), categoriesSubtitle(1, 2), categoriesSubtitle(0, 0))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has sign EXPECT sign and code`() {
        // Prepare
        val expected = "֏ AMD"

        // Do
        val actual = currencyLabel(CurrencyCode("AMD"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN currency has no sign EXPECT code only`() {
        // Prepare
        val expected = "CHF"

        // Do
        val actual = currencyLabel(CurrencyCode("CHF"))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN nothing imported EXPECT import subtitle says there was none`() {
        // Prepare
        val expected = "ещё не было"

        // Do
        val actual = importSubtitle(null, yerevan, todayInSameYear)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN import finished EXPECT import subtitle with date`() {
        // Prepare
        val expected = "последний — 28 ноября, 21:40"

        // Do
        val actual = importSubtitle(exportedAt, yerevan, todayInSameYear)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN theme labels built for every mode EXPECT lowercase captions`() {
        // Prepare
        val expected = listOf("как в системе", "светлая", "тёмная")

        // Do
        val actual = ThemeMode.entries.map(::themeModeLabel)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN color source labelled EXPECT lowercase label for each source`() {
        // Prepare
        val expected = listOf("как обои", "moneta")

        // Do
        val actual = ColorSource.entries.map(::colorSourceLabel)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN there are no rates EXPECT rates subtitle with schedule only`() {
        // Prepare
        val expected = "ЦБ Армении · раз в день"

        // Do
        val actual = ratesSubtitle(null, yerevan, todayInSameYear)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rates were updated EXPECT rates subtitle with update time`() {
        // Prepare
        val expected = "ЦБ Армении · обновлено 28 ноября, 21:40"

        // Do
        val actual = ratesSubtitle(exportedAt, yerevan, todayInSameYear)

        // Check
        assertEquals(expected, actual)
    }
}
