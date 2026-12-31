package app.moneta.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Swift has its own copy of the colours: the app and the widgets of the iPhone must show the numbers of Kotlin. */
class SwiftColorsTest {
    // Tests run in the folder of the module.
    private val iosApp = File("../../iosApp")

    /** Drawn by Swift only, there is nothing to compare with. */
    private val onlySwift = setOf("keyboard")

    private fun kotlinColors(dark: Boolean): Map<String, Color> {
        val scheme = monetaColorScheme(dark)
        val extended = monetaExtendedColors(dark)
        return mapOf(
            "main" to scheme.primary,
            "onMain" to scheme.onPrimary,
            "budgetOk" to extended.budgetOk,
            "freeContainer" to extended.budgetOkContainer,
            "onFreeContainer" to extended.onBudgetOkContainer,
            "overspent" to extended.budgetOver,
            "overContainer" to scheme.errorContainer,
            "onOverContainer" to scheme.onErrorContainer,
            "warning" to extended.budgetWarn,
            "planned" to extended.planned,
            "onPlanned" to extended.onPlanned,
            "plannedContainer" to extended.plannedContainer,
            "onPlannedContainer" to extended.onPlannedContainer,
        )
    }

    private fun rgb(color: Color): Int = color.toArgb() and 0xFFFFFF

    @Test
    fun `WHEN Swift colours read EXPECT the numbers of Kotlin`() {
        // Prepare
        val light = kotlinColors(dark = false)
        val dark = kotlinColors(dark = true)
        val expected = light.keys.associateWith { rgb(light.getValue(it)) to rgb(dark.getValue(it)) }
        val line = Regex("static let (\\w+) = Color\\(light: 0x([0-9A-F]{6}), dark: 0x([0-9A-F]{6})\\)")

        // Do
        val actual = line.findAll(File(iosApp, "Shared/MonetaColors.swift").readText())
            .filter { it.groupValues[1] !in onlySwift }
            .associate { it.groupValues[1] to (it.groupValues[2].toInt(16) to it.groupValues[3].toInt(16)) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN accent colour of the iOS app read EXPECT the primary of Kotlin`() {
        // Prepare
        val expected = listOf(rgb(monetaColorScheme(false).primary), rgb(monetaColorScheme(true).primary))
        val components = Regex("\"red\" : \"0x(\\w\\w)\", \"green\" : \"0x(\\w\\w)\", \"blue\" : \"0x(\\w\\w)\"")

        // Do
        val actual = components.findAll(File(iosApp, "iosApp/Assets.xcassets/AccentColor.colorset/Contents.json").readText())
            .map { "${it.groupValues[1]}${it.groupValues[2]}${it.groupValues[3]}".toInt(16) }
            .toList()

        // Check
        assertEquals(expected, actual)
    }
}
