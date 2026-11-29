package com.pagpa.escolar.data.gate

import com.pagpa.escolar.data.attendance.AttendanceApi
import com.pagpa.escolar.data.attendance.AttendanceRules
import com.pagpa.escolar.data.attendance.StudentStatusUpdater
import com.pagpa.escolar.data.attendance.OrigenAsistencia
import com.pagpa.escolar.data.attendance.QrPayload
import com.pagpa.escolar.data.attendance.ScanRequest
import com.pagpa.escolar.data.attendance.ScanResponseDto
import com.pagpa.escolar.data.audit.AuditAction
import com.pagpa.escolar.data.audit.AuditLogger
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.local.AsistenciaAlumno
import com.pagpa.escolar.data.local.CachedCredential
import com.pagpa.escolar.data.local.EntityType
import com.pagpa.escolar.data.local.FieldCipher
import com.pagpa.escolar.data.local.FlujoPuerta
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.local.Operator
import com.pagpa.escolar.data.local.Outbox
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.local.SyncStatus
import com.pagpa.escolar.data.local.VisitanteExterno
import com.pagpa.escolar.data.local.newLocalUuid
import com.pagpa.escolar.data.local.operator
import com.pagpa.escolar.data.local.sha256Hex
import com.pagpa.escolar.data.network.ApiFailure
import com.pagpa.escolar.data.network.ApiResult
import com.pagpa.escolar.data.network.apiCall
import com.pagpa.escolar.data.remote.DniLookupDto
import com.pagpa.escolar.data.remote.GateApi
import com.pagpa.escolar.data.sync.gradoSeccionTexto
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object TipoEvento {
    const val INGRESO = "INGRESO"
    const val SALIDA = "SALIDA"
}

object MetodoVerificacion {
    const val QR = "QR"
    const val DNI_RENIEC = "DNI_RENIEC"
    const val DNI_OFFLINE = "DNI_OFFLINE"
    const val MANUAL = "MANUAL"
}

object EstadoVerificacion {
    const val VERIFICADO_RENIEC = "VERIFICADO_RENIEC"
    const val PENDIENTE_OFFLINE = "PENDIENTE_OFFLINE"
    const val VERIFICACION_FALLIDA = "VERIFICACION_FALLIDA"
    const val MANUAL = "MANUAL"
}

/** Color del resultado en el kiosco: verde (válido), ámbar (válido con aviso), rojo (rechazado). */
enum class GateTone { GREEN, AMBER, RED }

data class GateCard(
    val titulo: String,
    val detalle: String?,
    val hora: String,
    val tipoEvento: String,
    val tone: GateTone,
    val mensaje: String,
    /** Guardado en el teléfono, falta enviarlo. */
    val pendiente: Boolean,
)

sealed interface GateScanResult {
    /** No es una credencial institucional: no se registra nada. */
    data object InvalidFormat : GateScanResult
    data class Rejected(val card: GateCard) : GateScanResult
    /** Registrado en `flujo_puerta`. [confirmToken] ≠ null: falta confirmar con el servidor (`/attendance/scan`). */
    data class Recorded(val card: GateCard, internal val eventId: String, internal val confirmToken: String?, internal val attendanceId: String?) : GateScanResult
}

sealed interface DniLookupResult {
    data class Verified(val data: DniLookupDto) : DniLookupResult
    data object NotFound : DniLookupResult
    /** Sin red, proveedor caído o endpoint aún no publicado: se registra `PENDIENTE_OFFLINE`. */
    data class Unavailable(val reason: String) : DniLookupResult
    data object InvalidDni : DniLookupResult
}

data class VisitorForm(
    val dni: String,
    val nombresCompletos: String,
    val motivoVisita: String,
    val personaAutoriza: String?,
    val areaDestino: String?,
    val puerta: String = PUERTA_PRINCIPAL,
)

const val PUERTA_PRINCIPAL = "PRINCIPAL"

/**
 * Flujo A — Control de acceso (contrato §2.2). Toda lectura se valida y guarda PRIMERO en el teléfono
 * (`flujo_puerta`, append-only) y después, si hay red, se confirma con el servidor. Nunca sobrescribe una
 * asistencia académica justificada: solo el primer INGRESO del día de un alumno crea su asistencia.
 */
