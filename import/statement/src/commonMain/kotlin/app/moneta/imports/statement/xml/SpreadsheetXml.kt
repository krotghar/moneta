package app.moneta.imports.statement.xml

internal class SheetRow(val index: Int, val cells: Map<Int, String>)

internal class Sheet(val name: String, val rows: List<SheetRow>)

/**
 * Tolerant reader of SpreadsheetML (the XML flavour of `.xls`). Only worksheets, rows, cells and cell text are read;
 * every other tag is ignored. Row and column numbers are 1-based and follow `ss:Index` / `ss:MergeAcross`.
 */
internal object SpreadsheetXml {

    fun parse(text: String): List<Sheet> {
        val reader = Reader()
        var pos = 0
        while (pos < text.length) {
            if (text[pos] != '<') {
                val end = text.indexOf('<', pos).let { if (it < 0) text.length else it }
                reader.text(decode(text.substring(pos, end)))
                pos = end
                continue
            }
            pos = when {
                text.startsWith("<?", pos) -> skipPast(text, "?>", pos)
                text.startsWith("<!--", pos) -> skipPast(text, "-->", pos)
                text.startsWith("<![CDATA[", pos) -> {
                    val end = text.indexOf("]]>", pos)
                    if (end < 0) {
                        text.length
                    } else {
                        reader.text(text.substring(pos + CDATA_OPEN.length, end))
                        end + CDATA_CLOSE.length
                    }
                }
                text.startsWith("<!", pos) -> skipPast(text, ">", pos)
                text.startsWith("</", pos) -> {
                    val end = text.indexOf('>', pos)
                    if (end < 0) {
                        text.length
                    } else {
                        reader.end(localName(text.substring(pos + 2, end).trim()))
                        end + 1
                    }
                }
                else -> readStartTag(text, pos, reader)
            }
        }
        return reader.sheets
    }

    private fun skipPast(text: String, marker: String, from: Int): Int {
        val end = text.indexOf(marker, from)
        return if (end < 0) text.length else end + marker.length
    }

    private fun readStartTag(text: String, start: Int, reader: Reader): Int {
        var pos = start + 1
        val nameStart = pos
        while (pos < text.length && !text[pos].isWhitespace() && text[pos] != '/' && text[pos] != '>') pos++
        val name = localName(text.substring(nameStart, pos))
        val attributes = mutableMapOf<String, String>()
        var selfClosing = false
        while (pos < text.length) {
            val c = text[pos]
            when {
                c.isWhitespace() -> pos++
                c == '>' -> {
                    pos++
                    break
                }
                c == '/' -> {
                    selfClosing = true
                    pos++
                }
                else -> {
                    val attrStart = pos
                    while (pos < text.length && !text[pos].isWhitespace() && text[pos] != '=' &&
                        text[pos] != '>' && text[pos] != '/'
                    ) {
                        pos++
                    }
                    val attrName = localName(text.substring(attrStart, pos))
                    while (pos < text.length && text[pos].isWhitespace()) pos++
                    if (pos < text.length && text[pos] == '=') {
                        pos++
                        while (pos < text.length && text[pos].isWhitespace()) pos++
                        if (pos < text.length && (text[pos] == '"' || text[pos] == '\'')) {
                            val quote = text[pos]
                            val valueEnd = text.indexOf(quote, pos + 1).let { if (it < 0) text.length else it }
                            attributes[attrName] = decode(text.substring(pos + 1, valueEnd))
                            pos = minOf(valueEnd + 1, text.length)
                        }
                    }
                    if (attrName.isEmpty()) pos++
                }
            }
        }
        reader.start(name, attributes)
        if (selfClosing) reader.end(name)
        return pos
    }

    private fun localName(name: String): String = name.substringAfterLast(':')

