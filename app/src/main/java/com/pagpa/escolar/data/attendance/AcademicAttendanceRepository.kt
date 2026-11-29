package com.pagpa.escolar.data.attendance

import com.pagpa.escolar.data.audit.AuditAction
import com.pagpa.escolar.data.audit.AuditLogger
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.local.AsistenciaAlumno
import com.pagpa.escolar.data.local.CachedSection
import com.pagpa.escolar.data.local.CachedStudent
import com.pagpa.escolar.data.local.EntityType
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.local.Operator
import com.pagpa.escolar.data.local.Outbox
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.local.SyncStatus
import com.pagpa.escolar.data.local.newLocalUuid
import com.pagpa.escolar.data.local.operator
import com.pagpa.escolar.data.sync.SyncEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate

/**
 * Recalcula `estado_asistencia` del alumno con [StudentStatusRules] y, si cambia, guarda el historial
 * (antes/después en `local_audit_logs`) y encola `STUDENT_STATUS`. Debe llamarse dentro de la transacción
 * que modificó la asistencia: así el cambio es atómico (contrato §2.3, checklist #6).
 */
class StudentStatusUpdater(
    private val db: PagpaDatabase,
    private val audit: AuditLogger,
    private val outbox: Outbox,
    private val clock: LocalClock,
) {
    suspend fun recompute(op: Operator, matriculaId: String, fecha: String, motivo: String? = null): String? {
        val student = db.catalog().student(matriculaId) ?: return null
        val inicio = LocalDate.parse(fecha).withDayOfMonth(1).toString()
        val mes = db.attendance().range(matriculaId, inicio, fecha)
            .filter { it.syncStatus != SyncStatus.ERROR }
            .map { DiaAsistencia(it.fecha, it.estado, it.justificada) }
        val nuevo = StudentStatusRules.compute(student.estadoMatricula, student.estadoAsistencia, mes, fecha)
        if (nuevo == student.estadoAsistencia) return nuevo
        apply(op, student, nuevo, motivo ?: "Recalculado por asistencia del $fecha", syncEnrollment = false)
        return nuevo
    }

    /** Cambio manual desde el expediente (motivo obligatorio). */
    suspend fun apply(op: Operator, student: CachedStudent, nuevo: String, motivo: String, syncEnrollment: Boolean, estadoMatricula: String? = null) {
        db.catalog().setEstadoAsistencia(student.matriculaId, nuevo, motivo)
        if (estadoMatricula != null) db.catalog().setEstadoMatricula(student.matriculaId, estadoMatricula)
        audit.log(
            op, "students", AuditAction.UPDATE_STUDENT_STATUS, "matriculas", student.matriculaId,
            anterior = buildJsonObject { put("estado_anterior", student.estadoAsistencia); put("estado_matricula", student.estadoMatricula) },
            nuevo = buildJsonObject { put("estado_nuevo", nuevo); put("motivo", motivo); estadoMatricula?.let { put("estado_matricula", it) } },
        )
        outbox.enqueue(op, EntityType.STUDENT_STATUS, student.matriculaId, buildJsonObject {
            put("matricula_id", student.matriculaId); put("estudiante_id", student.estudianteId)
            put("estado_anterior", student.estadoAsistencia); put("estado_nuevo", nuevo); put("motivo", motivo)
            estadoMatricula?.let { put("estado_matricula", it) }
            if (syncEnrollment) put("sync_enrollment", true)
            put("captured_at", clock.isoNow())
        })
    }
}

/** Resultado de marcar o editar una asistencia. */
sealed interface MarkResult {
    data class Saved(val estadoAlumno: String?) : MarkResult
    data class Invalid(val message: String) : MarkResult
}

/**
 * Flujo B — Asistencia académica (contrato §2.3) para AUXILIAR y docentes en su aula. Local-First: cada marca se
 * guarda en `asistencias_alumnos`, actualiza el estado del alumno y se encola en la misma transacción.
 * El servidor ya filtra el padrón de docentes por `carga_lectiva`/tutoría: la caché solo contiene lo permitido.
 */
