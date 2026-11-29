package com.pagpa.escolar.data.sync

import com.pagpa.escolar.data.attendance.OrigenAsistencia
import com.pagpa.escolar.data.attendance.PendingAttendanceQueue
import com.pagpa.escolar.data.attendance.QrPayload
import com.pagpa.escolar.data.local.AsistenciaAlumno
import com.pagpa.escolar.data.local.EntityType
import com.pagpa.escolar.data.local.FlujoPuerta
import com.pagpa.escolar.data.local.Operator
import com.pagpa.escolar.data.local.Outbox
import com.pagpa.escolar.data.local.PagpaDatabase
import com.pagpa.escolar.data.local.SyncStatus
import com.pagpa.escolar.data.local.newLocalUuid
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * Pasa las lecturas de la cola cifrada anterior (`pending_attendance_sync.enc`, versión 0.1) a SQLite.
 * Solo migra las de la cuenta que abre sesión (cada lectura pertenece a su institución); las de otras cuentas
 * quedan en el archivo hasta que esa cuenta entre. Nada se borra antes de estar escrito en la base.
 */
class LegacyQueueMigrator(
    private val legacy: PendingAttendanceQueue,
    private val db: PagpaDatabase,
    private val outbox: Outbox,
) {
    suspend fun migrate(op: Operator): Int {
        val mine = legacy.forUser(op.userId)
        if (mine.isEmpty()) return 0
        outbox.transaction {
            for (scan in mine) {
                val payload = QrPayload.parse(scan.codigoQrToken)
                val estamento = payload?.estamento?.name ?: "EST"
                val capturedAt = Instant.ofEpochMilli(scan.createdAt).toString()
                val eventId = newLocalUuid()
                db.gate().insertEvent(
                    FlujoPuerta(
                        localUuid = eventId, id = null, tenantId = op.tenantId, tipoPersona = estamento, personaId = null,
                        titular = null, detalle = null, tipoEvento = "INGRESO", metodoVerificacion = "QR", fecha = scan.fecha,
                        horaRegistro = scan.horaRegistro, puerta = "PRINCIPAL", documentoUltimos4 = null, deviceId = outbox.deviceId,
                        operadorId = op.userId, capturedAt = capturedAt, syncedAt = null, syncStatus = SyncStatus.PENDING,
                        validacion = "DESCONOCIDA",
                    )
                )
                outbox.enqueue(op, EntityType.GATE_EVENT, eventId, buildJsonObject {
                    put("local_uuid", eventId); put("tipo_persona", estamento); put("tipo_evento", "INGRESO")
                    put("metodo_verificacion", "QR"); put("fecha", scan.fecha); put("hora_registro", scan.horaRegistro)
                    put("puerta", "PRINCIPAL"); put("captured_at", capturedAt); put("codigo_qr_token", scan.codigoQrToken)
                }, capturedAt = capturedAt)
                val entity = if (estamento == "EST") {
                    val id = scan.localId
                    db.attendance().upsert(
                        AsistenciaAlumno(
                            localUuid = id, serverId = null, tenantId = op.tenantId, matriculaId = null, fecha = scan.fecha,
                            horaRegistro = scan.horaRegistro, estado = scan.estado, origen = OrigenAsistencia.KIOSCO_PORTERIA,
                            justificada = false, observacion = null, updatedAt = capturedAt, capturedAt = capturedAt,
                            syncedAt = null, syncStatus = SyncStatus.PENDING,
                        )
                    )
                    id
                } else eventId
                outbox.enqueue(op, EntityType.ATTENDANCE, entity, buildJsonObject {
                    put("codigo_qr_token", scan.codigoQrToken); put("fecha", scan.fecha); put("hora_registro", scan.horaRegistro)
                    put("estado", scan.estado); put("origen", OrigenAsistencia.KIOSCO_PORTERIA)
                }, capturedAt = capturedAt)
            }
        }
        legacy.remove(mine.map { it.localId })
        return mine.size
    }
}
