@file:OptIn(ExperimentalSerializationApi::class)

package com.pagpa.escolar.data.remote

import com.pagpa.escolar.data.network.ApiEnvelope
import com.pagpa.escolar.data.network.SqlBoolean
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/*
 * Endpoints de sms-api que consume la app. Los marcados [PENDIENTE EN WEB] siguen el esquema exacto de
 * CONTRATO_WEB_A_MOVIL.md; mientras el Worker no los publique responden 404 y la app aplica el fallback
 * documentado en PLAN_IMPLEMENTACION_MOVIL.md §5.
 */

// ── Sync (§3.3) [PENDIENTE EN WEB] ────────────────────────────────────────

interface SyncApi {
    @POST("api/v1/sync/push")
    /** `data` = lista de [SyncPushResult] o `{ results: [...] }` (el contrato no fija el contenedor). */
    suspend fun push(@Body body: SyncPushRequest): Response<ApiEnvelope<JsonElement>>

    @GET("api/v1/sync/pull")
    suspend fun pull(@Query("since") since: String?, @Query("scope") scope: String): Response<ApiEnvelope<SyncPullResponse>>
}

/** Sobre estándar Local-First (§3.2). */
@Serializable
data class SyncEnvelope(
    @SerialName("local_uuid") val localUuid: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("id_operador") val idOperador: String,
    @SerialName("captured_at") val capturedAt: String,
    @EncodeDefault @SerialName("synced_at") val syncedAt: String? = null,
    @EncodeDefault @SerialName("sync_status") val syncStatus: String = "pending",
    @SerialName("version_lock") val versionLock: Int,
    @SerialName("entity_type") val entityType: String,
    val payload: JsonObject,
)

@Serializable
data class SyncPushRequest(@SerialName("device_id") val deviceId: String, val batch: List<SyncEnvelope>)

@Serializable
data class SyncPushResponse(val results: List<SyncPushResult> = emptyList())

@Serializable
data class SyncPushResult(
    @SerialName("local_uuid") val localUuid: String,
    @SerialName("sync_status") val syncStatus: String,
    @SerialName("synced_at") val syncedAt: String? = null,
    @SerialName("server_record") val serverRecord: JsonObject? = null,
    @SerialName("error_code") val errorCode: String? = null,
    val reason: String? = null,
)

/** Deltas de `GET /sync/pull` (§3.3). Mismas columnas que los listados reales de sections/enrollments. */
@Serializable
data class SyncPullResponse(
    val sections: List<SectionDto> = emptyList(),
    val enrollments: List<EnrollmentDto> = emptyList(),
    val observations: List<ObservationDto> = emptyList(),
    @SerialName("server_time") val serverTime: String? = null,
)

// ── Académico (real) ──────────────────────────────────────────────────────

interface AcademicsApi {
    @GET("api/v1/academics/sections")
    suspend fun sections(): Response<ApiEnvelope<List<SectionDto>>>

    @GET("api/v1/academics/enrollments")
    suspend fun enrollments(@Query("seccionId") seccionId: String? = null): Response<ApiEnvelope<List<EnrollmentDto>>>

    @GET("api/v1/academics/enrollments/me")
    suspend fun myEnrollment(): Response<ApiEnvelope<EnrollmentDto?>>

    @PATCH("api/v1/academics/enrollments/{id}/status")
    suspend fun updateStatus(@Path("id") matriculaId: String, @Body body: EnrollmentStatusRequest): Response<ApiEnvelope<JsonObject>>
}

@Serializable
data class SectionDto(
    val id: String,
    @SerialName("anio_lectivo_id") val anioLectivoId: String? = null,
    val nivel: String,
    val grado: Int,
    val seccion: String,
    @SerialName("aforo_maximo") val aforoMaximo: Int? = null,
    @SerialName("tutor_id") val tutorId: String? = null,
    @SerialName("tutor_nombres") val tutorNombres: String? = null,
    @SerialName("tutor_apellido") val tutorApellido: String? = null,
    @SerialName("matriculados_activos") val matriculadosActivos: Int = 0,
)

