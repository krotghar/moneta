package app.moneta.imports.statement.xml

import kotlin.test.Test
import kotlin.test.assertEquals

private const val SHEET_WITH_GAPS = """
<Workbook xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
 <Worksheet ss:Name="First"><Table>
  <Row ss:Index="3">
   <Cell ss:Index="2"><Data ss:Type="String">b</Data></Cell>
   <Cell><Data ss:Type="String">c</Data></Cell>
   <Cell ss:MergeAcross="2"><Data ss:Type="String">d</Data></Cell>
   <Cell><Data ss:Type="String">e</Data></Cell>
  </Row>
  <Row><Cell><Data ss:Type="String">next</Data></Cell></Row>
  <Row ss:Index="9"><Cell ss:Index="1"/><Cell><Data ss:Type="String">after empty</Data></Cell></Row>
 </Table></Worksheet>
 <Worksheet ss:Name="Second"><Table/></Worksheet>
</Workbook>
"""

private const val SHEET_WITH_MARKUP = """
<?xml version="1.0"?>
<!DOCTYPE note>
<!-- <Cell><Data>hidden</Data></Cell> -->
<Workbook xmlns:ss='urn:schemas-microsoft-com:office:spreadsheet'>
 <Worksheet ss:Name='Quoted'><Table>
  <Row>
   <Cell><Data ss:Type="String"> A &amp; B &lt;C&gt; &quot;D&quot; &apos;E&apos; &#65;&#x42; </Data></Cell>
   <Cell><Data ss:Type="String"><![CDATA[x < y & z]]></Data></Cell>
   <Cell><Data ss:Type="String">   </Data></Cell>
  </Row>
 </Table></Worksheet>
</Workbook>
"""

private const val SHEET_WITH_COMMENT = """
<Workbook xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
 <Worksheet ss:Name="Notes"><Table>
  <Row>
   <Cell><Data ss:Type="String">value</Data>
    <Comment ss:Author="x"><Data>note text</Data></Comment>
   </Cell>
   <Cell><Data ss:Type="String">next</Data></Cell>
  </Row>
 </Table></Worksheet>
</Workbook>
"""

class SpreadsheetXmlTest {

    @Test
    fun `WHEN rows and cells have gaps and merges EXPECT indexes from attributes`() {
        // Prepare
        val expected = listOf(
            "First" to listOf(
                3 to mapOf(2 to "b", 3 to "c", 4 to "d", 7 to "e"),
                4 to mapOf(1 to "next"),
                9 to mapOf(2 to "after empty"),
            ),
            "Second" to emptyList(),
        )

        // Do
        val actual = SpreadsheetXml.parse(SHEET_WITH_GAPS).map { sheet ->
            sheet.name to sheet.rows.map { it.index to it.cells }
        }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text has entities CDATA and comments EXPECT decoded text and no hidden cells`() {
        // Prepare
        val expected = listOf(mapOf(1 to "A & B <C> \"D\" 'E' AB", 2 to "x < y & z"))

        // Do
        val actual = SpreadsheetXml.parse(SHEET_WITH_MARKUP).single().rows.map { it.cells }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN worksheet names use single quotes EXPECT the name`() {
        // Prepare
        val expected = listOf("Quoted")

        // Do
        val actual = SpreadsheetXml.parse(SHEET_WITH_MARKUP).map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN text is not XML EXPECT no sheets`() {
        // Prepare
        val expected = emptyList<String>()

        // Do
        val actual = SpreadsheetXml.parse("Date;Amount\n05.11.2026;100").map { it.name }

        // Check
        assertEquals(expected, actual)
    }

    @Test
    fun `WHEN cell has a comment EXPECT comment text outside the cell value`() {
        // Prepare
        val expected = listOf(mapOf(1 to "value", 2 to "next"))

        // Do
        val actual = SpreadsheetXml.parse(SHEET_WITH_COMMENT).single().rows.map { it.cells }

        // Check
        assertEquals(expected, actual)
    }
}
