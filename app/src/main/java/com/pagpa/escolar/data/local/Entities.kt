package com.pagpa.escolar.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Esquema SQLite local, espejo de CONTRATO_WEB_A_MOVIL.md (ver PLAN_IMPLEMENTACION_MOVIL.md §3).
 * Los nombres de tabla y columna son los del contrato. Los campos secretos (token QR, DNI) nunca se guardan
 * en claro: se guarda su hash o el valor cifrado con la clave del Keystore.
 */

/** Estados de sincronización (§3.2). */
object SyncStatus {
    const val PENDING = "pending"
    const val SYNCED = "synced"
    const val CONFLICT = "conflict"
    const val ERROR = "error"
}

/** Tipos de entidad del sobre de sincronización (§3.2). */
object EntityType {
    const val GATE_EVENT = "GATE_EVENT"
    const val ATTENDANCE = "ATTENDANCE"
    const val VISITOR = "VISITOR"
    const val STUDENT_OBSERVATION = "STUDENT_OBSERVATION"
    const val AUDIT_LOG = "AUDIT_LOG"
    /** Cambio de `estado_asistencia` / estado del alumno (§2.3, propuesto). */
    const val STUDENT_STATUS = "STUDENT_STATUS"
    /** Justificación de un registro ya existente en el servidor (`PATCH /attendance/:id/justify`). */
    const val JUSTIFICATION = "JUSTIFICATION"
}

// ── Caché de lectura (descargada del servidor) ─────────────────────────────

@Entity(tableName = "cached_sections", indices = [Index("tenant_id"), Index(value = ["tenant_id", "nivel", "grado"])])
data class CachedSection(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    @ColumnInfo(name = "anio_lectivo_id") val anioLectivoId: String?,
    val nivel: String,
    val grado: Int,
    val seccion: String,
    @ColumnInfo(name = "aforo_maximo") val aforoMaximo: Int?,
    @ColumnInfo(name = "tutor_id") val tutorId: String?,
    @ColumnInfo(name = "tutor_nombre") val tutorNombre: String?,
    @ColumnInfo(name = "matriculados_activos") val matriculadosActivos: Int,
    @ColumnInfo(name = "refreshed_at") val refreshedAt: String,
)

@Entity(
    tableName = "cached_students",
    indices = [Index("tenant_id"), Index("seccion_id"), Index("estudiante_id"), Index("apellido_paterno")],
)
data class CachedStudent(
    @PrimaryKey @ColumnInfo(name = "matricula_id") val matriculaId: String,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    @ColumnInfo(name = "estudiante_id") val estudianteId: String,
    @ColumnInfo(name = "seccion_id") val seccionId: String,
    @ColumnInfo(name = "anio_lectivo_id") val anioLectivoId: String?,
    val nivel: String,
    val grado: Int,
    val seccion: String,
    val nombres: String,
    @ColumnInfo(name = "apellido_paterno") val apellidoPaterno: String,
    @ColumnInfo(name = "apellido_materno") val apellidoMaterno: String?,
    @ColumnInfo(name = "tipo_documento") val tipoDocumento: String?,
    @ColumnInfo(name = "documento_ultimos4") val documentoUltimos4: String?,
    @ColumnInfo(name = "codigo_siagie") val codigoSiagie: String?,
    @ColumnInfo(name = "foto_url") val fotoUrl: String?,
    /** `matriculas.estado`: REGULAR | EXTEMPORANEA | RETIRADO | TRASLADADO. */
    @ColumnInfo(name = "estado_matricula") val estadoMatricula: String,
    /** `[PROPUESTO]` activo | tardanza_reiterada | falta_injustificada | justificado | trasladado | suspendido. */
    @ColumnInfo(name = "estado_asistencia") val estadoAsistencia: String,
    @ColumnInfo(name = "estado_motivo") val estadoMotivo: String?,
    @ColumnInfo(name = "carne_activo") val carneActivo: Boolean,
    @ColumnInfo(name = "refreshed_at") val refreshedAt: String,
) {
    /** "QUISPE MAMANI, Juan Carlos" (orden de nóminas oficiales). */
    val nombreCompleto: String
        get() = listOfNotNull(apellidoPaterno, apellidoMaterno).joinToString(" ") + ", " + nombres
}

/** Credencial conocida, para validar el QR sin red. Solo se guarda el SHA-256 del token. */
@Entity(tableName = "cached_credentials", indices = [Index("tenant_id"), Index("persona_id")])
data class CachedCredential(
    @PrimaryKey @ColumnInfo(name = "token_hash") val tokenHash: String,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    /** EST | ADM | PRA */
    val estamento: String,
    @ColumnInfo(name = "persona_id") val personaId: String,
    @ColumnInfo(name = "matricula_id") val matriculaId: String?,
    val titular: String,
    val detalle: String?,
    /** ACTIVA | REVOKED | EXPIRED | INACTIVE */
    val estado: String,
    @ColumnInfo(name = "refreshed_at") val refreshedAt: String,
)