    private fun decode(text: String): String {
        if ('&' !in text) return text
        val out = StringBuilder()
        var pos = 0
        while (pos < text.length) {
            val c = text[pos]
            if (c != '&') {
                out.append(c)
                pos++
                continue
            }
            val semicolon = text.indexOf(';', pos)
            val decoded = if (semicolon < 0) null else entity(text.substring(pos + 1, semicolon))
            if (decoded == null) {
                out.append(c)
                pos++
            } else {
                out.append(decoded)
                pos = semicolon + 1
            }
        }
        return out.toString()
    }

    private fun entity(name: String): String? = when {
        name == "lt" -> "<"
        name == "gt" -> ">"
        name == "amp" -> "&"
        name == "quot" -> "\""
        name == "apos" -> "'"
        name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(HEX_RADIX)?.let(::codePoint)
        name.startsWith("#") -> name.drop(1).toIntOrNull()?.let(::codePoint)
        else -> null
    }

    private fun codePoint(value: Int): String? = when {
        value < 0 || value > MAX_CODE_POINT -> null
        value < SUPPLEMENTARY_START -> value.toChar().toString()
        else -> {
            val shifted = value - SUPPLEMENTARY_START
            charArrayOf(
                (HIGH_SURROGATE_START + (shifted shr SURROGATE_SHIFT)).toChar(),
                (LOW_SURROGATE_START + (shifted and SURROGATE_MASK)).toChar(),
            ).concatToString()
        }
    }

    private class Reader {
        val sheets = mutableListOf<Sheet>()

        private var sheetName: String? = null
        private var sheetRows = mutableListOf<SheetRow>()
        private var previousRowIndex = 0

        private var rowIndex: Int? = null
        private var rowCells = mutableMapOf<Int, String>()
        private var nextColumn = 1

        private var cellColumn: Int? = null
        private val cellText = StringBuilder()
        private var inData = false
        private var inComment = false

        fun start(name: String, attributes: Map<String, String>) {
            when (name) {
                "Worksheet" -> {
                    sheetName = attributes["Name"].orEmpty()
                    sheetRows = mutableListOf()
                    previousRowIndex = 0
                }
                "Row" -> if (sheetName != null) {
                    rowIndex = attributes["Index"]?.toIntOrNull() ?: (previousRowIndex + 1)
                    previousRowIndex = rowIndex ?: previousRowIndex
                    rowCells = mutableMapOf()
                    nextColumn = 1
                }
                "Cell" -> if (rowIndex != null) {
                    val column = attributes["Index"]?.toIntOrNull() ?: nextColumn
                    nextColumn = column + (attributes["MergeAcross"]?.toIntOrNull() ?: 0) + 1
                    cellColumn = column
                    cellText.clear()
                }
                "Comment" -> inComment = true
                "Data" -> inData = cellColumn != null
            }
        }

        fun end(name: String) {
            when (name) {
                "Comment" -> inComment = false
                "Data" -> inData = false
                "Cell" -> {
                    val column = cellColumn
                    val text = cellText.toString().trim()
                    if (column != null && text.isNotEmpty()) rowCells[column] = text
                    cellColumn = null
                }
                "Row" -> {
                    val index = rowIndex
                    if (index != null && rowCells.isNotEmpty()) sheetRows.add(SheetRow(index, rowCells))
                    rowIndex = null
                    cellColumn = null
                }
                "Worksheet" -> {
                    sheetName?.let { sheets.add(Sheet(it, sheetRows)) }
                    sheetName = null
                }
            }
        }

        fun text(value: String) {
            if (inData && !inComment) cellText.append(value)
        }
    }

    private const val CDATA_OPEN = "<![CDATA["
    private const val CDATA_CLOSE = "]]>"
    private const val HEX_RADIX = 16
    private const val MAX_CODE_POINT = 0x10FFFF
    private const val SUPPLEMENTARY_START = 0x10000
    private const val HIGH_SURROGATE_START = 0xD800
    private const val LOW_SURROGATE_START = 0xDC00
    private const val SURROGATE_SHIFT = 10
    private const val SURROGATE_MASK = 0x3FF
}