@Serializable
data class EnrollmentDto(
    val id: String,
    @SerialName("anio_lectivo_id") val anioLectivoId: String? = null,
    @SerialName("estudiante_id") val estudianteId: String,
    @SerialName("seccion_id") val seccionId: String,
    val estado: String,
    val nombres: String,
    @SerialName("apellido_paterno") val apellidoPaterno: String,
    @SerialName("apellido_materno") val apellidoMaterno: String? = null,
    @SerialName("tipo_documento") val tipoDocumento: String? = null,
    @SerialName("documento_ultimos4") val documentoUltimos4: String? = null,
    @SerialName("codigo_siagie") val codigoSiagie: String? = null,
    @SerialName("foto_url") val fotoUrl: String? = null,
    val nivel: String,
    val grado: Int,
    val seccion: String,
    @SerialName("codigo_qr_token") val codigoQrToken: String? = null,
    @SerialName("carne_activo") @Serializable(with = SqlBoolean::class) val carneActivo: Boolean? = null,
    /** `[PROPUESTO]` §2.3: si el backend ya lo envía, manda sobre el cálculo local. */
    @SerialName("estado_asistencia") val estadoAsistencia: String? = null,
)

@Serializable
data class EnrollmentStatusRequest(val estado: String, val motivoRetiro: String? = null)

// ── Asistencia (real) ─────────────────────────────────────────────────────

interface AttendanceRecordsApi {
    @GET("api/v1/attendance/records")
    suspend fun records(
        @Query("fecha") fecha: String? = null,
        @Query("seccionId") seccionId: String? = null,
        @Query("estudianteId") estudianteId: String? = null,
    ): Response<ApiEnvelope<List<AttendanceRecordDto>>>

    @PATCH("api/v1/attendance/{id}/justify")
    suspend fun justify(@Path("id") id: String, @Body body: JustifyRequest): Response<ApiEnvelope<JsonObject>>

    /** Carné QR activo del alumno (propietario, apoderado vinculado o staff). */
    @GET("api/v1/attendance/qr/{studentId}")
    suspend fun qrCard(@Path("studentId") studentId: String): Response<ApiEnvelope<QrCardDto>>

    @POST("api/v1/attendance/internships/check-in")
    suspend fun internshipCheckIn(@Body body: InternshipCheckInRequest): Response<ApiEnvelope<InternshipDto>>

    @GET("api/v1/attendance/internships")
    suspend fun internships(@Query("practicanteId") practicanteId: String? = null): Response<ApiEnvelope<List<InternshipDto>>>
}

@Serializable
data class AttendanceRecordDto(
    val id: String,
    @SerialName("matricula_id") val matriculaId: String,
    val fecha: String,
    @SerialName("hora_registro") val horaRegistro: String? = null,
    val estado: String,
    val origen: String = "KIOSCO_PORTERIA",
    @Serializable(with = SqlBoolean::class) val justificada: Boolean = false,
    val observacion: String? = null,
    @SerialName("estudiante_id") val estudianteId: String? = null,
    @SerialName("seccion_id") val seccionId: String? = null,
)

@Serializable
data class QrCardDto(
    @SerialName("codigo_qr_token") val codigoQrToken: String,
    @SerialName("fecha_emision") val fechaEmision: String? = null,
    @Serializable(with = SqlBoolean::class) val activo: Boolean = true,
)

@Serializable
data class JustifyRequest(val estado: String, val observacion: String)

@Serializable
data class InternshipCheckInRequest(
    val tutorDocenteId: String,
    val horaIngreso: String,
    val horaSalida: String? = null,
    val fecha: String? = null,
    val observaciones: String? = null,
)