@Entity(tableName = "cached_grades", indices = [Index("matricula_id"), Index("tenant_id")])
data class CachedGrade(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    @ColumnInfo(name = "matricula_id") val matriculaId: String,
    @ColumnInfo(name = "evaluacion_id") val evaluacionId: String,
    @ColumnInfo(name = "evaluacion_nombre") val evaluacionNombre: String,
    @ColumnInfo(name = "curso_id") val cursoId: String,
    @ColumnInfo(name = "curso_nombre") val cursoNombre: String,
    @ColumnInfo(name = "periodo_id") val periodoId: String,
    @ColumnInfo(name = "periodo_nombre") val periodoNombre: String,
    @ColumnInfo(name = "nota_vigesimal") val notaVigesimal: Double?,
    @ColumnInfo(name = "nota_literal") val notaLiteral: String?,
    val publicada: Boolean,
    @ColumnInfo(name = "version_lock") val versionLock: Int,
    @ColumnInfo(name = "updated_at") val updatedAt: String?,
)

// ── Capturas locales (se sincronizan) ──────────────────────────────────────

/** Flujo A (§2.2): evento físico de puerta, append-only. */
@Entity(tableName = "flujo_puerta", indices = [Index(value = ["tenant_id", "fecha"]), Index("persona_id")])
data class FlujoPuerta(
    @PrimaryKey @ColumnInfo(name = "local_uuid") val localUuid: String,
    /** `id` del servidor cuando exista `flujo_puerta` en D1. */
    val id: String?,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    /** EST | ADM | PRA | EXTERNO */
    @ColumnInfo(name = "tipo_persona") val tipoPersona: String,
    @ColumnInfo(name = "persona_id") val personaId: String?,
    /** Nombre mostrado en el historial y el reporte (no es columna del contrato: caché de lectura). */
    val titular: String?,
    val detalle: String?,
    /** INGRESO | SALIDA */
    @ColumnInfo(name = "tipo_evento") val tipoEvento: String,
    /** QR | DNI_RENIEC | DNI_OFFLINE | MANUAL */
    @ColumnInfo(name = "metodo_verificacion") val metodoVerificacion: String,
    val fecha: String,
    @ColumnInfo(name = "hora_registro") val horaRegistro: String,
    val puerta: String,
    @ColumnInfo(name = "documento_ultimos4") val documentoUltimos4: String?,
    @ColumnInfo(name = "device_id") val deviceId: String,
    @ColumnInfo(name = "operador_id") val operadorId: String,
    @ColumnInfo(name = "captured_at") val capturedAt: String,
    @ColumnInfo(name = "synced_at") val syncedAt: String?,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
    /** Resultado de validar la credencial: ACTIVA | REVOKED | EXPIRED | INACTIVE | DESCONOCIDA | RECHAZADA. */
    @ColumnInfo(name = "validacion") val validacion: String,
)

/** Visitantes externos sin QR (§2.2). */
@Entity(tableName = "visitantes_externos", indices = [Index(value = ["tenant_id", "captured_at"]), Index("dni_hash_local")])
data class VisitanteExterno(
    @PrimaryKey @ColumnInfo(name = "local_uuid") val localUuid: String,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    @ColumnInfo(name = "flujo_puerta_local_uuid") val flujoPuertaLocalUuid: String,
    /** DNI cifrado con la clave del Keystore: solo se descifra para enviarlo al servidor. */
    @ColumnInfo(name = "dni_cifrado") val dniCifrado: String,
    /** SHA-256 local (búsquedas en el teléfono). El `dni_hash` oficial (HMAC) lo calcula el Worker. */
    @ColumnInfo(name = "dni_hash_local") val dniHashLocal: String,
    @ColumnInfo(name = "dni_ultimos4") val dniUltimos4: String,
    @ColumnInfo(name = "nombres_completos") val nombresCompletos: String,
    @ColumnInfo(name = "motivo_visita") val motivoVisita: String,
    @ColumnInfo(name = "persona_autoriza") val personaAutoriza: String?,
    @ColumnInfo(name = "area_destino") val areaDestino: String?,
    /** VERIFICADO_RENIEC | PENDIENTE_OFFLINE | VERIFICACION_FALLIDA | MANUAL */
    @ColumnInfo(name = "estado_verificacion") val estadoVerificacion: String,
    @ColumnInfo(name = "hora_ingreso") val horaIngreso: String,
    @ColumnInfo(name = "hora_salida") val horaSalida: String?,
    @ColumnInfo(name = "operador_id") val operadorId: String,
    @ColumnInfo(name = "captured_at") val capturedAt: String,
    @ColumnInfo(name = "synced_at") val syncedAt: String?,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
)

