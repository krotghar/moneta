package app.moneta.core.designsystem.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.moneta.core.designsystem.theme.MonetaTheme
import app.moneta.testing.SwingThreadRule
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(InternalComposeUiApi::class)
class TextInputFieldTest {
    @get:Rule
    val swing = SwingThreadRule()

    @Test
    fun `WHEN the value answers later than the letters are typed EXPECT them in order and a new value shown`() {
        // Prepare
        var value by mutableStateOf("")
        val scene = ImageComposeScene(width = 360, height = 100, density = Density(1f)) {
            MonetaTheme(darkTheme = false) { TextInputField("notes", value, {}, placeholder = "Комментарий", keepsTyped = true) }
        }
        var time = 0L
        fun frames() = repeat(3) { time += 16_000_000L; scene.render(time) }
        fun field(): SemanticsNode {
            fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
            return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }.first { it.config.getOrNull(SemanticsActions.SetText) != null }
        }
        fun shown() = field().config[SemanticsProperties.EditableText].text
        fun type(letter: String) {
            field().config[SemanticsActions.InsertTextAtCursor].action?.invoke(AnnotatedString(letter))
            frames()
        }
        val expected = listOf("кот", "кот", "кофе")

        // Do
        val actual = scene.use {
            frames()
            field().config[SemanticsActions.RequestFocus].action?.invoke()
            frames()
            "кот".forEach { type(it.toString()) }
            val typed = shown()
            value = "к"
            frames()
            val answeredLate = shown()
            value = "кофе"
            frames()
            listOf(typed, answeredLate, shown())
        }

        // Check
        assertEquals(expected, actual)
    }
}
