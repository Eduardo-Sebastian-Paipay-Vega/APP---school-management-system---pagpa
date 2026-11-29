package com.pagpa.escolar.data.sync

import com.pagpa.escolar.data.attendance.AttendanceConflictResolver
import com.pagpa.escolar.data.attendance.AttendanceSnapshot
import com.pagpa.escolar.data.attendance.ConflictDecision
import com.pagpa.escolar.data.attendance.AttendanceApi
import com.pagpa.escolar.data.attendance.EstadoAlumno
import com.pagpa.escolar.data.attendance.QrPayload
import com.pagpa.escolar.data.attendance.SyncBatchRequest
import com.pagpa.escolar.data.attendance.SyncItemDto
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.local.AsistenciaAlumno
import com.pagpa.escolar.data.local.CachedCredential
import com.pagpa.escolar.data.local.CachedSection
import com.pagpa.escolar.data.local.CachedStudent
import com.pagpa.escolar.data.local.EntityType
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.local.Outbox
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.local.SyncMeta
import com.pagpa.escolar.data.local.SyncQueueItem
import com.pagpa.escolar.data.local.SyncStatus
import com.pagpa.escolar.data.local.operator
import com.pagpa.escolar.data.local.sha256Hex
import com.pagpa.escolar.data.network.ApiFailure
import com.pagpa.escolar.data.network.ApiResult
import com.pagpa.escolar.data.network.PagpaJson
import com.pagpa.escolar.data.network.apiCall
import com.pagpa.escolar.data.remote.AcademicsApi
import com.pagpa.escolar.data.remote.AttendanceRecordsApi
import com.pagpa.escolar.data.remote.EnrollmentDto
import com.pagpa.escolar.data.remote.EnrollmentStatusRequest
import com.pagpa.escolar.data.remote.JustifyRequest
import com.pagpa.escolar.data.remote.SectionDto
import com.pagpa.escolar.data.remote.SyncApi
import com.pagpa.escolar.data.remote.SyncEnvelope
import com.pagpa.escolar.data.remote.SyncPushRequest
import com.pagpa.escolar.data.remote.SyncPushResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Resultado de una pasada de sincronización (para el indicador de la UI). */
sealed interface SyncReport {
    data object NotSignedIn : SyncReport
    data object Offline : SyncReport
    /** La sesión del servidor venció: hay que entrar con la contraseña para enviar lo pendiente. */
    data object NeedsLogin : SyncReport
    data class Done(
        val synced: Int,
        val conflicts: Int,
        val errors: Int,
        /** Siguen en cola porque la Web aún no publica su endpoint (nunca se descartan). */
        val waitingForWeb: Int,
        val pulled: Boolean,
    ) : SyncReport
}

/**
 * Motor de sincronización bidireccional (contrato §3.3–§3.4).
 *
 * PUSH: lee `sync_queue` pendiente de la cuenta en orden de `captured_at`, intenta `POST /sync/push` (lotes de
 * [PUSH_BATCH]) y, si el Worker todavía no lo tiene (404/405), usa los endpoints reales equivalentes:
 * ATTENDANCE → `/attendance/sync-batch`, JUSTIFICATION → `PATCH /attendance/:id/justify`, STUDENT_STATUS de
 * traslado → `PATCH /academics/enrollments/:id/status`. El resto queda `pending` con [WAITING_FOR_WEB].
 *
 * PULL: `GET /sync/pull` o, en su defecto, `GET /academics/sections` + `GET /academics/enrollments`.
 *
 * PURGA: solo `synced` con más de 7 días (§3.4).
 */