/** Flujo B (§2.3): asistencia académica diaria. Única por (matrícula, fecha), como en D1. */
@Entity(
    tableName = "asistencias_alumnos",
    indices = [Index(value = ["matricula_id", "fecha"], unique = true), Index("server_id"), Index(value = ["tenant_id", "fecha"])],
)
data class AsistenciaAlumno(
    @PrimaryKey @ColumnInfo(name = "local_uuid") val localUuid: String,
    @ColumnInfo(name = "server_id") val serverId: String?,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    /** `null` solo para lecturas QR sin conexión de un carné aún no identificado. */
    @ColumnInfo(name = "matricula_id") val matriculaId: String?,
    val fecha: String,
    @ColumnInfo(name = "hora_registro") val horaRegistro: String?,
    /** PRESENTE | TARDANZA_JUSTIFICADA | TARDANZA_INJUSTIFICADA | FALTA_JUSTIFICADA | FALTA_INJUSTIFICADA */
    val estado: String,
    /** KIOSCO_PORTERIA | AULA_DOCENTE | REGULARIZACION_MANUAL */
    val origen: String,
    val justificada: Boolean,
    val observacion: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
    @ColumnInfo(name = "captured_at") val capturedAt: String,
    @ColumnInfo(name = "synced_at") val syncedAt: String?,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
)

/** §5.2 (propuesto): historial de comentarios / incidencias del alumno. */
@Entity(tableName = "observaciones_estudiantes", indices = [Index(value = ["estudiante_id", "created_at"]), Index("tenant_id")])
data class ObservacionEstudiante(
    @PrimaryKey @ColumnInfo(name = "local_uuid") val localUuid: String,
    val id: String?,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    @ColumnInfo(name = "estudiante_id") val estudianteId: String,
    @ColumnInfo(name = "matricula_id") val matriculaId: String?,
    @ColumnInfo(name = "autor_id") val autorId: String,
    @ColumnInfo(name = "autor_rol") val autorRol: String,
    @ColumnInfo(name = "autor_nombre") val autorNombre: String?,
    /** CONDUCTA | ASISTENCIA | ACADEMICO | SALUD | CITACION | OTRO */
    val categoria: String,
    /** INFORMATIVO | LEVE | MODERADO | GRAVE */
    val severidad: String,
    val comentario: String,
    @ColumnInfo(name = "visible_apoderado") val visibleApoderado: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "synced_at") val syncedAt: String?,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
)

/** §4.2 (propuesto): auditoría local, espejo de `logs_auditoria` antes de encadenarse en `sms-audit`. */
@Entity(tableName = "local_audit_logs", indices = [Index(value = ["tenant_id", "captured_at"]), Index("accion")])
data class LocalAuditLog(
    @PrimaryKey @ColumnInfo(name = "local_uuid") val localUuid: String,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    @ColumnInfo(name = "usuario_id") val usuarioId: String,
    @ColumnInfo(name = "rol_activo") val rolActivo: String?,
    @ColumnInfo(name = "device_id") val deviceId: String,
    val modulo: String,
    val accion: String,
    @ColumnInfo(name = "tabla_afectada") val tablaAfectada: String?,
    @ColumnInfo(name = "registro_id") val registroId: String?,
    /** JSON (`old_value`). */
    @ColumnInfo(name = "payload_anterior") val payloadAnterior: String?,
    /** JSON (`new_value`). */
    @ColumnInfo(name = "payload_nuevo") val payloadNuevo: String?,
    @ColumnInfo(name = "captured_at") val capturedAt: String,
    @ColumnInfo(name = "synced_at") val syncedAt: String?,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
)

/** Cola de salida con el sobre estándar Local-First (§3.2). El `payload` va cifrado. */
@Entity(
    tableName = "sync_queue",
    indices = [Index(value = ["sync_status", "captured_at"]), Index(value = ["id_operador", "sync_status"]), Index("entity_local_uuid")],
)
data class SyncQueueItem(
    @PrimaryKey @ColumnInfo(name = "local_uuid") val localUuid: String,
    @ColumnInfo(name = "tenant_id") val tenantId: String,
    @ColumnInfo(name = "entity_type") val entityType: String,
    /** Fila local a la que se refiere (p. ej. `asistencias_alumnos.local_uuid`). */
    @ColumnInfo(name = "entity_local_uuid") val entityLocalUuid: String,
    @ColumnInfo(name = "device_id") val deviceId: String,
    @ColumnInfo(name = "id_operador") val idOperador: String,
    @ColumnInfo(name = "captured_at") val capturedAt: String,
    @ColumnInfo(name = "synced_at") val syncedAt: String?,
    @ColumnInfo(name = "sync_status") val syncStatus: String,
    @ColumnInfo(name = "version_lock") val versionLock: Int,
    /** JSON del `payload` cifrado con [FieldCipher]. */
    val payload: String,
    val attempts: Int = 0,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    /** JSON del `server_record` recibido en un conflicto. */
    @ColumnInfo(name = "server_record") val serverRecord: String? = null,
)

@Entity(tableName = "sync_meta")
data class SyncMeta(
    @PrimaryKey val key: String,
    val value: String,
)