@Serializable
data class InternshipDto(
    val id: String,
    @SerialName("practicante_id") val practicanteId: String? = null,
    @SerialName("tutor_docente_id") val tutorDocenteId: String? = null,
    val fecha: String,
    @SerialName("hora_ingreso") val horaIngreso: String? = null,
    @SerialName("hora_salida") val horaSalida: String? = null,
    @SerialName("horas_computadas") val horasComputadas: Double = 0.0,
    @SerialName("estado_validacion") val estadoValidacion: String = "PENDIENTE",
    @SerialName("tutor_nombres") val tutorNombres: String? = null,
    @SerialName("tutor_apellido") val tutorApellido: String? = null,
    @SerialName("comentario_tutor") val comentarioTutor: String? = null,
)

// ── Notas (real) ──────────────────────────────────────────────────────────

interface GradesApi {
    @GET("api/v1/grades/evaluations")
    suspend fun evaluations(@Query("seccionId") seccionId: String): Response<ApiEnvelope<List<EvaluationDto>>>

    @GET("api/v1/grades/sheet")
    suspend fun sheet(
        @Query("seccionId") seccionId: String,
        @Query("cursoId") cursoId: String,
        @Query("periodoId") periodoId: String,
    ): Response<ApiEnvelope<GradeSheetDto>>

    @GET("api/v1/grades/periods")
    suspend fun periods(@Query("anioLectivoId") anioLectivoId: String): Response<ApiEnvelope<List<PeriodDto>>>

    @GET("api/v1/curriculum/courses")
    suspend fun courses(@Query("seccionId") seccionId: String? = null): Response<ApiEnvelope<List<CourseDto>>>
}

@Serializable
data class EvaluationDto(
    val id: String,
    @SerialName("seccion_id") val seccionId: String? = null,
    @SerialName("curso_id") val cursoId: String,
    @SerialName("periodo_id") val periodoId: String,
    val nombre: String,
)

@Serializable
data class GradeSheetDto(
    val evaluaciones: List<EvaluationDto> = emptyList(),
    val calificaciones: List<GradeDto> = emptyList(),
)

@Serializable
data class GradeDto(
    val id: String,
    @SerialName("evaluacion_id") val evaluacionId: String,
    @SerialName("matricula_id") val matriculaId: String,
    @SerialName("nota_vigesimal") val notaVigesimal: Double? = null,
    @SerialName("nota_literal") val notaLiteral: String? = null,
    @SerialName("version_lock") val versionLock: Int = 1,
    @Serializable(with = SqlBoolean::class) val publicada: Boolean = false,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
data class PeriodDto(val id: String, val tipo: String? = null, val numero: Int = 0)

@Serializable
data class CourseDto(val id: String, val nombre: String)

// ── Puerta y observaciones [PENDIENTE EN WEB] ─────────────────────────────

interface GateApi {
    /** §7.3: proxy del Worker. La app NUNCA llama a proveedores RENIEC directamente. */
    @GET("api/v1/gate/dni-lookup/{dni}")
    suspend fun dniLookup(@Path("dni") dni: String): Response<ApiEnvelope<DniLookupDto>>
}

@Serializable
data class DniLookupDto(
    val dni: String,
    val nombres: String,
    val apellidoPaterno: String,
    val apellidoMaterno: String? = null,
    val nombreCompleto: String,
    val fuente: String? = null,
    val verificadoEn: String? = null,
)

interface ObservationsApi {
    @GET("api/v1/students/{studentId}/observations")
    suspend fun list(@Path("studentId") studentId: String): Response<ApiEnvelope<List<ObservationDto>>>
}

@Serializable
data class ObservationDto(
    val id: String,
    @SerialName("local_uuid") val localUuid: String? = null,
    @SerialName("estudiante_id") val estudianteId: String,
    @SerialName("matricula_id") val matriculaId: String? = null,
    @SerialName("autor_id") val autorId: String,
    @SerialName("autor_rol") val autorRol: String,
    @SerialName("autor_nombre") val autorNombre: String? = null,
    val categoria: String,
    val severidad: String = "INFORMATIVO",
    val comentario: String,
    @SerialName("visible_apoderado") @Serializable(with = SqlBoolean::class) val visibleApoderado: Boolean = false,
    @SerialName("created_at") val createdAt: String,
)
