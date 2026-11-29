package com.pagpa.escolar.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {
    @Upsert suspend fun upsertSections(rows: List<CachedSection>)
    @Upsert suspend fun upsertStudents(rows: List<CachedStudent>)
    @Upsert suspend fun upsertCredentials(rows: List<CachedCredential>)

    @Query("DELETE FROM cached_sections WHERE tenant_id = :tenantId AND id NOT IN (:keep)")
    suspend fun pruneSections(tenantId: String, keep: List<String>)

    @Query("DELETE FROM cached_students WHERE tenant_id = :tenantId AND matricula_id NOT IN (:keep)")
    suspend fun pruneStudents(tenantId: String, keep: List<String>)

    @Query("DELETE FROM cached_credentials WHERE tenant_id = :tenantId AND estamento = 'EST' AND token_hash NOT IN (:keep)")
    suspend fun pruneStudentCredentials(tenantId: String, keep: List<String>)

    @Query("SELECT * FROM cached_sections WHERE tenant_id = :tenantId ORDER BY nivel, grado, seccion")
    fun sections(tenantId: String): Flow<List<CachedSection>>

    @Query("SELECT * FROM cached_sections WHERE id = :id")
    suspend fun section(id: String): CachedSection?

    @Query(
        """SELECT * FROM cached_students WHERE tenant_id = :tenantId AND (:seccionId IS NULL OR seccion_id = :seccionId)
           ORDER BY apellido_paterno, apellido_materno, nombres"""
    )
    fun students(tenantId: String, seccionId: String?): Flow<List<CachedStudent>>

    @Query("SELECT * FROM cached_students WHERE tenant_id = :tenantId AND (:seccionId IS NULL OR seccion_id = :seccionId) ORDER BY apellido_paterno, apellido_materno, nombres")
    suspend fun studentsNow(tenantId: String, seccionId: String?): List<CachedStudent>

    @Query("SELECT * FROM cached_students WHERE matricula_id = :matriculaId")
    suspend fun student(matriculaId: String): CachedStudent?

    @Query("SELECT * FROM cached_students WHERE matricula_id = :matriculaId")
    fun observeStudent(matriculaId: String): Flow<CachedStudent?>

    @Query("UPDATE cached_students SET estado_asistencia = :estado, estado_motivo = :motivo WHERE matricula_id = :matriculaId")
    suspend fun setEstadoAsistencia(matriculaId: String, estado: String, motivo: String?)

    @Query("UPDATE cached_students SET estado_matricula = :estado WHERE matricula_id = :matriculaId")
    suspend fun setEstadoMatricula(matriculaId: String, estado: String)

    @Query("SELECT * FROM cached_credentials WHERE token_hash = :hash")
    suspend fun credential(hash: String): CachedCredential?

    @Query("SELECT count(*) FROM cached_credentials WHERE tenant_id = :tenantId")
    suspend fun credentialCount(tenantId: String): Int

    @Query("SELECT count(*) FROM cached_students WHERE tenant_id = :tenantId")
    fun studentCount(tenantId: String): Flow<Int>
}

@Dao
interface GradesDao {
    @Upsert suspend fun upsert(rows: List<CachedGrade>)

    @Query("DELETE FROM cached_grades WHERE matricula_id = :matriculaId AND periodo_id = :periodoId")
    suspend fun clear(matriculaId: String, periodoId: String)

    @Query(
        """SELECT * FROM cached_grades WHERE matricula_id = :matriculaId AND (:soloPublicadas = 0 OR publicada = 1)
           ORDER BY periodo_nombre, curso_nombre, evaluacion_nombre"""
    )
    fun grades(matriculaId: String, soloPublicadas: Boolean): Flow<List<CachedGrade>>
}

