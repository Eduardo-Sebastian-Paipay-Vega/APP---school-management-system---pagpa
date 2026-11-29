@file:OptIn(ExperimentalSerializationApi::class)

package com.pagpa.escolar.data.attendance

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Cuerpo de `POST /api/v1/attendance/scan` (backend/src/worker/routes/attendance.ts). */
@Serializable
data class ScanRequest(
    val codigoQrToken: String,
    /** Igual que el kiosco web (`kiosco-staff.service.ts`): la institución aún no la configura en el sistema. */
    @EncodeDefault val horaLimitePuntual: String = AttendanceRules.HORA_LIMITE_PUNTUAL,
)

/** Respuesta de `/attendance/scan`: alumno (EST) o personal/practicante (ADM, PRA). */
@Serializable
data class ScanResponseDto(
    val id: String,
    val fecha: String,
    @SerialName("hora_registro") val horaRegistro: String,
    val estado: String,
    val estamento: String = "EST",
    @SerialName("estudiante_nombre") val estudianteNombre: String? = null,
    val nivel: String? = null,
    val grado: Int? = null,
    val seccion: String? = null,
    @SerialName("titular_nombre") val titularNombre: String? = null,
    val cargo: String? = null,
)

/** Cuerpo de `POST /api/v1/attendance/sync-batch` (hasta 500 registros). */
@Serializable
data class SyncBatchRequest(val registros: List<SyncItemDto>)

/** Ítem de `sync-batch`: lectura QR (`codigoQrToken`) o asistencia de aula (`matriculaId`). */
@Serializable
data class SyncItemDto(
    val codigoQrToken: String? = null,
    val matriculaId: String? = null,
    val fecha: String,
    val horaRegistro: String,
    val estado: String,
    @EncodeDefault val origen: String = "KIOSCO_PORTERIA",
    val observacion: String? = null,
)

@Serializable
data class SyncBatchResponseDto(
    val totalRecibidos: Int = 0,
    val sincronizados: Int = 0,
    val omitidos: Int = 0,
    /** Resultado por índice del lote: SYNCED (con `id` de `asistencias_alumnos`) o SKIPPED. */
    val detalles: List<SyncDetailDto> = emptyList(),
)

@Serializable
data class SyncDetailDto(val index: Int, val status: String, val id: String? = null)

/** Reglas compartidas con el kiosco web. */
object AttendanceRules {
    const val HORA_LIMITE_PUNTUAL = "08:00:00"
    const val ESTADO_PRESENTE = "PRESENTE"
    const val ESTADO_TARDANZA = "TARDANZA_INJUSTIFICADA"
    const val SYNC_BATCH_MAX = 500

    /** Roles a los que el backend permite registrar lecturas (`requireRoles` de `/scan` y `/sync-batch`). */
    val SCAN_ROLES = setOf("SUPERADMIN", "DIRECTIVO", "SECRETARIA", "PORTERIA", "AUXILIAR", "DOCENTE")

    fun canScan(roles: Collection<String>) = roles.any { it in SCAN_ROLES }

    /** "HH:mm:ss" ≤ límite → puntual. Mismo criterio que el backend. */
    fun estadoPara(hora: String) = if (hora <= HORA_LIMITE_PUNTUAL) ESTADO_PRESENTE else ESTADO_TARDANZA
}