class SyncEngine(
    private val db: PagpaDatabase,
    private val outbox: Outbox,
    private val session: SessionManager,
    private val syncApi: SyncApi,
    private val attendanceApi: AttendanceApi,
    private val recordsApi: AttendanceRecordsApi,
    private val academicsApi: AcademicsApi,
    private val clock: LocalClock,
    /** Renueva el access token con la cookie guardada (sesión abierta con PIN sin red). */
    private val refreshSession: suspend () -> ApiResult<*>,
) {
    private val mutex = Mutex()
    private var pushEndpointMissing = false
    private var pullEndpointMissing = false

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _lastReport = MutableStateFlow<SyncReport?>(null)
    val lastReport: StateFlow<SyncReport?> = _lastReport.asStateFlow()

    fun pendingCount(userId: String): Flow<Int> = db.queue().pendingCount(userId)
    fun attentionCount(userId: String): Flow<Int> = db.queue().attentionCount(userId)
    fun waitingForWebCount(userId: String): Flow<Int> = db.queue().pendingWithError(userId, WAITING_FOR_WEB)

    /** Sube lo pendiente, descarga deltas y purga. Seguro de llamar varias veces (serializado). */
    suspend fun syncNow(pull: Boolean = true): SyncReport = mutex.withLock {
        _running.value = true
        try {
            run(pull).also { _lastReport.value = it }
        } finally {
            _running.value = false
        }
    }

    private suspend fun run(pull: Boolean): SyncReport {
        if (session.operator() == null) return SyncReport.NotSignedIn
        if (session.accessToken == null) {
            when (val r = refreshSession()) {
                is ApiResult.Ok -> Unit
                is ApiResult.Fail -> return if (r.failure is ApiFailure.Server) SyncReport.NeedsLogin else SyncReport.Offline
            }
        }
        val op = session.operator() ?: return SyncReport.NotSignedIn
        val counter = Counter()
        val pushed = push(op.userId, op.tenantId, counter)
        if (pushed is Step.Stop) return pushed.report
        val pulled = if (pull) pullCatalog(op.tenantId) else false
        db.queue().purgeSynced(clock.isoDaysAgo(RETENTION_DAYS))
        return SyncReport.Done(counter.synced, counter.conflicts, counter.errors, counter.waiting, pulled)
    }

    // ── PUSH ──────────────────────────────────────────────────────────────

    private class Counter { var synced = 0; var conflicts = 0; var errors = 0; var waiting = 0 }

    private sealed interface Step {
        data object Continue : Step
        data class Stop(val report: SyncReport) : Step
    }

    private suspend fun push(userId: String, tenantId: String, counter: Counter): Step {
        // Se procesa por páginas; lo que queda pendiente por esperar a la Web no se vuelve a leer en esta pasada.
        val skip = mutableSetOf<String>()
        while (true) {
            val page = db.queue().pending(userId, tenantId, PAGE).filterNot { it.localUuid in skip }
            if (page.isEmpty()) return Step.Continue
            val step = if (!pushEndpointMissing) pushStandard(page, counter, skip) else Step.Continue
            if (step is Step.Stop) return step
            if (pushEndpointMissing) {
                val legacy = pushLegacy(page.filter { it.localUuid !in skip && stillPending(it) }, counter, skip)
                if (legacy is Step.Stop) return legacy
            }
            if (page.size < PAGE) return Step.Continue
        }
    }

    private suspend fun stillPending(item: SyncQueueItem) = db.queue().get(item.localUuid)?.syncStatus == SyncStatus.PENDING

    /** `POST /sync/push` (§3.3). */
    private suspend fun pushStandard(page: List<SyncQueueItem>, counter: Counter, skip: MutableSet<String>): Step {
        for (chunk in page.chunked(PUSH_BATCH)) {
            val envelopes = chunk.mapNotNull { item ->
                val payload = outbox.decodePayload(item)
                if (payload == null) {
                    // Clave del Keystore rotada: el dato es ilegible. Se marca error (nunca se borra).
                    db.queue().mark(item.localUuid, SyncStatus.ERROR, null, "PAYLOAD_UNREADABLE", null)
                    counter.errors++
                    null
                } else {
                    SyncEnvelope(item.localUuid, item.deviceId, item.idOperador, item.capturedAt,
                        versionLock = item.versionLock, entityType = item.entityType, payload = payload)
                }
            }
            if (envelopes.isEmpty()) continue
            when (val r = apiCall { syncApi.push(SyncPushRequest(outbox.deviceId, envelopes)) }) {
                is ApiResult.Ok -> applyPushResults(parseResults(r.value), chunk, counter, skip)
                is ApiResult.Fail -> when (val f = r.failure) {
                    ApiFailure.Network -> return Step.Stop(SyncReport.Offline)
                    is ApiFailure.Server -> when (f.httpStatus) {
                        404, 405, 501 -> { pushEndpointMissing = true; return Step.Continue }
                        401 -> return Step.Stop(SyncReport.NeedsLogin)
                        else -> {
                            chunk.forEach { db.queue().keepPending(it.localUuid, f.code) }
                            chunk.forEach { skip += it.localUuid }
                        }
                    }
                    ApiFailure.Unexpected -> chunk.forEach { skip += it.localUuid }
                }
            }
        }
        return Step.Continue
    }

    private fun parseResults(data: JsonElement): List<SyncPushResult> {
        val array = when (data) {
            is JsonArray -> data
            is JsonObject -> data["results"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return runCatching { PagpaJson.decodeFromJsonElement(ListSerializer(SyncPushResult.serializer()), array) }.getOrDefault(emptyList())
    }

    private suspend fun applyPushResults(results: List<SyncPushResult>, chunk: List<SyncQueueItem>, counter: Counter, skip: MutableSet<String>) {
        val byId = chunk.associateBy { it.localUuid }
        for (res in results) {
            val item = byId[res.localUuid] ?: continue
            val syncedAt = res.syncedAt ?: clock.isoNow()
            when (res.syncStatus) {
                SyncStatus.SYNCED -> { markEntitySynced(item, res.serverRecord, syncedAt); counter.synced++ }
                SyncStatus.CONFLICT -> {
                    applyServerRecord(item, res.serverRecord)
                    db.queue().mark(item.localUuid, SyncStatus.CONFLICT, syncedAt, res.reason ?: res.errorCode,
                        res.serverRecord?.toString())
                    counter.conflicts++
                }
                else -> {
                    db.queue().mark(item.localUuid, SyncStatus.ERROR, null, res.errorCode ?: res.reason, res.serverRecord?.toString())
                    markEntity(item, SyncStatus.ERROR, null)
                    counter.errors++
                }
            }
        }
        // Lo que el servidor no respondió sigue pendiente para la próxima pasada.
        chunk.filter { c -> results.none { it.localUuid == c.localUuid } }.forEach { skip += it.localUuid }
    }

    /** Fallback con endpoints reales mientras `/sync/push` no exista. */
    private suspend fun pushLegacy(page: List<SyncQueueItem>, counter: Counter, skip: MutableSet<String>): Step {
        val attendance = mutableListOf<Pair<SyncQueueItem, JsonObject>>()
        for (item in page) {
            val payload = outbox.decodePayload(item)
            if (payload == null) {
                db.queue().mark(item.localUuid, SyncStatus.ERROR, null, "PAYLOAD_UNREADABLE", null)
                counter.errors++
                continue
            }
            when (item.entityType) {
                EntityType.ATTENDANCE -> attendance += item to payload
                EntityType.JUSTIFICATION -> {
                    // Requiere que el registro ya exista en el servidor: primero se envía la asistencia del lote.
                    val step = flushAttendance(attendance, counter, skip)
                    if (step is Step.Stop) return step
                    attendance.clear()
                    val s = pushJustification(item, payload, counter, skip)
                    if (s is Step.Stop) return s
                }
                EntityType.STUDENT_STATUS -> {
                    val s = pushStudentStatus(item, payload, counter, skip)
                    if (s is Step.Stop) return s
                }
                else -> {
                    db.queue().keepPending(item.localUuid, WAITING_FOR_WEB)
                    skip += item.localUuid
                    counter.waiting++
                }
            }
        }
        return flushAttendance(attendance, counter, skip)
    }

    /** `POST /attendance/sync-batch` (real): idempotente por (matrícula, fecha) en D1. */
    private suspend fun flushAttendance(items: List<Pair<SyncQueueItem, JsonObject>>, counter: Counter, skip: MutableSet<String>): Step {
        if (items.isEmpty()) return Step.Continue
        val sendable = mutableListOf<Pair<SyncQueueItem, SyncItemDto>>()
        for ((item, p) in items) {
            val token = p.str("codigo_qr_token")
            val matricula = p.str("matricula_id")
            if (token == null && matricula == null) {
                db.queue().mark(item.localUuid, SyncStatus.ERROR, null, "SIN_IDENTIFICADOR", null)
                counter.errors++
                continue
            }
            val fecha = p.str("fecha")
            val estado = p.str("estado")
            if (fecha == null || estado == null) {
                db.queue().mark(item.localUuid, SyncStatus.ERROR, null, "PAYLOAD_INCOMPLETO", null)
                counter.errors++
                continue
            }
            if (resolveAgainstServer(item, p, counter)) continue
            sendable += item to SyncItemDto(
                codigoQrToken = token,
                matriculaId = matricula,
                fecha = fecha,
                horaRegistro = p.str("hora_registro") ?: clock.hourNow(),
                estado = estado,
                origen = p.str("origen") ?: "KIOSCO_PORTERIA",
                observacion = p.str("observacion")?.take(300),
            )
        }
        for (chunk in sendable.chunked(LEGACY_BATCH)) {
            when (val r = apiCall { attendanceApi.syncBatch(SyncBatchRequest(chunk.map { it.second })) }) {
                is ApiResult.Ok -> {
                    val now = clock.isoNow()
                    chunk.forEachIndexed { i, (item, _) ->
                        val det = r.value.detalles.firstOrNull { it.index == i }
                        if (det?.status == "SYNCED") {
                            markEntitySynced(item, det.id?.let { JsonObject(mapOf("id" to JsonPrimitive(it))) }, now)
                            counter.synced++
                        } else {
                            // El servidor lo omitió: carné revocado, vencido o sin matrícula activa.
                            db.queue().mark(item.localUuid, SyncStatus.ERROR, null, "SKIPPED_BY_SERVER", null)
                            markEntity(item, SyncStatus.ERROR, null)
                            counter.errors++
                        }
                    }
                }
                is ApiResult.Fail -> when (val f = r.failure) {
                    ApiFailure.Network -> return Step.Stop(SyncReport.Offline)
                    is ApiFailure.Server -> if (f.httpStatus == 401) return Step.Stop(SyncReport.NeedsLogin) else {
                        chunk.forEach { (item, _) -> db.queue().keepPending(item.localUuid, f.code); skip += item.localUuid }
                    }
                    ApiFailure.Unexpected -> chunk.forEach { (item, _) -> skip += item.localUuid }
                }
            }
        }
        return Step.Continue
    }

    /**
     * Antes de subir una asistencia automática se compara con lo último descargado del servidor (Regla 1 y 2, §3.4).
     * `true` si la nube gana y el envío se cancela (la cola queda en `conflict`).
     */
    private suspend fun resolveAgainstServer(item: SyncQueueItem, p: JsonObject, counter: Counter): Boolean {
        val local = db.attendance().byLocal(item.entityLocalUuid) ?: return false
        val server = local.serverSnapshot() ?: return false
        val decision = AttendanceConflictResolver.resolve(local.snapshot(), item.capturedAt, server)
        if (decision is ConflictDecision.TakeServer && decision.conflict) {
            db.queue().mark(item.localUuid, SyncStatus.CONFLICT, clock.isoNow(), decision.reason, null)
            counter.conflicts++
            return true
        }
        return false
    }

    private suspend fun pushJustification(item: SyncQueueItem, p: JsonObject, counter: Counter, skip: MutableSet<String>): Step {
        val serverId = p.str("server_id") ?: db.attendance().byLocal(item.entityLocalUuid)?.serverId
        if (serverId == null) {
            // La asistencia original aún no tiene id del servidor: se reintenta en la próxima pasada.
            db.queue().keepPending(item.localUuid, "ESPERA_REGISTRO_ORIGINAL")
            skip += item.localUuid
            return Step.Continue
        }
        val estado = p.str("estado")
        if (estado == null) {
            db.queue().mark(item.localUuid, SyncStatus.ERROR, null, "PAYLOAD_INCOMPLETO", null)
            counter.errors++
            return Step.Continue
        }
        val body = JustifyRequest(estado, p.str("observacion")?.take(500) ?: "Justificado desde la app móvil")
        return when (val r = apiCall { recordsApi.justify(serverId, body) }) {
            is ApiResult.Ok -> { markEntitySynced(item, r.value, clock.isoNow()); counter.synced++; Step.Continue }
            is ApiResult.Fail -> handleSingleFailure(item, r.failure, counter, skip)
        }
    }

    private suspend fun pushStudentStatus(item: SyncQueueItem, p: JsonObject, counter: Counter, skip: MutableSet<String>): Step {
        val estadoMatricula = p.str("estado_matricula")
        val matricula = p.str("matricula_id")
        // Solo el traslado/retiro tiene endpoint real hoy; el resto de estados espera `estado_asistencia` en D1.
        if (estadoMatricula == null || matricula == null || p["sync_enrollment"]?.jsonPrimitive?.booleanOrNull != true) {
            db.queue().keepPending(item.localUuid, WAITING_FOR_WEB)
            skip += item.localUuid
            counter.waiting++
            return Step.Continue
        }
        val body = EnrollmentStatusRequest(estadoMatricula, p.str("motivo"))
        return when (val r = apiCall { academicsApi.updateStatus(matricula, body) }) {
            is ApiResult.Ok -> {
                // El cambio de matrícula ya está en D1; el de `estado_asistencia` sigue esperando a la Web.
                db.queue().keepPending(item.localUuid, WAITING_FOR_WEB)
                outbox.transaction {
                    db.queue().replacePayload(item.localUuid, outbox.encodePayload(JsonObject(p - "sync_enrollment")))
                }
                skip += item.localUuid
                counter.synced++
                Step.Continue
            }
            is ApiResult.Fail -> handleSingleFailure(item, r.failure, counter, skip)
        }
    }

    private suspend fun handleSingleFailure(item: SyncQueueItem, f: ApiFailure, counter: Counter, skip: MutableSet<String>): Step = when (f) {
        ApiFailure.Network -> Step.Stop(SyncReport.Offline)
        is ApiFailure.Server -> when {
            f.httpStatus == 401 -> Step.Stop(SyncReport.NeedsLogin)
            f.httpStatus in 400..499 && f.httpStatus != 429 -> {
                db.queue().mark(item.localUuid, SyncStatus.ERROR, null, f.code, null)
                markEntity(item, SyncStatus.ERROR, null)
                counter.errors++
                Step.Continue
            }
            else -> { db.queue().keepPending(item.localUuid, f.code); skip += item.localUuid; Step.Continue }
        }
        ApiFailure.Unexpected -> { skip += item.localUuid; Step.Continue }
    }

    private suspend fun markEntitySynced(item: SyncQueueItem, serverRecord: JsonObject?, syncedAt: String) {
        outbox.transaction {
            db.queue().mark(item.localUuid, SyncStatus.SYNCED, syncedAt, null, serverRecord?.toString())
            markEntity(item, SyncStatus.SYNCED, syncedAt, serverRecord?.str("id"))
        }
    }

    private suspend fun markEntity(item: SyncQueueItem, status: String, syncedAt: String?, serverId: String? = null) {
        when (item.entityType) {
            EntityType.ATTENDANCE, EntityType.JUSTIFICATION -> db.attendance().byLocal(item.entityLocalUuid)?.let {
                db.attendance().markSynced(it.localUuid, serverId ?: it.serverId, status, syncedAt)
            }
            EntityType.GATE_EVENT -> db.gate().markEvent(item.entityLocalUuid, status, syncedAt)
            EntityType.VISITOR -> db.gate().markVisitor(item.entityLocalUuid, status, syncedAt)
            EntityType.STUDENT_OBSERVATION -> db.observations().mark(item.entityLocalUuid, serverId, status, syncedAt)
            EntityType.AUDIT_LOG -> db.audit().mark(item.entityLocalUuid, status, syncedAt)
        }
    }

    /** Conflicto: la copia local de la asistencia pasa a ser la del servidor; `flujo_puerta` no se toca. */
    private suspend fun applyServerRecord(item: SyncQueueItem, record: JsonObject?) {
        if (record == null) return
        if (item.entityType != EntityType.ATTENDANCE && item.entityType != EntityType.JUSTIFICATION) return
        val local = db.attendance().byLocal(item.entityLocalUuid) ?: return
        db.attendance().upsert(
            local.copy(
                serverId = record.str("id") ?: local.serverId,
                estado = record.str("estado") ?: local.estado,
                origen = record.str("origen") ?: local.origen,
                justificada = record["justificada"]?.jsonPrimitive?.let { it.booleanOrNull ?: (it.contentOrNull == "1") } ?: local.justificada,
                observacion = record.str("observacion") ?: local.observacion,
                horaRegistro = record.str("hora_registro") ?: local.horaRegistro,
                updatedAt = record.str("updated_at") ?: clock.isoNow(),
                syncStatus = SyncStatus.CONFLICT,
                syncedAt = clock.isoNow(),
            )
        )
    }

    // ── PULL ──────────────────────────────────────────────────────────────

    /** Descarga padrón, secciones y credenciales QR activas. `true` si se actualizó la caché. */
    suspend fun pullCatalog(tenantId: String): Boolean {
        val since = db.meta().get(KEY_LAST_PULL)
        val scope = session.activeRole ?: "ALL"
        if (!pullEndpointMissing) {
            when (val r = apiCall { syncApi.pull(since, scope) }) {
                is ApiResult.Ok -> {
                    storeCatalog(tenantId, r.value.sections, r.value.enrollments, full = since == null)
                    db.meta().put(SyncMeta(KEY_LAST_PULL, r.value.serverTime ?: clock.isoNow()))
                    return true
                }
                is ApiResult.Fail -> {
                    val f = r.failure
                    if (f is ApiFailure.Server && f.httpStatus in setOf(404, 405, 501)) pullEndpointMissing = true else return false
                }
            }
        }
        val sections = (apiCall { academicsApi.sections() } as? ApiResult.Ok)?.value ?: return false
        val enrollments = (apiCall { academicsApi.enrollments() } as? ApiResult.Ok)?.value ?: return false
        storeCatalog(tenantId, sections, enrollments, full = true)
        db.meta().put(SyncMeta(KEY_LAST_PULL, clock.isoNow()))
        return true
    }

    private suspend fun storeCatalog(tenantId: String, sections: List<SectionDto>, enrollments: List<EnrollmentDto>, full: Boolean) {
        val now = clock.isoNow()
        outbox.transaction {
            db.catalog().upsertSections(sections.map { it.toCached(tenantId, now) })
            val students = enrollments.map { e ->
                val current = db.catalog().student(e.id)
                e.toCached(tenantId, now, current)
            }
            db.catalog().upsertStudents(students)
            val credentials = enrollments.mapNotNull { e -> e.toCredential(tenantId, now) }
            db.catalog().upsertCredentials(credentials)
            if (full) {
                // Listado completo: lo que ya no viene (otra carga lectiva, matrícula de otro año) se retira de la caché.
                if (sections.isNotEmpty()) db.catalog().pruneSections(tenantId, sections.map { it.id })
                if (enrollments.isNotEmpty()) db.catalog().pruneStudents(tenantId, enrollments.map { it.id })
                if (credentials.isNotEmpty()) db.catalog().pruneStudentCredentials(tenantId, credentials.map { it.tokenHash })
            }
        }
    }

    /** Asistencia del día de una sección desde el servidor, aplicando las reglas de conflicto (§3.4). */
    suspend fun pullAttendance(tenantId: String, seccionId: String, fecha: String): Boolean {
        val rows = (apiCall { recordsApi.records(fecha = fecha, seccionId = seccionId) } as? ApiResult.Ok)?.value ?: return false
        outbox.transaction {
            for (r in rows) {
                val server = AttendanceSnapshot(r.estado, r.origen, r.justificada, r.horaRegistro, updatedAt = null)
                val local = db.attendance().find(r.matriculaId, r.fecha)
                val take = when {
                    local == null || local.syncStatus != SyncStatus.PENDING -> true
                    else -> {
                        val pending = db.queue().pendingFor(local.localUuid, EntityType.ATTENDANCE)
                        val decision = AttendanceConflictResolver.resolve(local.snapshot(), local.capturedAt, server)
                        if (decision is ConflictDecision.TakeServer) {
                            if (decision.conflict && pending != null) {
                                db.queue().mark(pending.localUuid, SyncStatus.CONFLICT, clock.isoNow(), decision.reason, null)
                            } else if (pending != null) {
                                db.queue().mark(pending.localUuid, SyncStatus.SYNCED, clock.isoNow(), "SERVER_NEWER", null)
                            }
                            true
                        } else false
                    }
                }
                if (take) {
                    db.attendance().upsert(
                        AsistenciaAlumno(
                            localUuid = local?.localUuid ?: "srv-${r.id}", serverId = r.id, tenantId = tenantId,
                            matriculaId = r.matriculaId, fecha = r.fecha, horaRegistro = r.horaRegistro?.take(8), estado = r.estado,
                            origen = r.origen, justificada = r.justificada, observacion = r.observacion,
                            updatedAt = clock.isoNow(), capturedAt = local?.capturedAt ?: clock.isoNow(),
                            syncedAt = clock.isoNow(), syncStatus = SyncStatus.SYNCED,
                        )
                    )
                } else if (local != null && local.serverId == null) {
                    db.attendance().markSynced(local.localUuid, r.id, local.syncStatus, local.syncedAt)
                }
            }
        }
        return true
    }

    companion object {
        /** Máximo de registros por `POST /sync/push` (§3.3). */
        const val PUSH_BATCH = 200
        /** El fallback `/attendance/sync-batch` admite 500; se usa 200 para no exceder el tiempo de CPU del Worker. */
        const val LEGACY_BATCH = 200
        private const val PAGE = 400
        const val RETENTION_DAYS = 7L
        /** Marca de los registros que esperan que la Web publique su endpoint. */
        const val WAITING_FOR_WEB = "ENDPOINT_PENDIENTE_WEB"
        private const val KEY_LAST_PULL = "last_pull_at"
    }
}

// ── Mapeos ───────────────────────────────────────────────────────────────

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun AsistenciaAlumno.snapshot() = AttendanceSnapshot(estado, origen, justificada, horaRegistro, updatedAt)

/** Última versión conocida del servidor para este registro (si ya se había sincronizado alguna vez). */
private fun AsistenciaAlumno.serverSnapshot() =
    if (serverId != null && syncedAt != null && syncStatus != SyncStatus.PENDING) {
        AttendanceSnapshot(estado, origen, justificada, horaRegistro, syncedAt)
    } else null


internal fun SectionDto.toCached(tenantId: String, now: String) = CachedSection(
    id = id, tenantId = tenantId, anioLectivoId = anioLectivoId, nivel = nivel, grado = grado, seccion = seccion,
    aforoMaximo = aforoMaximo, tutorId = tutorId,
    tutorNombre = listOfNotNull(tutorNombres, tutorApellido).joinToString(" ").ifBlank { null },
    matriculadosActivos = matriculadosActivos, refreshedAt = now,
)

internal fun EnrollmentDto.toCached(tenantId: String, now: String, current: CachedStudent?): CachedStudent {
    val retirado = estado == "TRASLADADO" || estado == "RETIRADO"
    val estadoAsistencia = when {
        retirado -> EstadoAlumno.TRASLADADO
        estadoAsistencia != null -> estadoAsistencia
        current != null && current.estadoAsistencia != EstadoAlumno.TRASLADADO -> current.estadoAsistencia
        else -> EstadoAlumno.ACTIVO
    }
    return CachedStudent(
        matriculaId = id, tenantId = tenantId, estudianteId = estudianteId, seccionId = seccionId, anioLectivoId = anioLectivoId,
        nivel = nivel, grado = grado, seccion = seccion, nombres = nombres, apellidoPaterno = apellidoPaterno,
        apellidoMaterno = apellidoMaterno, tipoDocumento = tipoDocumento, documentoUltimos4 = documentoUltimos4,
        codigoSiagie = codigoSiagie, fotoUrl = fotoUrl, estadoMatricula = estado, estadoAsistencia = estadoAsistencia,
        estadoMotivo = current?.estadoMotivo, carneActivo = carneActivo == true, refreshedAt = now,
    )
}

/** Credencial EST derivada del padrón. Solo se guarda el hash del token. */
internal fun EnrollmentDto.toCredential(tenantId: String, now: String): CachedCredential? {
    val raw = codigoQrToken ?: return null
    val token = QrPayload.parse(raw)?.token ?: raw
    val activa = carneActivo == true && estado != "RETIRADO" && estado != "TRASLADADO"
    return CachedCredential(
        tokenHash = sha256Hex(token), tenantId = tenantId, estamento = "EST", personaId = estudianteId, matriculaId = id,
        titular = "$apellidoPaterno ${apellidoMaterno.orEmpty()}, $nombres".replace("  ", " "),
        detalle = gradoSeccionTexto(nivel, grado, seccion), estado = if (activa) "ACTIVA" else "INACTIVE", refreshedAt = now,
    )
}

/** Igual que `formatGradoSeccion` del kiosco web. */
fun gradoSeccionTexto(nivel: String, grado: Int, seccion: String?): String {
    val s = seccion?.let { " \"$it\"" }.orEmpty()
    return when (nivel) {
        "INICIAL" -> "Inicial $grado años$s"
        "SECUNDARIA" -> "$grado.° Secundaria$s"
        else -> "$grado.° Primaria$s"
    }
}
