package com.pagpa.escolar.data.audit

import com.pagpa.escolar.data.auth.AuthAudit
import com.pagpa.escolar.data.auth.AuthUser
import com.pagpa.escolar.data.local.EntityType
import com.pagpa.escolar.data.local.LocalAuditLog
import com.pagpa.escolar.data.local.LocalClock
import com.pagpa.escolar.data.local.Operator
import com.pagpa.escolar.data.local.Outbox
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.local.SyncStatus
import com.pagpa.escolar.data.local.newLocalUuid
import com.pagpa.escolar.data.network.PagpaJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Acciones críticas obligatorias (§4.2). */
object AuditAction {
    const val MOBILE_LOGIN = AuthAudit.LOGIN
    const val SESSION_UNLOCK = AuthAudit.UNLOCK
    const val MOBILE_LOGOUT = AuthAudit.LOGOUT
    const val GATE_QR_SCAN = "GATE_QR_SCAN"
    const val GATE_VISITOR_DNI_CHECK = "GATE_VISITOR_DNI_CHECK"
    const val ATTENDANCE_RECORD = "ATTENDANCE_RECORD"
    const val JUSTIFY_ATTENDANCE = "JUSTIFY_ATTENDANCE"
    const val UPDATE_STUDENT_STATUS = "UPDATE_STUDENT_STATUS"
    const val CREATE_OBSERVATION = "CREATE_OBSERVATION"
    const val EXPORT_REPORT = "EXPORT_REPORT"
    const val DELETE_RECORD = "DELETE_RECORD"
    const val REVOKE_RECORD = "REVOKE_RECORD"
}

/**
 * Registra cada evento crítico en `local_audit_logs` y lo encola (`AUDIT_LOG`) para `sms-audit`.
 * Es inmutable en el teléfono: no hay operación de edición ni borrado de estas filas.
 * Llamar dentro de la transacción del cambio auditado (Room permite transacciones anidadas).
 */
class AuditLogger(
    private val db: PagpaDatabase,
    private val outbox: Outbox,
    private val clock: LocalClock,
) {
    suspend fun log(
        op: Operator,
        modulo: String,
        accion: String,
        tablaAfectada: String? = null,
        registroId: String? = null,
        anterior: JsonElement? = null,
        nuevo: JsonElement? = null,
    ): String = outbox.transaction {
        val localUuid = newLocalUuid()
        val capturedAt = clock.isoNow()
        val antes = anterior?.let { PagpaJson.encodeToString(JsonElement.serializer(), it) }
        val despues = nuevo?.let { PagpaJson.encodeToString(JsonElement.serializer(), it) }
        db.audit().insert(
            LocalAuditLog(
                localUuid = localUuid, tenantId = op.tenantId, usuarioId = op.userId, rolActivo = op.role,
                deviceId = outbox.deviceId, modulo = modulo, accion = accion, tablaAfectada = tablaAfectada,
                registroId = registroId, payloadAnterior = antes, payloadNuevo = despues, capturedAt = capturedAt,
                syncedAt = null, syncStatus = SyncStatus.PENDING,
            )
        )
        outbox.enqueue(
            op, EntityType.AUDIT_LOG, localUuid,
            buildJsonObject {
                put("usuario_id", op.userId)
                put("modulo", modulo)
                put("accion", accion)
                tablaAfectada?.let { put("tabla_afectada", it) }
                registroId?.let { put("registro_id", it) }
                put("payload_anterior", anterior ?: JsonObject(emptyMap()))
                put("payload_nuevo", nuevo ?: JsonObject(emptyMap()))
                put("rol_activo", op.role)
                put("device_id", outbox.deviceId)
            },
            capturedAt = capturedAt,
        )
        localUuid
    }

    /** Adaptador para [com.pagpa.escolar.data.auth.AuthRepository]. */
    fun authAudit() = AuthAudit { accion, user: AuthUser, rol ->
        val op = Operator(user.id, user.tenantId, rol, user.fullName)
        log(
            op, "auth", accion, "sesiones_usuario", user.id,
            nuevo = buildJsonObject {
                put("usuario_id", user.id)
                put("rol_activo", rol)
                put("device_id", outbox.deviceId)
                put("captured_at", clock.isoNow())
            },
        )
    }
}
