package com.pagpa.escolar.data.reports

import com.pagpa.escolar.data.attendance.EstadoAlumno
import com.pagpa.escolar.data.attendance.EstadoAsistencia
import com.pagpa.escolar.data.audit.AuditAction
import com.pagpa.escolar.data.audit.AuditLogger
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.local.operator
import com.pagpa.escolar.data.sync.gradoSeccionTexto
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/** Los 3 reportes oficiales de la app (§6.2). */
enum class ReportType(val slug: String, val titulo: String) {
    GATE_FLOW("flujo_puerta", "Reporte Diario de Flujo de Puerta"),
    ATTENDANCE("asistencia", "Asistencia por Grado/Sección y Estado del Alumno"),
    AUDIT("auditoria", "Logs de Auditoría"),
}

enum class ReportFormat(val extension: String, val mime: String) {
    XLSX("xlsx", XlsxWriter.MIME),
    CSV("csv", CsvWriter.MIME),
}

data class ReportFilters(
    val fecha: String,
    /** Solo para [ReportType.ATTENDANCE]. */
    val seccionId: String? = null,
)

/** Archivo generado, listo para guardar o compartir. */
data class GeneratedReport(
    val file: File,
    val filename: String,
    val mimeType: String,
    val shareTitle: String,
    val rows: Int,
)

/**
 * Genera los reportes en el teléfono a partir de la base local (funciona sin red) con las 4 filas de encabezado
 * institucional obligatorias, y audita `EXPORT_REPORT` (§6.2 "Regla de Auditoría").
 */
