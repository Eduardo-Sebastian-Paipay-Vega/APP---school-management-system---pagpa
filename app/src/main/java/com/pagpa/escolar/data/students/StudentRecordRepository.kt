package com.pagpa.escolar.data.students

import com.pagpa.escolar.data.attendance.EstadoAlumno
import com.pagpa.escolar.data.attendance.StudentStatusUpdater
import com.pagpa.escolar.data.audit.AuditAction
import com.pagpa.escolar.data.audit.AuditLogger
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.local.AsistenciaAlumno
import com.pagpa.escolar.data.local.CachedGrade
import com.pagpa.escolar.data.local.CachedStudent
import com.pagpa.escolar.data.local.EntityType
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.local.ObservacionEstudiante
import com.pagpa.escolar.data.local.Outbox
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.local.SyncStatus
import com.pagpa.escolar.data.local.newLocalUuid
import com.pagpa.escolar.data.local.operator
import com.pagpa.escolar.data.network.ApiResult
import com.pagpa.escolar.data.network.apiCall
import com.pagpa.escolar.data.remote.AttendanceRecordsApi
import com.pagpa.escolar.data.remote.GradesApi
import com.pagpa.escolar.data.remote.ObservationsApi
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object CategoriaObservacion {
    val TODAS = listOf("CONDUCTA", "ASISTENCIA", "ACADEMICO", "SALUD", "CITACION", "OTRO")
    fun etiqueta(c: String) = when (c) {
        "CONDUCTA" -> "Conducta"; "ASISTENCIA" -> "Asistencia"; "ACADEMICO" -> "Académico"
        "SALUD" -> "Salud"; "CITACION" -> "Citación"; else -> "Otro"
    }
}

object SeveridadObservacion {
    val TODAS = listOf("INFORMATIVO", "LEVE", "MODERADO", "GRAVE")
    fun etiqueta(s: String) = s.lowercase().replaceFirstChar { it.uppercase() }
}

/** Conversión dual CNEB (`grades.ts`): ≥18 AD, ≥14 A, ≥11 B, <11 C. */
object Cneb {
    fun literal(vigesimal: Double): String = when {
        vigesimal >= 18 -> "AD"
        vigesimal >= 14 -> "A"
        vigesimal >= 11 -> "B"
        else -> "C"
    }
}

sealed interface RefreshResult {
    data object Done : RefreshResult
    data object Offline : RefreshResult
    data class Failed(val message: String) : RefreshResult
}

/**
 * Expediente del alumno (contrato §5): datos y estado, calificaciones cacheadas y observaciones Local-First.
 * Familia y alumno solo ven notas `publicada = 1` y observaciones `visible_apoderado = 1` (filtro local además
 * del filtro del servidor).
 */
