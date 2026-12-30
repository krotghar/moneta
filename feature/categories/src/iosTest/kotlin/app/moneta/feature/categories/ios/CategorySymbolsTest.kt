package app.moneta.feature.categories.ios

import app.moneta.core.designsystem.component.iconName
import app.moneta.core.designsystem.ios.sfSymbolOf
import app.moneta.core.model.account.AccountType
import app.moneta.feature.categories.logic.CategoryIcons
import app.moneta.feature.categories.logic.PLACEHOLDER_ICON
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.UIKit.UIImage
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class CategorySymbolsTest {

    /** The names the import from Zenmoney can write, from its own source: the module is not built for iOS. */
    private fun importedIcons(): List<String> {
        val path = checkNotNull(getenv("MONETA_ZEN_ICONS")?.toKString()) { "MONETA_ZEN_ICONS is not set" }
        val source = checkNotNull(NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, error = null))
        return Regex("to \"([a-z0-9_]+)\"").findAll(source).map { it.groupValues[1] }.toList()
    }

    @Test
    fun `WHEN icon comes from the form or the import or an account EXPECT a symbol of its own that the system has`() {
        // Prepare
        val imported = importedIcons()
        val names = (CategoryIcons + imported + AccountType.entries.map { it.iconName() }).distinct() - PLACEHOLDER_ICON

        // Do
        val generic = names.filter { sfSymbolOf(it) == sfSymbolOf(PLACEHOLDER_ICON) }
        val missing = names.map(::sfSymbolOf).filter { UIImage.systemImageNamed(it) == null }
        val alike = imported.groupBy(::sfSymbolOf).values.filter { it.size > 1 }

        // Check
        assertTrue(imported.size > 30, "The icons of the import were not found")
        assertEquals(Triple(emptyList(), emptyList(), emptyList()), Triple(generic, missing, alike))
    }
}
