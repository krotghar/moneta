package app.moneta.feature.budget.state

import app.moneta.core.model.money.CurrencyCode
import app.moneta.core.model.money.Money
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import app.moneta.feature.budget.state.EnvelopeRole
import kotlin.test.assertEquals

private val AMD = CurrencyCode("AMD")
private val october = YearMonth(2026, 10)
private const val SEP = " ⁠"

private fun amd(units: Long) = Money(units * 100, AMD)

/** «Кафе» of the canvas: allocated 30 000, spent 37 500, refunds 1 200, «Доступно» −6 300, free 38 810. */
private val cafe = EnvelopeEditFigures(
    was = amd(30_000),
    available = amd(-6_300),
    carryover = amd(0),
    spent = amd(37_500),
    refunds = amd(1_200),
    free = amd(38_810),
    lastMonth = LastMonth(allocated = amd(30_000), spent = amd(37_500)),
)

/** «Отпуск» of the canvas: carried over 180 000, allocated 50 000, nothing spent, «Доступно» 230 000. */
private val vacation = EnvelopeEditFigures(
    was = amd(50_000),
    available = amd(230_000),
    carryover = amd(180_000),
    spent = amd(0),
    refunds = amd(0),
    free = amd(38_810),
)

class EnvelopeEditorTest {