class StudentRecordRepository(
    private val db: PagpaDatabase,
    private val outbox: Outbox,
    private val audit: AuditLogger,
    private val status: StudentStatusUpdater,
    private val session: SessionManager,
    private val gradesApi: GradesApi,
    private val observationsApi: ObservationsApi,
    private val recordsApi: AttendanceRecordsApi,
    private val clock: LocalClock,
    private val onCaptured: () -> Unit = {},
) {
    fun student(matriculaId: String): Flow<CachedStudent?> = db.catalog().observeStudent(matriculaId)
    fun attendance(matriculaId: String): Flow<List<AsistenciaAlumno>> = db.attendance().recent(matriculaId, 60)
    fun grades(matriculaId: String, soloPublicadas: Boolean): Flow<List<CachedGrade>> = db.grades().grades(matriculaId, soloPublicadas)
    fun observations(estudianteId: String, soloVisibles: Boolean): Flow<List<ObservacionEstudiante>> =
        db.observations().timeline(estudianteId, soloVisibles)

    /**
     * Descarga las notas de la sección del alumno: evaluaciones → pares (curso, periodo) → `GET /grades/sheet`.
     * El servidor ya devuelve solo lo que el rol puede ver (docente: su carga; familia: publicadas).
     */
    suspend fun refreshGrades(student: CachedStudent): RefreshResult {
        if (session.accessToken == null) return RefreshResult.Offline
        val evaluations = when (val r = apiCall { gradesApi.evaluations(student.seccionId) }) {
            is ApiResult.Ok -> r.value
            is ApiResult.Fail -> return RefreshResult.Failed(r.failure.userMessage)
        }
        val courses = (apiCall { gradesApi.courses(student.seccionId) } as? ApiResult.Ok)?.value.orEmpty().associate { it.id to it.nombre }
        val periods = student.anioLectivoId?.let { anio ->
            (apiCall { gradesApi.periods(anio) } as? ApiResult.Ok)?.value.orEmpty()
                .associate { it.id to listOfNotNull(it.tipo?.lowercase()?.replaceFirstChar { c -> c.uppercase() }, it.numero.takeIf { n -> n > 0 }?.toString()).joinToString(" ") }
        }.orEmpty()
        val pairs = evaluations.map { it.cursoId to it.periodoId }.distinct()
        val rows = mutableListOf<CachedGrade>()
        for ((curso, periodo) in pairs) {
            val sheet = (apiCall { gradesApi.sheet(student.seccionId, curso, periodo) } as? ApiResult.Ok)?.value ?: continue
            val names = sheet.evaluaciones.associate { it.id to it.nombre }
            sheet.calificaciones.filter { it.matriculaId == student.matriculaId }.forEach { g ->
                rows += CachedGrade(
                    id = g.id, tenantId = student.tenantId, matriculaId = g.matriculaId, evaluacionId = g.evaluacionId,
                    evaluacionNombre = names[g.evaluacionId] ?: "Evaluación", cursoId = curso, cursoNombre = courses[curso] ?: "Curso",
                    periodoId = periodo, periodoNombre = periods[periodo]?.ifBlank { null } ?: "Periodo",
                    notaVigesimal = g.notaVigesimal, notaLiteral = g.notaLiteral ?: g.notaVigesimal?.let(Cneb::literal),
                    publicada = g.publicada, versionLock = g.versionLock, updatedAt = g.updatedAt,
                )
            }
        }
        outbox.transaction {
            pairs.map { it.second }.distinct().forEach { db.grades().clear(student.matriculaId, it) }
            db.grades().upsert(rows)
        }
        return RefreshResult.Done
    }

    /** Historial de asistencia del alumno desde el servidor (últimos 300 registros). */
    suspend fun refreshAttendance(student: CachedStudent): RefreshResult {
        if (session.accessToken == null) return RefreshResult.Offline
        val rows = when (val r = apiCall { recordsApi.records(estudianteId = student.estudianteId) }) {
            is ApiResult.Ok -> r.value
            is ApiResult.Fail -> return RefreshResult.Failed(r.failure.userMessage)
        }
        val now = clock.isoNow()
        outbox.transaction {
            for (r in rows) {
                val local = db.attendance().find(r.matriculaId, r.fecha)
                if (local != null && local.syncStatus == SyncStatus.PENDING) continue // lo local pendiente se resuelve al sincronizar
                db.attendance().upsert(
                    AsistenciaAlumno(
                        localUuid = local?.localUuid ?: "srv-${r.id}", serverId = r.id, tenantId = student.tenantId,
                        matriculaId = r.matriculaId, fecha = r.fecha, horaRegistro = r.horaRegistro?.take(8), estado = r.estado,
                        origen = r.origen, justificada = r.justificada, observacion = r.observacion, updatedAt = now,
                        capturedAt = local?.capturedAt ?: now, syncedAt = now, syncStatus = SyncStatus.SYNCED,
                    )
                )
            }
        }
        return RefreshResult.Done
    }

    /** `[PENDIENTE EN WEB]` `GET /students/:id/observations`. Si aún no existe, se muestran las locales. */
    suspend fun refreshObservations(student: CachedStudent): RefreshResult {
        if (session.accessToken == null) return RefreshResult.Offline
        val rows = when (val r = apiCall { observationsApi.list(student.estudianteId) }) {
            is ApiResult.Ok -> r.value
            is ApiResult.Fail -> return RefreshResult.Done // 404 mientras la Web no lo publique: no es un error del usuario
        }
        val now = clock.isoNow()
        outbox.transaction {
            db.observations().upsertAll(rows.map { o ->
                ObservacionEstudiante(
                    localUuid = o.localUuid ?: "srv-${o.id}", id = o.id, tenantId = student.tenantId, estudianteId = o.estudianteId,
                    matriculaId = o.matriculaId, autorId = o.autorId, autorRol = o.autorRol, autorNombre = o.autorNombre,
                    categoria = o.categoria, severidad = o.severidad, comentario = o.comentario, visibleApoderado = o.visibleApoderado,
                    createdAt = o.createdAt, syncedAt = now, syncStatus = SyncStatus.SYNCED,
                )
            })
        }
        return RefreshResult.Done
    }

    /** Nueva observación, guardada primero en el teléfono (§5.2). */
    suspend fun addObservation(student: CachedStudent, categoria: String, severidad: String, comentario: String, visibleApoderado: Boolean): Result<Unit> {
        if (categoria !in CategoriaObservacion.TODAS) return Result.failure(IllegalArgumentException("Elige una categoría."))
        if (severidad !in SeveridadObservacion.TODAS) return Result.failure(IllegalArgumentException("Elige la severidad."))
        val texto = comentario.trim()
        if (texto.length < 5) return Result.failure(IllegalArgumentException("Escribe la observación (mínimo 5 caracteres)."))
        if (texto.length > 2000) return Result.failure(IllegalArgumentException("La observación es demasiado larga (máximo 2000)."))
        val op = session.operator() ?: return Result.failure(IllegalStateException("Inicia sesión."))
        val localId = newLocalUuid()
        val createdAt = clock.isoNow()
        val rol = op.role ?: "DESCONOCIDO"
        outbox.transaction {
            db.observations().upsert(
                ObservacionEstudiante(
                    localUuid = localId, id = null, tenantId = op.tenantId, estudianteId = student.estudianteId,
                    matriculaId = student.matriculaId, autorId = op.userId, autorRol = rol, autorNombre = op.nombre,
                    categoria = categoria, severidad = severidad, comentario = texto, visibleApoderado = visibleApoderado,
                    createdAt = createdAt, syncedAt = null, syncStatus = SyncStatus.PENDING,
                )
            )
            outbox.enqueue(op, EntityType.STUDENT_OBSERVATION, localId, buildJsonObject {
                put("local_uuid", localId); put("estudiante_id", student.estudianteId); put("matricula_id", student.matriculaId)
                put("autor_id", op.userId); put("autor_rol", rol); put("categoria", categoria); put("severidad", severidad)
                put("comentario", texto); put("visible_apoderado", if (visibleApoderado) 1 else 0); put("created_at", createdAt)
            }, capturedAt = createdAt)
            audit.log(op, "students", AuditAction.CREATE_OBSERVATION, "observaciones_estudiantes", localId, nuevo = buildJsonObject {
                put("estudiante_id", student.estudianteId); put("categoria", categoria); put("severidad", severidad)
                put("visible_apoderado", visibleApoderado)
            })
        }
        onCaptured()
        return Result.success(Unit)
    }

    /**
     * Cambio manual de estado con motivo obligatorio. `trasladado` con permiso de matrícula también cambia
     * `matriculas.estado` a TRASLADADO en el servidor (`PATCH /academics/enrollments/:id/status`).
     */
    suspend fun changeStatus(student: CachedStudent, nuevo: String, motivo: String, canChangeEnrollment: Boolean): Result<Unit> {
        if (nuevo !in EstadoAlumno.TODOS) return Result.failure(IllegalArgumentException("Estado no válido."))
        val texto = motivo.trim()
        if (texto.length < 5) return Result.failure(IllegalArgumentException("El motivo es obligatorio (mínimo 5 caracteres)."))
        if (nuevo == student.estadoAsistencia) return Result.failure(IllegalArgumentException("El alumno ya tiene ese estado."))
        if (student.estadoAsistencia == EstadoAlumno.TRASLADADO && !canChangeEnrollment) {
            return Result.failure(IllegalArgumentException("Un alumno trasladado solo puede reactivarlo secretaría o dirección."))
        }
        if (nuevo == EstadoAlumno.TRASLADADO && !canChangeEnrollment) {
            return Result.failure(IllegalArgumentException("El traslado o retiro lo registra secretaría o dirección."))
        }
        val op = session.operator() ?: return Result.failure(IllegalStateException("Inicia sesión."))
        val matricula = when {
            nuevo == EstadoAlumno.TRASLADADO -> "TRASLADADO"
            student.estadoAsistencia == EstadoAlumno.TRASLADADO -> "REGULAR"
            else -> null
        }
        outbox.transaction { status.apply(op, student, nuevo, texto, syncEnrollment = matricula != null, estadoMatricula = matricula) }
        onCaptured()
        return Result.success(Unit)
    }

    /** Token del carné QR (solo en memoria, para mostrarlo). `null` sin red o sin carné activo. */
    suspend fun qrToken(student: CachedStudent): String? {
        if (session.accessToken == null) return null
        return (apiCall { recordsApi.qrCard(student.estudianteId) } as? ApiResult.Ok)?.value?.takeIf { it.activo }?.codigoQrToken
    }
}