class GateRepository(
    private val db: PagpaDatabase,
    private val outbox: Outbox,
    private val audit: AuditLogger,
    private val session: SessionManager,
    private val attendanceApi: AttendanceApi,
    private val gateApi: GateApi,
    private val cipher: FieldCipher,
    private val clock: LocalClock,
    /** Se llama tras cada captura (dispara la sincronización). */
    private val onCaptured: () -> Unit = {},
) {
    fun events(tenantId: String, fecha: String): Flow<List<FlujoPuerta>> = db.gate().events(tenantId, fecha)
    fun visitorsInside(tenantId: String): Flow<List<VisitanteExterno>> = db.gate().visitorsInside(tenantId, clock.today())

    /** Validación y registro local (sin red): pensado para responder en < 150 ms. */
    suspend fun scan(raw: String, tipoEvento: String, puerta: String = PUERTA_PRINCIPAL): GateScanResult {
        val code = raw.trim()
        val payload = QrPayload.parse(code) ?: return GateScanResult.InvalidFormat
        val op = session.operator() ?: return GateScanResult.Rejected(card("Sin sesión", null, tipoEvento, GateTone.RED, "Inicia sesión para registrar accesos."))
        val credential = db.catalog().credential(sha256Hex(payload.token))
        val hora = clock.hourNow()
        val fecha = clock.today()

        if (credential != null && credential.estado != ESTADO_ACTIVA) {
            audit.log(op, MODULO, AuditAction.GATE_QR_SCAN, "flujo_puerta", null, nuevo = buildJsonObject {
                put("estamento", payload.estamento.name); put("tipo_evento", tipoEvento); put("persona_id", credential.personaId)
                put("puerta", puerta); put("resultado", "RECHAZADA_${credential.estado}")
            })
            return GateScanResult.Rejected(
                card(credential.titular, credential.detalle, tipoEvento, GateTone.RED, motivoRechazo(credential.estado), hora = hora)
            )
        }

        val eventId = newLocalUuid()
        val capturedAt = clock.isoNow()
        var attendanceId: String? = null
        var tone = if (credential == null) GateTone.AMBER else GateTone.GREEN
        var mensaje = if (credential == null) "Credencial no descargada aún: se identificará al sincronizar." else "Acceso registrado."
        val registraAsistencia = tipoEvento == TipoEvento.INGRESO

        outbox.transaction {
            db.gate().insertEvent(
                FlujoPuerta(
                    localUuid = eventId, id = null, tenantId = op.tenantId, tipoPersona = payload.estamento.name,
                    personaId = credential?.personaId, titular = credential?.titular, detalle = credential?.detalle,
                    tipoEvento = tipoEvento, metodoVerificacion = MetodoVerificacion.QR, fecha = fecha, horaRegistro = hora,
                    puerta = puerta, documentoUltimos4 = null, deviceId = outbox.deviceId, operadorId = op.userId,
                    capturedAt = capturedAt, syncedAt = null, syncStatus = SyncStatus.PENDING,
                    validacion = credential?.estado ?: "DESCONOCIDA",
                )
            )
            outbox.enqueue(op, EntityType.GATE_EVENT, eventId, buildJsonObject {
                put("local_uuid", eventId); put("tipo_persona", payload.estamento.name); put("persona_id", credential?.personaId)
                put("tipo_evento", tipoEvento); put("metodo_verificacion", MetodoVerificacion.QR); put("fecha", fecha)
                put("hora_registro", hora); put("puerta", puerta); put("device_id", outbox.deviceId); put("operador_id", op.userId)
                put("captured_at", capturedAt); put("codigo_qr_token", code)
            }, capturedAt = capturedAt)

            if (registraAsistencia) {
                if (payload.estamento == QrPayload.Estamento.EST) {
                    val result = academicFromGate(op, credential, code, fecha, hora, capturedAt, eventId)
                    attendanceId = result.first
                    if (result.second != null) { mensaje = result.second!!; if (tone == GateTone.GREEN && result.third) tone = GateTone.AMBER }
                } else {
                    // Personal y practicantes: el servidor registra `accesos_credencial` con /scan o /sync-batch.
                    outbox.enqueue(op, EntityType.ATTENDANCE, eventId, buildJsonObject {
                        put("codigo_qr_token", code); put("fecha", fecha); put("hora_registro", hora)
                        put("estado", AttendanceRules.estadoPara(hora)); put("origen", OrigenAsistencia.KIOSCO_PORTERIA)
                    }, capturedAt = capturedAt)
                }
            }
            audit.log(op, MODULO, AuditAction.GATE_QR_SCAN, "flujo_puerta", eventId, nuevo = buildJsonObject {
                put("local_uuid", eventId); put("estamento", payload.estamento.name); put("tipo_evento", tipoEvento)
                put("persona_id", credential?.personaId); put("puerta", puerta)
            })
        }
        onCaptured()
        val confirmar = registraAsistencia && session.accessToken != null
        return GateScanResult.Recorded(
            card(credential?.titular ?: titularPorEstamento(payload.estamento), credential?.detalle, tipoEvento, tone, mensaje, hora, pendiente = true),
            eventId, if (confirmar) code else null, attendanceId,
        )
    }

    /**
     * Primer ingreso del día de un alumno → asistencia `KIOSCO_PORTERIA`. Si ya hay registro (otro ingreso,
     * justificación o regularización), no se toca (§2.1 brecha y checklist #4).
     * Devuelve (id local de asistencia, mensaje, es tardanza).
     */
    private suspend fun academicFromGate(
        op: Operator, credential: CachedCredential?, code: String, fecha: String, hora: String, capturedAt: String, eventId: String,
    ): Triple<String?, String?, Boolean> {
        val matricula = credential?.matriculaId
        val existing = matricula?.let { db.attendance().find(it, fecha) }
        if (existing != null && existing.syncStatus != SyncStatus.ERROR) {
            return Triple(null, "Ingreso registrado. La asistencia del día ya figura como ${existing.estado.lowercase().replace('_', ' ')}.", false)
        }
        val estado = AttendanceRules.estadoPara(hora)
        val localId = existing?.localUuid ?: newLocalUuid()
        db.attendance().upsert(
            AsistenciaAlumno(
                localUuid = localId, serverId = null, tenantId = op.tenantId, matriculaId = matricula, fecha = fecha,
                horaRegistro = hora, estado = estado, origen = OrigenAsistencia.KIOSCO_PORTERIA, justificada = false,
                observacion = null, updatedAt = capturedAt, capturedAt = capturedAt, syncedAt = null, syncStatus = SyncStatus.PENDING,
            )
        )
        outbox.enqueue(op, EntityType.ATTENDANCE, localId, buildJsonObject {
            put("attendance_local_uuid", localId); put("gate_event_local_uuid", eventId)
            put("codigo_qr_token", code); put("matricula_id", matricula); put("fecha", fecha); put("hora_registro", hora)
            put("estado", estado); put("origen", OrigenAsistencia.KIOSCO_PORTERIA)
        }, capturedAt = capturedAt)
        audit.log(op, "attendance", AuditAction.ATTENDANCE_RECORD, "asistencias_alumnos", localId,
            anterior = null, nuevo = buildJsonObject { put("estado", estado); put("origen", OrigenAsistencia.KIOSCO_PORTERIA); put("hora_registro", hora) })
        if (matricula != null) StudentStatusUpdater(db, audit, outbox, clock).recompute(op, matricula, fecha)
        val tardanza = estado != AttendanceRules.ESTADO_PRESENTE
        return Triple(localId, if (tardanza) "Tardanza (después de las ${AttendanceRules.HORA_LIMITE_PUNTUAL.take(5)})." else "Puntual.", tardanza)
    }

    /**
     * Confirma con `POST /attendance/scan` (servidor = hora oficial y validación final). Sin red o con la sesión
     * vencida, lo local queda pendiente y lo enviará el sync. `null` si no hubo respuesta del servidor.
     */
    suspend fun confirm(result: GateScanResult.Recorded): GateCard? {
        val token = result.confirmToken ?: return null
        return when (val r = apiCall { attendanceApi.scan(ScanRequest(token)) }) {
            is ApiResult.Ok -> {
                val dto = r.value
                val now = clock.isoNow()
                outbox.transaction {
                    db.gate().identify(result.eventId, dto.titular(), dto.detalle(), null, ESTADO_ACTIVA)
                    // El ATTENDANCE de esta lectura ya está en el servidor: no se reenvía.
                    val entity = result.attendanceId ?: result.eventId
                    db.queue().pendingFor(entity, EntityType.ATTENDANCE)?.let {
                        db.queue().mark(it.localUuid, SyncStatus.SYNCED, now, null, null)
                    }
                    result.attendanceId?.let { id ->
                        db.attendance().byLocal(id)?.let { a ->
                            db.attendance().upsert(a.copy(serverId = dto.id, estado = if (dto.estamento == "EST") dto.estado else a.estado,
                                horaRegistro = dto.horaRegistro.take(8), syncStatus = SyncStatus.SYNCED, syncedAt = now))
                        }
                    }
                }
                val tardanza = dto.estado.contains("TARDANZA")
                result.card.copy(
                    titulo = dto.titular() ?: result.card.titulo, detalle = dto.detalle() ?: result.card.detalle,
                    tone = if (tardanza) GateTone.AMBER else GateTone.GREEN,
                    mensaje = when {
                        dto.estamento != "EST" -> "Acceso registrado en el servidor."
                        tardanza -> "Tardanza registrada en el servidor."
                        else -> "Asistencia registrada en el servidor."
                    },
                    pendiente = false,
                )
            }
            is ApiResult.Fail -> when (val f = r.failure) {
                ApiFailure.Network, ApiFailure.Unexpected -> null
                is ApiFailure.Server -> if (f.httpStatus == 401 || f.httpStatus >= 500 || f.httpStatus == 429) null else {
                    // El servidor rechazó la credencial (revocada, vencida, sin matrícula): no hay asistencia válida.
                    val op = session.operator()
                    outbox.transaction {
                        db.gate().identify(result.eventId, null, null, null, "RECHAZADA")
                        val entity = result.attendanceId ?: result.eventId
                        db.queue().pendingFor(entity, EntityType.ATTENDANCE)?.let {
                            db.queue().mark(it.localUuid, SyncStatus.ERROR, null, f.code, null)
                        }
                        result.attendanceId?.let { db.attendance().markSynced(it, null, SyncStatus.ERROR, null) }
                        if (op != null) audit.log(op, MODULO, AuditAction.REVOKE_RECORD, "asistencias_alumnos", result.attendanceId,
                            nuevo = buildJsonObject { put("motivo", f.code); put("gate_event_local_uuid", result.eventId) })
                    }
                    result.card.copy(tone = GateTone.RED, mensaje = f.userMessage, pendiente = false)
                }
            }
        }
    }

    // ── Visitantes (§2.2, §7.3) ────────────────────────────────────────────

    suspend fun lookupDni(dni: String): DniLookupResult {
        if (!DNI.matches(dni)) return DniLookupResult.InvalidDni
        if (session.accessToken == null) return DniLookupResult.Unavailable("Sin conexión")
        return when (val r = apiCall { gateApi.dniLookup(dni) }) {
            is ApiResult.Ok -> DniLookupResult.Verified(r.value)
            is ApiResult.Fail -> when (val f = r.failure) {
                is ApiFailure.Server -> when {
                    f.code == "DNI_NOT_FOUND" -> DniLookupResult.NotFound
                    f.code == "VALIDATION_FAILED" -> DniLookupResult.InvalidDni
                    f.httpStatus == 404 -> DniLookupResult.Unavailable("La consulta RENIEC aún no está habilitada en el servidor.")
                    else -> DniLookupResult.Unavailable(f.userMessage)
                }
                else -> DniLookupResult.Unavailable(f.userMessage)
            }
        }
    }

    /** Registra el ingreso de un visitante. [lookup] decide `estado_verificacion` y el método. */
    suspend fun registerVisitor(form: VisitorForm, lookup: DniLookupResult): Result<String> {
        if (!DNI.matches(form.dni)) return Result.failure(IllegalArgumentException("El DNI debe tener 8 dígitos."))
        val nombre = (lookup as? DniLookupResult.Verified)?.data?.nombreCompleto ?: form.nombresCompletos.trim()
        if (nombre.length < 3) return Result.failure(IllegalArgumentException("Ingresa los nombres del visitante."))
        if (form.motivoVisita.trim().length < 3) return Result.failure(IllegalArgumentException("Indica el motivo de la visita."))
        val op = session.operator() ?: return Result.failure(IllegalStateException("Inicia sesión."))

        val (metodo, verificacion) = when (lookup) {
            is DniLookupResult.Verified -> MetodoVerificacion.DNI_RENIEC to EstadoVerificacion.VERIFICADO_RENIEC
            DniLookupResult.NotFound -> MetodoVerificacion.MANUAL to EstadoVerificacion.VERIFICACION_FALLIDA
            else -> MetodoVerificacion.DNI_OFFLINE to EstadoVerificacion.PENDIENTE_OFFLINE
        }
        val eventId = newLocalUuid()
        val visitorId = newLocalUuid()
        val capturedAt = clock.isoNow()
        val hora = clock.hourNow()
        val fecha = clock.today()
        val ultimos4 = form.dni.takeLast(4)
        outbox.transaction {
            db.gate().insertEvent(
                FlujoPuerta(
                    localUuid = eventId, id = null, tenantId = op.tenantId, tipoPersona = "EXTERNO", personaId = null,
                    titular = nombre, detalle = form.motivoVisita.trim(), tipoEvento = TipoEvento.INGRESO, metodoVerificacion = metodo,
                    fecha = fecha, horaRegistro = hora, puerta = form.puerta, documentoUltimos4 = ultimos4, deviceId = outbox.deviceId,
                    operadorId = op.userId, capturedAt = capturedAt, syncedAt = null, syncStatus = SyncStatus.PENDING, validacion = verificacion,
                )
            )
            db.gate().insertVisitor(
                VisitanteExterno(
                    localUuid = visitorId, tenantId = op.tenantId, flujoPuertaLocalUuid = eventId, dniCifrado = cipher.encrypt(form.dni),
                    dniHashLocal = sha256Hex("${op.tenantId}:${form.dni}"), dniUltimos4 = ultimos4, nombresCompletos = nombre,
                    motivoVisita = form.motivoVisita.trim(), personaAutoriza = form.personaAutoriza?.trim()?.ifBlank { null },
                    areaDestino = form.areaDestino?.trim()?.ifBlank { null }, estadoVerificacion = verificacion, horaIngreso = hora,
                    horaSalida = null, operadorId = op.userId, capturedAt = capturedAt, syncedAt = null, syncStatus = SyncStatus.PENDING,
                )
            )
            outbox.enqueue(op, EntityType.GATE_EVENT, eventId, gateEventPayload(eventId, metodo, TipoEvento.INGRESO, fecha, hora, form.puerta, op, capturedAt), capturedAt = capturedAt)
            outbox.enqueue(op, EntityType.VISITOR, visitorId, buildJsonObject {
                put("local_uuid", visitorId); put("flujo_puerta_local_uuid", eventId)
                // El DNI viaja por TLS dentro del sobre (cifrado en el teléfono); el Worker calcula el `dni_hash` (HMAC).
                put("dni", form.dni); put("dni_ultimos4", ultimos4); put("nombres_completos", nombre)
                put("motivo_visita", form.motivoVisita.trim()); put("persona_autoriza", form.personaAutoriza?.trim())
                put("area_destino", form.areaDestino?.trim()); put("estado_verificacion", verificacion)
                put("hora_ingreso", hora); put("operador_id", op.userId); put("captured_at", capturedAt)
            }, capturedAt = capturedAt)
            audit.log(op, MODULO, AuditAction.GATE_VISITOR_DNI_CHECK, "visitantes_externos", visitorId, nuevo = buildJsonObject {
                put("local_uuid", visitorId); put("dni_ultimos4", ultimos4); put("estado_verificacion", verificacion)
                put("motivo_visita", form.motivoVisita.trim())
            })
        }
        onCaptured()
        return Result.success(visitorId)
    }

    /** Salida de un visitante: evento SALIDA + `hora_salida`. */
    suspend fun registerVisitorExit(visitorLocalUuid: String): Boolean {
        val op = session.operator() ?: return false
        val visitor = db.gate().visitor(visitorLocalUuid) ?: return false
        if (visitor.horaSalida != null) return false
        val eventId = newLocalUuid()
        val capturedAt = clock.isoNow()
        val hora = clock.hourNow()
        val fecha = clock.today()
        val metodo = if (visitor.estadoVerificacion == EstadoVerificacion.VERIFICADO_RENIEC) MetodoVerificacion.DNI_RENIEC else MetodoVerificacion.DNI_OFFLINE
        outbox.transaction {
            db.gate().insertEvent(
                FlujoPuerta(
                    localUuid = eventId, id = null, tenantId = op.tenantId, tipoPersona = "EXTERNO", personaId = null,
                    titular = visitor.nombresCompletos, detalle = visitor.motivoVisita, tipoEvento = TipoEvento.SALIDA,
                    metodoVerificacion = metodo, fecha = fecha, horaRegistro = hora, puerta = PUERTA_PRINCIPAL,
                    documentoUltimos4 = visitor.dniUltimos4, deviceId = outbox.deviceId, operadorId = op.userId,
                    capturedAt = capturedAt, syncedAt = null, syncStatus = SyncStatus.PENDING, validacion = visitor.estadoVerificacion,
                )
            )
            db.gate().setVisitorExit(visitorLocalUuid, hora)
            outbox.enqueue(op, EntityType.GATE_EVENT, eventId, gateEventPayload(eventId, metodo, TipoEvento.SALIDA, fecha, hora, PUERTA_PRINCIPAL, op, capturedAt), capturedAt = capturedAt)
            outbox.enqueue(op, EntityType.VISITOR, visitorLocalUuid, buildJsonObject {
                put("local_uuid", visitorLocalUuid); put("hora_salida", hora); put("flujo_puerta_salida_local_uuid", eventId)
            }, capturedAt = capturedAt, versionLock = 2)
        }
        onCaptured()
        return true
    }

    private fun gateEventPayload(id: String, metodo: String, tipo: String, fecha: String, hora: String, puerta: String, op: Operator, capturedAt: String): JsonObject =
        buildJsonObject {
            put("local_uuid", id); put("tipo_persona", "EXTERNO"); put("tipo_evento", tipo); put("metodo_verificacion", metodo)
            put("fecha", fecha); put("hora_registro", hora); put("puerta", puerta); put("device_id", outbox.deviceId)
            put("operador_id", op.userId); put("captured_at", capturedAt)
        }

    private fun card(titulo: String, detalle: String?, tipo: String, tone: GateTone, mensaje: String, hora: String = clock.hourNow(), pendiente: Boolean = false) =
        GateCard(titulo, detalle, hora, tipo, tone, mensaje, pendiente)

    companion object {
        const val MODULO = "gate"
        const val ESTADO_ACTIVA = "ACTIVA"
        val DNI = Regex("^\\d{8}$")

        fun motivoRechazo(estado: String) = when (estado) {
            "REVOKED" -> "Credencial revocada. No permitir el ingreso; derivar a secretaría."
            "EXPIRED" -> "Credencial vencida."
            else -> "Credencial inactiva (matrícula retirada o carné anulado)."
        }

        fun titularPorEstamento(e: QrPayload.Estamento) = when (e) {
            QrPayload.Estamento.EST -> "Estudiante"
            QrPayload.Estamento.ADM -> "Personal institucional"
            QrPayload.Estamento.PRA -> "Practicante"
        }

        private fun ScanResponseDto.titular() = if (estamento == "EST") estudianteNombre else titularNombre

        private fun ScanResponseDto.detalle(): String? =
            if (estamento == "EST") nivel?.let { n -> grado?.let { gradoSeccionTexto(n, it, seccion) } }
            else cargo ?: if (estamento == "PRA") "Practicante" else "Personal institucional"
    }
}