    @Test
    fun `WHEN amount raised within free money EXPECT it is taken from free money`() {
        // Prepare
        val expected = FreeEffect.Take(amd(6_300), before = amd(38_810), after = amd(32_510))

        // Do
        val actual = EnvelopeEditor.freeEffect(cafe, amd(36_300).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount lowered EXPECT difference returns to free money`() {
        // Prepare
        val expected = FreeEffect.Return(amd(30_000), before = amd(38_810), after = amd(68_810))

        // Do
        val actual = EnvelopeEditor.freeEffect(vacation, amd(20_000).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount raised beyond free money EXPECT shortage by how much free money goes below zero`() {
        // Prepare
        val figures = cafe.copy(free = amd(3_000))
        val expected = FreeEffect.Short(amd(3_300), before = amd(3_000), after = amd(-3_300))

        // Do
        val actual = EnvelopeEditor.freeEffect(figures, amd(36_300).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount lowered while free money is negative EXPECT return not shortage`() {
        // Prepare
        val figures = vacation.copy(free = amd(-11_190))
        val expected = FreeEffect.Return(amd(11_190), before = amd(-11_190), after = amd(0))

        // Do
        val actual = EnvelopeEditor.freeEffect(figures, amd(38_810).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount not changed EXPECT free money unchanged`() {
        // Prepare
        val expected = FreeEffect.Unchanged(amd(38_810))

        // Do
        val actual = EnvelopeEditor.freeEffect(cafe, amd(30_000).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN amount changed EXPECT available moves by the difference`() {
        // Prepare
        val expected = amd(0)

        // Do
        val actual = EnvelopeEditor.availableAfter(cafe, amd(36_300).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formula built for envelope without carryover EXPECT allocation spending and refunds`() {
        // Prepare
        val expected = "распределено 36${SEP}300 − потрачено 37${SEP}500 + возвраты 1${SEP}200"

        // Do
        val actual = EnvelopeEditor.formula(cafe, amd(36_300).amountMinor, YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formula built for envelope without spending EXPECT carryover and allocation only`() {
        // Prepare
        val expected = "осталось с ноября 180${SEP}000 + распределено 20${SEP}000"

        // Do
        val actual = EnvelopeEditor.formula(vacation, amd(20_000).amountMinor, YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formula built with zero allocation EXPECT allocation still written`() {
        // Prepare
        val expected = "осталось с ноября 180${SEP}000 + распределено 0"

        // Do
        val actual = EnvelopeEditor.formula(vacation, 0, YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN last month was allocated and spent differently EXPECT a chip for each amount`() {
        // Prepare
        val figures = cafe.copy(lastMonth = LastMonth(allocated = amd(35_000), spent = amd(37_500)))
        val expected = listOf(
            EditChip(EditChipKind.CoverOverspending, "покрыть перерасход · 6${SEP}300", amd(36_300)),
            EditChip(EditChipKind.LastMonth, "как в октябре · 35${SEP}000", amd(35_000)),
            EditChip(EditChipKind.LastSpent, "потрачено в октябре · 37${SEP}500", amd(37_500)),
        )

        // Do
        val actual = EnvelopeEditor.chips(figures, october, amd(30_000).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN envelope with rest edited EXPECT return rest chip not below zero`() {
        // Prepare
        val expected = listOf(
            EditChip(EditChipKind.ReturnRest, "вернуть остаток · 50${SEP}000", amd(0)),
            EditChip(EditChipKind.AsWas, "как было · 50${SEP}000", amd(50_000)),
        )

        // Do
        val actual = EnvelopeEditor.chips(vacation, october, amd(20_000).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free money is negative EXPECT close minus chip instead of return rest`() {
        // Prepare
        val figures = vacation.copy(free = amd(-11_190))
        val expected = listOf(EditChip(EditChipKind.CloseFreeMinus, "закрыть минус Свободных · 11${SEP}190", amd(38_810)))

        // Do
        val actual = EnvelopeEditor.chips(figures, october, amd(50_000).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rest is larger than the allocation EXPECT chip returns only the allocation`() {
        // Prepare
        val figures = vacation.copy(available = amd(230_000), was = amd(10_000))
        val expected = EditChip(EditChipKind.ReturnRest, "вернуть остаток · 10${SEP}000", amd(0))

        // Do
        val actual = EnvelopeEditor.chips(figures, october, null).first { it.kind == EditChipKind.ReturnRest }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN rest is smaller than the allocation EXPECT chip returns only the rest`() {
        // Prepare
        val figures = vacation.copy(available = amd(5_000), was = amd(30_000), carryover = amd(0))
        val expected = EditChip(EditChipKind.ReturnRest, "вернуть остаток · 5${SEP}000", amd(25_000))

        // Do
        val actual = EnvelopeEditor.chips(figures, october, null).first { it.kind == EditChipKind.ReturnRest }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN allocation is negative EXPECT no return rest chip and as was with true minus`() {
        // Prepare
        val figures = vacation.copy(available = amd(1_000), was = amd(-500), carryover = amd(1_500))
        val expected = listOf(EditChip(EditChipKind.AsWas, "как было · \u2212500", amd(-500)))

        // Do
        val actual = EnvelopeEditor.chips(figures, october, 0)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN free minus is larger than the rest EXPECT close minus chip limited by available`() {
        // Prepare
        val figures = vacation.copy(free = amd(-11_190), available = amd(5_000))
        val expected = EditChip(EditChipKind.CloseFreeMinus, "закрыть минус Свободных · 5${SEP}000", amd(45_000))

        // Do
        val actual = EnvelopeEditor.chips(figures, october, null).first { it.kind == EditChipKind.CloseFreeMinus }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN formula built with negative allocation EXPECT allocation with true minus`() {
        // Prepare
        val figures = vacation.copy(carryover = amd(1_500))
        val expected = "осталось с ноября 1${SEP}500 + распределено \u2212500"

        // Do
        val actual = EnvelopeEditor.formula(figures, amd(-500).amountMinor, YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory overspent by group coverage and amount lowered EXPECT available after counts the group reserve`() {
        // Prepare: raw −1 500, covered 1 500, the group has 3 500 more; lowering by 2 000 makes raw −3 500
        val child = vacation.copy(
            was = amd(8_000), available = amd(0), carryover = amd(0), role = EnvelopeRole.Child,
            covered = amd(1_500), reserve = amd(3_500),
        )
        val expected = amd(0)

        // Do
        val actual = EnvelopeEditor.availableAfter(child, amd(6_000).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN group own envelope raised EXPECT available after is reduced by what it gives to subcategories`() {
        // Prepare
        val pool = vacation.copy(
            was = amd(5_000), available = amd(3_500), carryover = amd(0), role = EnvelopeRole.Pool,
            covered = amd(-1_500), childrenUncovered = amd(1_000),
        )
        val expected = amd(7_500)

        // Do
        val actual = EnvelopeEditor.availableAfter(pool, amd(10_000).amountMinor)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN subcategory was covered EXPECT formula has the parent coverage term`() {
        // Prepare
        val child = vacation.copy(was = amd(8_000), available = amd(0), carryover = amd(0), role = EnvelopeRole.Child, covered = amd(1_500))
        val expected = "распределено 8${SEP}000 + покрыто родителем 1${SEP}500"

        // Do
        val actual = EnvelopeEditor.formula(child, amd(8_000).amountMinor, YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope gave money EXPECT formula has the coverage term`() {
        // Prepare
        val pool = vacation.copy(
            was = amd(5_000), available = amd(3_500), carryover = amd(0), role = EnvelopeRole.Pool, covered = amd(-1_500),
        )
        val expected = "распределено 5${SEP}000 − покрыл перерасход 1${SEP}500"

        // Do
        val actual = EnvelopeEditor.formula(pool, amd(5_000).amountMinor, YearMonth(2026, 11))

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN own envelope has uncovered subcategories EXPECT cover children chip with their sum and own minus`() {
        // Prepare
        val pool = vacation.copy(
            was = amd(5_000), available = amd(0), carryover = amd(0), role = EnvelopeRole.Pool,
            covered = amd(-5_000), childrenUncovered = amd(1_000),
        )
        val expected = EditChip(EditChipKind.CoverChildren, "покрыть перерасход подкатегорий · 1${SEP}000", amd(6_000))

        // Do
        val actual = EnvelopeEditor.chips(pool, october, null).first()

        // Check
        assertEquals(expected, actual)
    }
}