@Dao
interface GateDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertEvent(row: FlujoPuerta)
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insertVisitor(row: VisitanteExterno)

    @Query("SELECT * FROM flujo_puerta WHERE tenant_id = :tenantId AND fecha = :fecha ORDER BY captured_at DESC")
    fun events(tenantId: String, fecha: String): Flow<List<FlujoPuerta>>

    @Query("SELECT * FROM flujo_puerta WHERE tenant_id = :tenantId AND fecha = :fecha ORDER BY captured_at ASC")
    suspend fun eventsNow(tenantId: String, fecha: String): List<FlujoPuerta>

    @Query("SELECT * FROM flujo_puerta WHERE local_uuid = :localUuid")
    suspend fun event(localUuid: String): FlujoPuerta?

    @Query("UPDATE flujo_puerta SET titular = :titular, detalle = :detalle, persona_id = coalesce(:personaId, persona_id), validacion = :validacion WHERE local_uuid = :localUuid")
    suspend fun identify(localUuid: String, titular: String?, detalle: String?, personaId: String?, validacion: String)

    @Query("UPDATE flujo_puerta SET sync_status = :status, synced_at = :syncedAt WHERE local_uuid = :localUuid")
    suspend fun markEvent(localUuid: String, status: String, syncedAt: String?)

    @Query("SELECT * FROM visitantes_externos WHERE tenant_id = :tenantId AND hora_salida IS NULL AND substr(captured_at, 1, 10) >= :desde ORDER BY captured_at DESC")
    fun visitorsInside(tenantId: String, desde: String): Flow<List<VisitanteExterno>>

    @Query("SELECT * FROM visitantes_externos WHERE local_uuid = :localUuid")
    suspend fun visitor(localUuid: String): VisitanteExterno?

    @Query("SELECT * FROM visitantes_externos WHERE flujo_puerta_local_uuid IN (:eventIds)")
    suspend fun visitorsForEvents(eventIds: List<String>): List<VisitanteExterno>

    @Query("UPDATE visitantes_externos SET hora_salida = :hora WHERE local_uuid = :localUuid")
    suspend fun setVisitorExit(localUuid: String, hora: String)

    @Query("UPDATE visitantes_externos SET sync_status = :status, synced_at = :syncedAt WHERE local_uuid = :localUuid")
    suspend fun markVisitor(localUuid: String, status: String, syncedAt: String?)
}

@Dao
interface AttendanceDao {
    @Upsert suspend fun upsert(row: AsistenciaAlumno)

    @Query("SELECT * FROM asistencias_alumnos WHERE matricula_id = :matriculaId AND fecha = :fecha")
    suspend fun find(matriculaId: String, fecha: String): AsistenciaAlumno?

    @Query("SELECT * FROM asistencias_alumnos WHERE local_uuid = :localUuid")
    suspend fun byLocal(localUuid: String): AsistenciaAlumno?

    @Query("SELECT * FROM asistencias_alumnos WHERE tenant_id = :tenantId AND fecha = :fecha")
    fun forDate(tenantId: String, fecha: String): Flow<List<AsistenciaAlumno>>

    @Query("SELECT * FROM asistencias_alumnos WHERE tenant_id = :tenantId AND fecha = :fecha")
    suspend fun forDateNow(tenantId: String, fecha: String): List<AsistenciaAlumno>

    @Query("SELECT * FROM asistencias_alumnos WHERE matricula_id = :matriculaId AND fecha BETWEEN :desde AND :hasta ORDER BY fecha DESC")
    suspend fun range(matriculaId: String, desde: String, hasta: String): List<AsistenciaAlumno>

    @Query("SELECT * FROM asistencias_alumnos WHERE matricula_id = :matriculaId ORDER BY fecha DESC LIMIT :limit")
    fun recent(matriculaId: String, limit: Int): Flow<List<AsistenciaAlumno>>

    @Query("UPDATE asistencias_alumnos SET server_id = :serverId, sync_status = :status, synced_at = :syncedAt WHERE local_uuid = :localUuid")
    suspend fun markSynced(localUuid: String, serverId: String?, status: String, syncedAt: String?)

    @Query("DELETE FROM asistencias_alumnos WHERE local_uuid = :localUuid")
    suspend fun delete(localUuid: String)
}

@Dao
interface ObservationDao {
    @Upsert suspend fun upsert(row: ObservacionEstudiante)
    @Upsert suspend fun upsertAll(rows: List<ObservacionEstudiante>)

    @Query(
        """SELECT * FROM observaciones_estudiantes WHERE estudiante_id = :estudianteId
           AND (:soloVisibles = 0 OR visible_apoderado = 1) ORDER BY created_at DESC"""
    )
    fun timeline(estudianteId: String, soloVisibles: Boolean): Flow<List<ObservacionEstudiante>>

