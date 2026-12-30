package app.moneta.feature.categories.ios

import app.moneta.core.designsystem.component.iconName
import app.moneta.core.model.account.AccountType
import app.moneta.feature.categories.logic.CategoryIcons
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.TextLine
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IconNamesTest {
    private val root = checkNotNull(getenv("MONETA_ROOT")?.toKString()) { "MONETA_ROOT is not set" }

    private fun read(path: String): String = checkNotNull(NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, error = null)) { path }

    /** The names the import from Zenmoney can write, from its own source: the module is not built for iOS. */
    private fun importedIcons(): List<String> =
        Regex("to \"([a-z0-9_]+)\"").findAll(read("$root/import/zenmoney/src/commonMain/kotlin/app/moneta/imports/zenmoney/mapper/ZenIcons.kt")).map { it.groupValues[1] }.toList()

    private fun sources(folder: String, extension: String, only: String = ""): List<String> =
        NSFileManager.defaultManager.subpathsAtPath("$root/$folder").orEmpty().map { it.toString() }
            .filter { it.endsWith(extension) && only in it && "build/" !in it }.map { read("$root/$folder/$it") }

    /** The literals on the lines that draw an icon: in the iOS screens, the native part and the widgets. */
    private fun calledIcons(): List<String> {
        val call = Regex("\\b(MtIcon|IosAvatar|RowAvatar|RowSymbol|EmptyNote|Empty|RowSign|SignUi|sign|RowAction|MenuChoice|Chip|Tile|Arrow|Row|MoreRow|PickRow|Image|image)\\(|symbol|Symbol|icon: ")
        val name = Regex("\"([a-z][a-z0-9]*(?:_[a-z0-9]+)+|add|check|close|edit|delete|search|error|warning|help|info|sync|undo|menu|flag|sell|block|group|person|backup|category|computer|plus|pencil|trash|checkmark|xmark|ellipsis|repeat|[a-z]+(?:\\.[a-z0-9]+)+)\"")
        val lines = (sources("feature", ".kt", "src/iosMain/") + sources("core/designsystem/src/iosMain", ".kt") + sources("iosApp", ".swift")).flatMap { it.lines() }
        return lines.filter { call.containsMatchIn(it) && "systemImage" !in it && "descriptor(" !in it }.flatMap { line -> name.findAll(line).map { it.groupValues[1] } }
    }

    /** The font draws a known name as one glyph as wide as it is high, and any other one as letters. */
    private fun unknown(names: List<String>, font: String): List<String> {
        val path = "$root/core/designsystem/src/commonMain/composeResources/font/$font.ttf"
        val typeface = checkNotNull(FontMgr.default.makeFromFile(path)) { path }
        return names.distinct().filter { TextLine.make(it, Font(typeface, 24f)).width > 24f * 1.5f }
    }

    @Test
    fun `WHEN icon comes from the form or the import or an account or a screen EXPECT both fonts know its name`() {
        // Prepare
        val imported = importedIcons()
        val called = calledIcons()
        val names = CategoryIcons + imported + AccountType.entries.map { it.iconName() } + called

        // Do
        val actual = listOf("material_symbols_rounded", "material_symbols_rounded_filled").map { unknown(names, it) }

        // Check
        assertTrue(imported.size > 30 && called.size > 100, "The icons were not found: ${imported.size}, ${called.size}")
        assertEquals(listOf(emptyList(), emptyList()), actual)
        assertEquals(listOf("creditcard.fill"), unknown(listOf("creditcard.fill"), "material_symbols_rounded"))
    }
}
