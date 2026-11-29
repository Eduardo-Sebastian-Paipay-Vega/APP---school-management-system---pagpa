package com.pagpa.escolar.data

import com.pagpa.escolar.data.attendance.AttendanceConflictResolver
import com.pagpa.escolar.data.attendance.AttendanceSnapshot
import com.pagpa.escolar.data.attendance.ConflictDecision
import com.pagpa.escolar.data.attendance.DiaAsistencia
import com.pagpa.escolar.data.attendance.EstadoAlumno
import com.pagpa.escolar.data.attendance.EstadoAsistencia
import com.pagpa.escolar.data.attendance.OrigenAsistencia
import com.pagpa.escolar.data.attendance.StudentStatusRules
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.reports.CsvWriter
import com.pagpa.escolar.data.reports.ReportSheet
import com.pagpa.escolar.data.reports.XlsxWriter
import com.pagpa.escolar.data.sync.gradoSeccionTexto
import java.io.ByteArrayInputStream
import java.time.ZoneId
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFirstRulesTest {
    private fun snap(estado: String, origen: String, justificada: Boolean = false, hora: String? = null, at: String? = null) =
        AttendanceSnapshot(estado, origen, justificada, hora, at)

    @Test
    fun `justificacion en la nube posterior gana con conflicto`() {
        val d = AttendanceConflictResolver.resolve(
            snap(EstadoAsistencia.TARDANZA_INJUSTIFICADA, OrigenAsistencia.KIOSCO_PORTERIA, hora = "08:10:00"),
            "2026-11-28T08:10:00Z",
            snap(EstadoAsistencia.TARDANZA_JUSTIFICADA, OrigenAsistencia.KIOSCO_PORTERIA, justificada = true, at = "2026-11-28T09:00:00Z"),
        )
        assertEquals(ConflictDecision.TakeServer(true, AttendanceConflictResolver.REASON_SERVER_OVERRIDE), d)
    }

    @Test
    fun `en porteria vale el primer ingreso del dia`() {
        val local = snap(EstadoAsistencia.TARDANZA_INJUSTIFICADA, OrigenAsistencia.KIOSCO_PORTERIA, hora = "08:20:00")
        val servidorAntes = snap(EstadoAsistencia.PRESENTE, OrigenAsistencia.KIOSCO_PORTERIA, hora = "07:50:00")
        val servidorDespues = snap(EstadoAsistencia.TARDANZA_INJUSTIFICADA, OrigenAsistencia.KIOSCO_PORTERIA, hora = "08:30:00")
        assertEquals(ConflictDecision.TakeServer(false), AttendanceConflictResolver.resolve(local, "2026-11-28T08:20:00Z", servidorAntes))
        assertEquals(ConflictDecision.KeepLocal, AttendanceConflictResolver.resolve(local, "2026-11-28T08:20:00Z", servidorDespues))
    }

    @Test
    fun `estado del alumno`() {
        val t = { f: String -> DiaAsistencia(f, EstadoAsistencia.TARDANZA_INJUSTIFICADA, false) }
        assertEquals(EstadoAlumno.TARDANZA_REITERADA,
            StudentStatusRules.compute("ACTIVO", EstadoAlumno.ACTIVO, listOf(t("2026-11-03"), t("2026-11-10"), t("2026-11-28")), "2026-11-28"))
        // Las tardanzas de otro mes no cuentan.
        assertEquals(EstadoAlumno.ACTIVO,
            StudentStatusRules.compute("ACTIVO", EstadoAlumno.ACTIVO, listOf(t("2026-10-03"), t("2026-10-10"), t("2026-11-28")), "2026-11-28"))
        assertEquals(EstadoAlumno.FALTA_INJUSTIFICADA, StudentStatusRules.compute("ACTIVO", EstadoAlumno.ACTIVO,
            listOf(DiaAsistencia("2026-11-28", EstadoAsistencia.FALTA_INJUSTIFICADA, false)), "2026-11-28"))
        assertEquals(EstadoAlumno.SUSPENDIDO, StudentStatusRules.compute("ACTIVO", EstadoAlumno.SUSPENDIDO, emptyList(), "2026-11-28"))
        assertEquals(EstadoAlumno.TRASLADADO, StudentStatusRules.compute("RETIRADO", EstadoAlumno.ACTIVO, emptyList(), "2026-11-28"))
    }

    @Test
    fun `csv seguro ante formulas y separadores`() {
        assertEquals("'=HYPERLINK(1)", CsvWriter.cell("=HYPERLINK(1)"))
        assertEquals("\"Quispe; Ana\"", CsvWriter.cell("Quispe; Ana"))
        val out = ByteArrayOutputStream()
        CsvWriter.write(ReportSheet("R", listOf("UNSCH"), listOf("DNI"), listOf(listOf("01234567"))), out)
        val text = out.toString(Charsets.UTF_8.name())
        assertTrue(text.startsWith("﻿sep=;\r\n"))
        assertTrue(text.contains("01234567"))
    }

    @Test
    fun `xlsx contiene las partes minimas y conserva ceros a la izquierda`() {
        val out = ByteArrayOutputStream()
        XlsxWriter.write(ReportSheet("Asistencia 3.° A", listOf("UNSCH", "PAGPA", "Reporte", "Fecha"), listOf("DNI", "Nombre"),
            listOf(listOf("01234567", "Ana & <Luis>"))), out)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entries[it.name] = zip.readBytes().toString(Charsets.UTF_8) }
        }
        assertTrue(entries.keys.containsAll(listOf("[Content_Types].xml", "xl/workbook.xml", "xl/worksheets/sheet1.xml", "xl/styles.xml")))
        val sheet = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("01234567"))
        assertTrue(sheet.contains("Ana &amp; &lt;Luis&gt;"))
        assertEquals("AA", XlsxWriter.column(27))
    }

    @Test
    fun `fecha local de marcas UTC en Lima`() {
        val clock = LocalClock(zone = { ZoneId.of("America/Lima") })
        assertEquals("2026-11-28", clock.localDate("2026-11-29T04:10:00.000Z"))
        assertEquals("2026-11-28", clock.localDate("2026-11-29 04:10:00"))
        assertEquals("2026-11-29", clock.localDate("2026-11-29 05:00:00"))
    }

    @Test
    fun `grado y seccion como el kiosco web`() {
        assertEquals("3.° Primaria \"A\"", gradoSeccionTexto("PRIMARIA", 3, "A"))
        assertEquals("Inicial 4 años", gradoSeccionTexto("INICIAL", 4, null))
    }
}
