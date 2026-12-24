package app.moneta.connector

import app.moneta.connector.tool.REQUEST_ID
import kotlin.test.Test
import kotlin.test.assertEquals

class ConnectorToolsTest {
    @Test
    fun `WHEN the tools are collected EXPECT unique names`() {
        // Prepare
        val expected = connectorTools.map { it.definition.name }.distinct()

        // Do
        val actual = connectorTools.map { it.definition.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the tools are collected EXPECT every one annotated according to what it does`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        val actual = connectorTools.filterNot { tool ->
            val annotations = tool.definition.annotations ?: return@filterNot false
            annotations.openWorldHint == false && annotations.readOnlyHint == !tool.writes &&
                (!tool.writes || annotations.destructiveHint != null && REQUEST_ID in tool.definition.inputSchema.required.orEmpty())
        }.map { it.definition.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the assistant asks only about destructive tools EXPECT every writing tool marked and nothing else changed`() {
        // Prepare
        val gemini = principal().copy(confirmWrites = true)
        val expected = connectorTools.map { tool ->
            val annotations = tool.definition.annotations!!
            tool.definition.copy(annotations = if (tool.writes) annotations.copy(destructiveHint = true) else annotations)
        }

        // Do
        val actual = connectorTools.map { it.definitionFor(gemini) }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN the assistant asks about every write itself EXPECT the tools as they are`() {
        // Prepare
        val expected = connectorTools.map { it.definition }

        // Do
        val actual = connectorTools.map { it.definitionFor(principal()) }

        // Check
        assertEquals(expected, actual)
    }
}
