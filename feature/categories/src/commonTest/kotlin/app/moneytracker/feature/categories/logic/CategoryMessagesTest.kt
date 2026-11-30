package app.moneytracker.feature.categories.logic

import app.moneytracker.core.model.common.DomainException
import kotlin.test.Test
import kotlin.test.assertEquals

private val conflict = DomainException.Conflict("c")
private val invalid = DomainException.InvalidInput("i")

class CategoryMessagesTest {

    @Test
    fun `WHEN category with children gets a parent EXPECT top level only message`() {
        // Prepare
        val expected = "У категории есть подкатегории — она может быть только верхнего уровня"

        // Do
        val actual = CategoryMessages.saveCategory(conflict, hasParent = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN invalid category with parent saved EXPECT one level message`() {
        // Prepare
        val expected = "Подкатегории бывают только одного уровня"

        // Do
        val actual = CategoryMessages.saveCategory(invalid, hasParent = true)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN category delete conflicts EXPECT archive hint`() {
        // Prepare
        val expected = "Категорию нельзя удалить: в ней есть операции или подкатегории. Её можно отправить в архив."

        // Do
        val actual = CategoryMessages.deleteCategory(conflict)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag delete conflicts EXPECT hide hint`() {
        // Prepare
        val expected = "Метку нельзя удалить: она стоит на операциях. Её можно скрыть."

        // Do
        val actual = CategoryMessages.deleteTag(conflict)

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN tag saved with blank name EXPECT enter name message`() {
        // Prepare
        val expected = "Введите название"

        // Do
        val actual = CategoryMessages.saveTag(invalid)

        // Check
        assertEquals(expected, actual)
    }
}