class AcademicAttendanceRepository(
    private val db: PagpaDatabase,
    private val outbox: Outbox,
    private val audit: AuditLogger,
    private val status: StudentStatusUpdater,
    private val session: SessionManager,
    private val engine: SyncEngine,
    private val clock: LocalClock,
    private val onCaptured: () -> Unit = {},
) {
    fun sections(tenantId: String): Flow<List<CachedSection>> = db.catalog().sections(tenantId)
    fun students(tenantId: String, seccionId: String?): Flow<List<CachedStudent>> = db.catalog().students(tenantId, seccionId)
    fun attendance(tenantId: String, fecha: String): Flow<List<AsistenciaAlumno>> = db.attendance().forDate(tenantId, fecha)
    fun studentCount(tenantId: String): Flow<Int> = db.catalog().studentCount(tenantId)

    /** Descarga padrón y la asistencia del día de la sección (si hay red). */
    suspend fun refresh(seccionId: String?, fecha: String): Boolean {
        val op = session.operator() ?: return false
        if (session.accessToken == null) return false
        val catalog = engine.pullCatalog(op.tenantId)
        val day = seccionId?.let { engine.pullAttendance(op.tenantId, it, fecha) } ?: true
        return catalog && day
    }

    /**
     * Marca o edita la asistencia de un día. Justificar un registro que ya existe en el servidor usa
     * `PATCH /attendance/:id/justify` (exige observación de 5+ caracteres); el resto, `sync-batch` con `matriculaId`.
     */
    suspend fun mark(matriculaId: String, fecha: String, estado: String, observacion: String?, puedeJustificar: Boolean): MarkResult {
        if (estado !in EstadoAsistencia.TODOS) return MarkResult.Invalid("Estado de asistencia no válido.")
        val op = session.operator() ?: return MarkResult.Invalid("Inicia sesión.")
        val obs = observacion?.trim()?.ifBlank { null }
        val justifica = estado in EstadoAsistencia.JUSTIFICADOS
        if (justifica && !puedeJustificar) return MarkResult.Invalid("Tu rol no puede justificar asistencias.")
        if (justifica && (obs == null || obs.length < 5)) return MarkResult.Invalid("Para justificar, escribe el motivo (mínimo 5 caracteres).")
        if (fecha > clock.today()) return MarkResult.Invalid("No se puede registrar asistencia de una fecha futura.")

        var estadoAlumno: String? = null
        outbox.transaction {
            val existing = db.attendance().find(matriculaId, fecha)
            if (existing != null && existing.estado == estado && existing.observacion == obs) return@transaction
            val now = clock.isoNow()
            val edit = existing != null
            val origen = if (edit) OrigenAsistencia.REGULARIZACION_MANUAL else OrigenAsistencia.AULA_DOCENTE
            val row = AsistenciaAlumno(
                localUuid = existing?.localUuid ?: newLocalUuid(), serverId = existing?.serverId, tenantId = op.tenantId,
                matriculaId = matriculaId, fecha = fecha, horaRegistro = existing?.horaRegistro ?: clock.hourNow().takeIf { fecha == clock.today() },
                estado = estado, origen = origen, justificada = justifica || (existing?.justificada == true && estado != EstadoAsistencia.FALTA_INJUSTIFICADA && estado != EstadoAsistencia.TARDANZA_INJUSTIFICADA),
                observacion = obs, updatedAt = now, capturedAt = now, syncedAt = null, syncStatus = SyncStatus.PENDING,
            )
            db.attendance().upsert(row)

            val viaJustify = existing?.serverId != null && (justifica || estado == EstadoAsistencia.PRESENTE) && puedeJustificar && obs != null && obs.length >= 5
            // Un envío anterior aún pendiente de este mismo registro se reemplaza por el nuevo (último valor gana).
            db.queue().pendingFor(row.localUuid, EntityType.ATTENDANCE)?.let {
                db.queue().mark(it.localUuid, SyncStatus.SYNCED, now, "SUPERSEDED", null)
            }
            db.queue().pendingFor(row.localUuid, EntityType.JUSTIFICATION)?.let {
                db.queue().mark(it.localUuid, SyncStatus.SYNCED, now, "SUPERSEDED", null)
            }
            if (viaJustify) {
                outbox.enqueue(op, EntityType.JUSTIFICATION, row.localUuid, buildJsonObject {
                    put("attendance_local_uuid", row.localUuid); put("server_id", existing!!.serverId); put("matricula_id", matriculaId)
                    put("fecha", fecha); put("estado", estado); put("observacion", obs)
                }, capturedAt = now)
            } else {
                outbox.enqueue(op, EntityType.ATTENDANCE, row.localUuid, buildJsonObject {
                    put("attendance_local_uuid", row.localUuid); put("matricula_id", matriculaId); put("fecha", fecha)
                    put("hora_registro", row.horaRegistro ?: "08:00:00"); put("estado", estado); put("origen", origen)
                    put("observacion", obs)
                }, capturedAt = now)
            }
            audit.log(
                op, "attendance", if (justifica) AuditAction.JUSTIFY_ATTENDANCE else AuditAction.ATTENDANCE_RECORD,
                "asistencias_alumnos", existing?.serverId ?: row.localUuid,
                anterior = existing?.let { buildJsonObject { put("estado", it.estado); put("observacion", it.observacion); put("justificada", it.justificada) } }
                    ?: JsonObject(emptyMap()),
                nuevo = buildJsonObject { put("estado", estado); put("observacion", obs); put("origen", origen); put("justificada", row.justificada) },
            )
            estadoAlumno = status.recompute(op, matriculaId, fecha)
        }
        onCaptured()
        return MarkResult.Saved(estadoAlumno)
    }

    /** Marca PRESENTE a quienes aún no tienen registro ese día (no toca registros existentes). */
    suspend fun markRestPresent(seccionId: String, fecha: String): Int {
        val op = session.operator() ?: return 0
        val students = db.catalog().studentsNow(op.tenantId, seccionId).filter { it.estadoMatricula == "REGULAR" || it.estadoMatricula == "EXTEMPORANEA" }
        var count = 0
        for (s in students) {
            if (db.attendance().find(s.matriculaId, fecha) == null) {
                if (mark(s.matriculaId, fecha, EstadoAsistencia.PRESENTE, null, puedeJustificar = false) is MarkResult.Saved) count++
            }
        }
        return count
    }
}