    @Query("SELECT local_uuid FROM observaciones_estudiantes WHERE id IN (:ids)")
    suspend fun localIdsForServerIds(ids: List<String>): List<String>

    @Query("UPDATE observaciones_estudiantes SET id = coalesce(:serverId, id), sync_status = :status, synced_at = :syncedAt WHERE local_uuid = :localUuid")
    suspend fun mark(localUuid: String, serverId: String?, status: String, syncedAt: String?)
}

@Dao
interface AuditDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(row: LocalAuditLog)

    @Query("SELECT * FROM local_audit_logs WHERE tenant_id = :tenantId AND substr(captured_at, 1, 10) BETWEEN :desde AND :hasta ORDER BY captured_at ASC")
    suspend fun range(tenantId: String, desde: String, hasta: String): List<LocalAuditLog>

    @Query("UPDATE local_audit_logs SET sync_status = :status, synced_at = :syncedAt WHERE local_uuid = :localUuid")
    suspend fun mark(localUuid: String, status: String, syncedAt: String?)
}

@Dao
interface SyncQueueDao {
    @Insert(onConflict = OnConflictStrategy.ABORT) suspend fun insert(item: SyncQueueItem)

    /** Lo que falta enviar de una cuenta, en orden cronológico (§3.3). */
    @Query(
        """SELECT * FROM sync_queue WHERE id_operador = :operador AND tenant_id = :tenantId AND sync_status = 'pending'
           ORDER BY captured_at ASC, rowid ASC LIMIT :limit"""
    )
    suspend fun pending(operador: String, tenantId: String, limit: Int): List<SyncQueueItem>

    @Query("SELECT * FROM sync_queue WHERE local_uuid = :localUuid")
    suspend fun get(localUuid: String): SyncQueueItem?

    @Query("SELECT * FROM sync_queue WHERE entity_local_uuid = :entityLocalUuid AND entity_type = :type AND sync_status = 'pending' LIMIT 1")
    suspend fun pendingFor(entityLocalUuid: String, type: String): SyncQueueItem?

    @Query("UPDATE sync_queue SET sync_status = :status, synced_at = :syncedAt, last_error = :error, server_record = :serverRecord, attempts = attempts + 1 WHERE local_uuid = :localUuid")
    suspend fun mark(localUuid: String, status: String, syncedAt: String?, error: String?, serverRecord: String?)

    /** Sigue pendiente (sin red o endpoint aún no publicado): solo se anota el motivo. */
    @Query("UPDATE sync_queue SET last_error = :error, attempts = attempts + 1 WHERE local_uuid = :localUuid")
    suspend fun keepPending(localUuid: String, error: String)

    @Query("UPDATE sync_queue SET payload = :payload WHERE local_uuid = :localUuid AND sync_status = 'pending'")
    suspend fun replacePayload(localUuid: String, payload: String)

    @Query("SELECT count(*) FROM sync_queue WHERE id_operador = :operador AND sync_status = 'pending'")
    fun pendingCount(operador: String): Flow<Int>

    @Query("SELECT count(*) FROM sync_queue WHERE id_operador = :operador AND sync_status IN ('conflict', 'error')")
    fun attentionCount(operador: String): Flow<Int>

    @Query("SELECT count(*) FROM sync_queue WHERE id_operador = :operador AND sync_status = 'pending' AND last_error = :error")
    fun pendingWithError(operador: String, error: String): Flow<Int>

    @Query("SELECT count(*) FROM sync_queue WHERE sync_status = 'pending'")
    suspend fun pendingTotal(): Int

    /**
     * Purga segura (§3.4): SOLO lo confirmado por el servidor y con más de 7 días. Nunca pending/conflict/error.
     */
    @Query("DELETE FROM sync_queue WHERE sync_status = 'synced' AND synced_at IS NOT NULL AND synced_at < :before")
    suspend fun purgeSynced(before: String): Int
}

@Dao
interface MetaDao {
    @Upsert suspend fun put(row: SyncMeta)

    @Query("SELECT value FROM sync_meta WHERE `key` = :key")
    suspend fun get(key: String): String?
}