class ReportRepository(
    private val db: PagpaDatabase,
    private val audit: AuditLogger,
    private val session: SessionManager,
    private val clock: LocalClock,
    private val outputDir: () -> File,
) {
    suspend fun generate(type: ReportType, format: ReportFormat, filters: ReportFilters): Result<GeneratedReport> {
        val op = session.operator() ?: return Result.failure(IllegalStateException("Inicia sesión."))
        val user = session.currentUser ?: return Result.failure(IllegalStateException("Inicia sesión."))
        val built = when (type) {
            ReportType.GATE_FLOW -> gateRows(op.tenantId, filters.fecha)
            ReportType.ATTENDANCE -> attendanceRows(op.tenantId, filters)
                ?: return Result.failure(IllegalArgumentException("Elige una sección."))
            ReportType.AUDIT -> auditRows(op.tenantId, filters.fecha)
        }
        val generadoPor = "${user.fullName} (${op.role ?: user.roles.firstOrNull().orEmpty()})"
        val sheet = ReportSheet(
            name = type.titulo,
            header = institutionalHeader(type, user.codigoModular, built.filtros, generadoPor, built.rows.size),
            columns = built.columns,
            rows = built.rows,
        )
        val stamp = clock.compactStamp()
        val fechaSlug = filters.fecha.replace("-", "")
        val filename = when (type) {
            ReportType.GATE_FLOW -> "flujo_puerta_${fechaSlug}_$stamp.${format.extension}"
            ReportType.ATTENDANCE -> "asistencia_${built.slug}_${fechaSlug}_$stamp.${format.extension}"
            ReportType.AUDIT -> "auditoria_${fechaSlug}_$stamp.${format.extension}"
        }
        val dir = outputDir().apply { mkdirs() }
        // Los reportes de más de un día en la caché privada se borran: no se acumulan datos personales.
        dir.listFiles()?.filter { it.isFile && System.currentTimeMillis() - it.lastModified() > CACHE_TTL_MS }?.forEach { it.delete() }
        val file = File(dir, filename)
        file.outputStream().use { out ->
            when (format) {
                ReportFormat.XLSX -> XlsxWriter.write(sheet, out)
                ReportFormat.CSV -> CsvWriter.write(sheet, out)
            }
        }
        audit.log(op, "reports", AuditAction.EXPORT_REPORT, null, filename, nuevo = buildJsonObject {
            put("tipo_reporte", type.slug); put("formato", format.extension); put("filtros", built.filtros)
            put("cantidad_filas", built.rows.size)
        })
        return Result.success(GeneratedReport(file, filename, format.mime, "Reporte PAGPA UNSCH — ${type.titulo}", built.rows.size))
    }

    /** Filas 1–4 obligatorias (§6.2). */
    fun institutionalHeader(type: ReportType, codigoModular: String?, filtros: String, generadoPor: String, total: Int) = listOf(
        "PLANTELES DE APLICACIÓN \"GUAMÁN POMA DE AYALA\" — UNSCH",
        "Código Modular: ${codigoModular?.ifBlank { null } ?: "—"} | Reporte: ${type.titulo}",
        "Filtros aplicados: $filtros | Generado por: $generadoPor",
        "Fecha de exportación: ${clock.localStamp()} | Total registros: $total",
    )

    private class Built(val columns: List<String>, val rows: List<List<String?>>, val filtros: String, val slug: String = "")

    private suspend fun gateRows(tenantId: String, fecha: String): Built {
        val events = db.gate().eventsNow(tenantId, fecha)
        val visitors = db.gate().visitorsForEvents(events.map { it.localUuid }).associateBy { it.flujoPuertaLocalUuid }
        val columns = listOf(
            "Fecha", "Hora", "Puerta", "Tipo Evento (INGRESO/SALIDA)", "Estamento (EST/ADM/PRA/EXTERNO)", "Documento (Últimos 4)",
            "Apellidos y Nombres", "Grado/Sección o Cargo", "Método (QR/DNI_RENIEC/DNI_OFFLINE)", "Motivo Visita (si Externo)",
            "Operador", "Estado Sync",
        )
        val rows = events.map { e ->
            val v = visitors[e.localUuid]
            val externo = e.tipoPersona == "EXTERNO"
            listOf(
                e.fecha, e.horaRegistro, e.puerta, e.tipoEvento, e.tipoPersona, e.documentoUltimos4 ?: v?.dniUltimos4,
                e.titular ?: "(sin identificar)", if (externo) v?.areaDestino else e.detalle,
                e.metodoVerificacion, if (externo) v?.motivoVisita ?: e.detalle else null,
                e.operadorId, e.syncStatus,
            )
        }
        return Built(columns, rows, "Fecha: $fecha | Puerta: todas")
    }

    private suspend fun attendanceRows(tenantId: String, filters: ReportFilters): Built? {
        val seccionId = filters.seccionId ?: return null
        val section = db.catalog().section(seccionId) ?: return null
        val students = db.catalog().studentsNow(tenantId, seccionId)
        val byMatricula = db.attendance().forDateNow(tenantId, filters.fecha).associateBy { it.matriculaId }
        val columns = listOf(
            "Código SIAGIE", "Apellidos y Nombres", "Nivel", "Grado", "Sección", "Fecha", "Hora Registro", "Estado Asistencia",
            "Origen", "Justificada (SI/NO)", "Estado Actual del Alumno", "Observación",
        )
        val rows = students.map { s ->
            val a = byMatricula[s.matriculaId]
            listOf(
                s.codigoSiagie, s.nombreCompleto, s.nivel, s.grado.toString(), s.seccion, filters.fecha, a?.horaRegistro,
                a?.estado?.let(EstadoAsistencia::etiqueta) ?: "Sin registro", a?.origen, if (a?.justificada == true) "SI" else "NO",
                EstadoAlumno.etiqueta(s.estadoAsistencia), a?.observacion,
            )
        }
        val slug = "${section.nivel.lowercase()}_${section.grado}${section.seccion}"
        return Built(columns, rows, "Fecha: ${filters.fecha} | ${gradoSeccionTexto(section.nivel, section.grado, section.seccion)}", slug)
    }

    private suspend fun auditRows(tenantId: String, fecha: String): Built {
        val logs = db.audit().range(tenantId, fecha, fecha)
        val columns = listOf(
            "ID", "Fecha/Hora UTC", "Módulo", "Acción", "Tabla", "ID Registro", "Usuario ID", "IP/Dispositivo",
            "Valor Anterior", "Valor Nuevo", "Hash SHA-256",
        )
        val rows = logs.map { l ->
            listOf(
                l.localUuid, l.capturedAt, l.modulo, l.accion, l.tablaAfectada, l.registroId, l.usuarioId, l.deviceId,
                l.payloadAnterior, l.payloadNuevo,
                // El hash encadenado lo asigna `sms-audit` al sincronizar; en el teléfono se muestra el estado.
                if (l.syncStatus == "synced") "Encadenado en servidor" else "Pendiente (${l.syncStatus})",
            )
        }
        return Built(columns, rows, "Fecha: $fecha | Origen: este dispositivo")
    }

    private companion object {
        const val CACHE_TTL_MS = 24L * 60 * 60 * 1000
    }
}
