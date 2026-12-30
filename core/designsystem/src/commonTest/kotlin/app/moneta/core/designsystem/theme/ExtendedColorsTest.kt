package app.moneta.core.designsystem.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

private val foreignLight = lightColorScheme(
    primary = Color(0xFFB85C38),
    primaryContainer = Color(0xFFFFDBCF),
    onPrimaryContainer = Color(0xFF3A0B00),
    tertiary = Color(0xFF6B5E2F),
    error = Color(0xFF111111),
    onError = Color(0xFF222222),
    errorContainer = Color(0xFF333333),
    onErrorContainer = Color(0xFF444444),
    scrim = Color(0xFF000000),
)
private val foreignDark = darkColorScheme(
    primary = Color(0xFFFFB59B),
    primaryContainer = Color(0xFF8F4524),
    onPrimaryContainer = Color(0xFFFFDBCF),
    tertiary = Color(0xFFD7C68D),
    error = Color(0xFFEEEEEE),
    onError = Color(0xFFDDDDDD),
    errorContainer = Color(0xFFCCCCCC),
    onErrorContainer = Color(0xFFBBBBBB),
    scrim = Color(0xFF000000),
)

class ExtendedColorsTest {

    @Test
    fun `WHEN moneta light scheme EXPECT budget ok tokens equal its primary roles`() {
        // Prepare
        val expected = listOf(LightColors.primary, LightColors.primaryContainer, LightColors.onPrimaryContainer)

        // Do
        val colors = extendedColors(LightColors, dark = false)
        val actual = listOf(colors.budgetOk, colors.budgetOkContainer, colors.onBudgetOkContainer)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN moneta dark scheme EXPECT budget ok tokens equal its primary roles`() {
        // Prepare
        val expected = listOf(DarkColors.primary, DarkColors.primaryContainer, DarkColors.onPrimaryContainer)

        // Do
        val colors = extendedColors(DarkColors, dark = true)
        val actual = listOf(colors.budgetOk, colors.budgetOkContainer, colors.onBudgetOkContainer)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign light scheme EXPECT budget ok tokens stay moneta`() {
        // Prepare
        val moneta = extendedColors(LightColors, dark = false)
        val expected = listOf(moneta.budgetOk, moneta.budgetOkContainer, moneta.onBudgetOkContainer)

        // Do
        val colors = extendedColors(foreignLight, dark = false)
        val actual = listOf(colors.budgetOk, colors.budgetOkContainer, colors.onBudgetOkContainer)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign dark scheme EXPECT budget ok tokens stay moneta`() {
        // Prepare
        val moneta = extendedColors(DarkColors, dark = true)
        val expected = listOf(moneta.budgetOk, moneta.budgetOkContainer, moneta.onBudgetOkContainer)

        // Do
        val colors = extendedColors(foreignDark, dark = true)
        val actual = listOf(colors.budgetOk, colors.budgetOkContainer, colors.onBudgetOkContainer)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign light scheme EXPECT planned tokens stay moneta`() {
        // Prepare
        val moneta = extendedColors(LightColors, dark = false)
        val expected = listOf(moneta.planned, moneta.onPlanned, moneta.plannedContainer, moneta.onPlannedContainer)

        // Do
        val colors = extendedColors(foreignLight, dark = false)
        val actual = listOf(colors.planned, colors.onPlanned, colors.plannedContainer, colors.onPlannedContainer)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN foreign dark scheme EXPECT planned tokens stay moneta`() {
        // Prepare
        val moneta = extendedColors(DarkColors, dark = true)
        val expected = listOf(moneta.planned, moneta.onPlanned, moneta.plannedContainer, moneta.onPlannedContainer)

        // Do
        val colors = extendedColors(foreignDark, dark = true)
        val actual = listOf(colors.planned, colors.onPlanned, colors.plannedContainer, colors.onPlannedContainer)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fixed roles applied to foreign light scheme EXPECT error roles and scrim moneta`() {
        // Prepare
        val expected = listOf(LightColors.error, LightColors.onError, LightColors.errorContainer, LightColors.onErrorContainer, LightColors.scrim)

        // Do
        val scheme = foreignLight.withMonetaFixedRoles(dark = false)
        val actual = listOf(scheme.error, scheme.onError, scheme.errorContainer, scheme.onErrorContainer, scheme.scrim)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fixed roles applied to foreign dark scheme EXPECT error roles and scrim moneta`() {
        // Prepare
        val expected = listOf(DarkColors.error, DarkColors.onError, DarkColors.errorContainer, DarkColors.onErrorContainer, DarkColors.scrim)

        // Do
        val scheme = foreignDark.withMonetaFixedRoles(dark = true)
        val actual = listOf(scheme.error, scheme.onError, scheme.errorContainer, scheme.onErrorContainer, scheme.scrim)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fixed roles applied to foreign light scheme EXPECT brand roles stay foreign`() {
        // Prepare
        val expected = listOf(foreignLight.primary, foreignLight.surface, foreignLight.tertiary)

        // Do
        val scheme = foreignLight.withMonetaFixedRoles(dark = false)
        val actual = listOf(scheme.primary, scheme.surface, scheme.tertiary)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN fixed roles applied to foreign dark scheme EXPECT brand roles stay foreign`() {
        // Prepare
        val expected = listOf(foreignDark.primary, foreignDark.surface, foreignDark.tertiary)

        // Do
        val scheme = foreignDark.withMonetaFixedRoles(dark = true)
        val actual = listOf(scheme.primary, scheme.surface, scheme.tertiary)

        // Check
        assertEquals(expected, actual)
    }
}
