package com.pagpa.escolar.data.reports

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Hoja de un reporte: 4 filas de encabezado institucional (§6.2) + columnas + filas. */
data class ReportSheet(
    val name: String,
    val header: List<String>,
    val columns: List<String>,
    val rows: List<List<String?>>,
)

/**
 * `.xlsx` mínimo y válido (Office Open XML / SpreadsheetML) escrito con `java.util.zip`, sin Apache POI.
 * Celdas como `inlineStr` (texto exacto, sin que Excel convierta DNI o códigos SIAGIE en números).
 * Estilos: 1 = encabezado institucional en negrita, 2 = fila de columnas en negrita con relleno.
 */
object XlsxWriter {
    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    fun write(sheet: ReportSheet, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            zip.entry("[Content_Types].xml", CONTENT_TYPES)
            zip.entry("_rels/.rels", ROOT_RELS)
            zip.entry("xl/workbook.xml", workbook(sheet.name))
            zip.entry("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            zip.entry("xl/styles.xml", STYLES)
            zip.entry("xl/worksheets/sheet1.xml", worksheet(sheet))
        }
    }

    private fun ZipOutputStream.entry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun worksheet(sheet: ReportSheet): String = buildString {
        val width = maxOf(sheet.columns.size, 1)
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        append("<cols>")
        for (i in 1..width) append("""<col min="$i" max="$i" width="22" customWidth="1"/>""")
        append("</cols><sheetData>")
        var r = 1
        sheet.header.forEach { line -> row(r++, listOf(line), style = 1) }
        sheet.columns.let { row(r++, it, style = 2) }
        sheet.rows.forEach { row(r++, it, style = 0) }
        append("</sheetData>")
        // El encabezado institucional ocupa todo el ancho de la tabla.
        if (width > 1 && sheet.header.isNotEmpty()) {
            append("""<mergeCells count="${sheet.header.size}">""")
            for (i in 1..sheet.header.size) append("""<mergeCell ref="A$i:${column(width)}$i"/>""")
            append("</mergeCells>")
        }
        append("</worksheet>")
    }

    private fun StringBuilder.row(index: Int, cells: List<String?>, style: Int) {
        append("""<row r="$index">""")
        cells.forEachIndexed { c, value ->
            val ref = "${column(c + 1)}$index"
            val s = if (style > 0) """ s="$style"""" else ""
            if (value == null) append("""<c r="$ref"$s/>""")
            else append("""<c r="$ref" t="inlineStr"$s><is><t xml:space="preserve">${escape(value)}</t></is></c>""")
        }
        append("</row>")
    }

    /** 1 → A, 27 → AA. */
    fun column(n: Int): String {
        var x = n
        val sb = StringBuilder()
        while (x > 0) {
            val m = (x - 1) % 26
            sb.insert(0, ('A' + m))
            x = (x - 1) / 26
        }
        return sb.toString()
    }

    /** Escapa XML y elimina caracteres de control que invalidan el archivo. */
    fun escape(value: String): String = buildString(value.length) {
        for (ch in value) when {
            ch == '&' -> append("&amp;")
            ch == '<' -> append("&lt;")
            ch == '>' -> append("&gt;")
            ch == '"' -> append("&quot;")
            ch == '\t' || ch == '\n' || ch == '\r' -> append(ch)
            ch < ' ' -> Unit
            else -> append(ch)
        }
    }

    /** Nombre de hoja válido para Excel: máx. 31 caracteres, sin `[]:*?/\`. */
    fun sheetName(name: String) = name.replace(Regex("""[\[\]:*?/\\]"""), " ").take(31).ifBlank { "Reporte" }

    private fun workbook(name: String) =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${escape(sheetName(name))}" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private const val CONTENT_TYPES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>"""

    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    private const val WORKBOOK_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""

    private const val STYLES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF3E9D8"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/></cellXfs></styleSheet>"""
}

/** CSV compatible con Excel en español: BOM UTF-8, `sep=;` y separador `;` (igual que `excel-template.ts`). */
object CsvWriter {
    const val MIME = "text/csv;charset=utf-8"

    fun write(sheet: ReportSheet, out: OutputStream) {
        val text = buildString {
            append('﻿')
            append("sep=;\r\n")
            sheet.header.forEach { append(cell(it)).append("\r\n") }
            append(sheet.columns.joinToString(";") { cell(it) }).append("\r\n")
            sheet.rows.forEach { row -> append(row.joinToString(";") { cell(it) }).append("\r\n") }
        }
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    /**
     * Comillas cuando hace falta, y prefijo `'` ante `= + - @` para que una celda no se ejecute como fórmula
     * (inyección CSV) al abrirla en Excel.
     */
    fun cell(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val safe = if (value.first() in "=+-@") "'$value" else value
        val needsQuotes = safe.any { it == ';' || it == '"' || it == '\n' || it == '\r' } || safe != safe.trim()
        return if (needsQuotes) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
