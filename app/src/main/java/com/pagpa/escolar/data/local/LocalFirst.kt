package com.pagpa.escolar.data.local

import androidx.room.withTransaction
import com.pagpa.escolar.data.auth.SessionManager
import com.pagpa.escolar.data.network.PagpaJson
import com.pagpa.escolar.data.security.SecretStorage
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Cifra campos sensibles antes de escribirlos en SQLite (en la app: AES-GCM con clave del Keystore). */
interface FieldCipher {
    fun encrypt(plain: String): String
    fun decrypt(stored: String): String?

    /** Solo para pruebas. */
    object Plain : FieldCipher {
        override fun encrypt(plain: String) = plain
        override fun decrypt(stored: String) = stored
    }
}

/**
 * Reloj de la app. Fecha y hora del evento = hora LOCAL del teléfono (America/Lima en los planteles), como
 * el kiosco web; `captured_at`/`synced_at` = ISO-8601 UTC con milisegundos (§3.2).
 */
class LocalClock(
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    fun instant(): Instant = now()
    fun isoNow(): String = ISO.format(now().truncatedTo(ChronoUnit.MILLIS))
    fun today(): String = LocalDate.ofInstant(now(), zone()).toString()
    fun hourNow(): String = LocalTime.ofInstant(now(), zone()).format(HOUR)
    /**
     * Fecha local de una marca de tiempo UTC (`2026-11-29T04:10:00Z` o el `2026-11-29 04:10:00` de D1).
     * Sin esto, lo registrado después de las 19:00 en Lima aparece con la fecha del día siguiente.
     */
    fun localDate(utc: String): String = runCatching {
        val iso = if (utc.contains('T')) utc else utc.trim().replace(' ', 'T') + "Z"
        LocalDate.ofInstant(Instant.parse(iso), zone()).toString()
    }.getOrElse { utc.take(10) }
    fun isoDaysAgo(days: Long): String = ISO.format(now().minus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS))
    /** Fecha local legible para encabezados de reporte (America/Lima). */
    fun localStamp(): String = java.time.ZonedDateTime.ofInstant(now(), zone()).format(STAMP)
    /** `YYYYMMDD_HHmm` para nombres de archivo (§6.2). */
    fun compactStamp(): String = java.time.ZonedDateTime.ofInstant(now(), zone()).format(COMPACT)

    companion object {
        private val ISO: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT
        val HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
        private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX '('VV')'")
        private val COMPACT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")
    }
}

/** Identificador persistente de esta instalación (§3.2 `device_id`). No usa ANDROID_ID ni el IMEI. */
class DeviceIdentity(private val storage: SecretStorage) {
    val id: String by lazy {
        storage.get(KEY) ?: "android-${UUID.randomUUID()}".also { storage.put(KEY, it) }
    }

    private companion object {
        const val KEY = "device_id"
    }
}

fun newLocalUuid(): String = UUID.randomUUID().toString()

fun sha256Hex(value: String): String =
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** Quién captura: el usuario autenticado (o desbloqueado con PIN sin red) y su rol activo. */
data class Operator(val userId: String, val tenantId: String, val role: String?, val nombre: String)

fun SessionManager.operator(): Operator? = signedIn?.let {
    Operator(it.user.id, it.user.tenantId, it.activeRole, it.user.fullName)
}

/**
 * Bandeja de salida: escribe el sobre estándar (§3.2) en `sync_queue`. Se llama DENTRO de la misma transacción
 * que la escritura del dato, para que nunca exista un dato local sin su envío pendiente (ni al revés).
 */
class Outbox(
    private val db: PagpaDatabase,
    private val cipher: FieldCipher,
    private val device: DeviceIdentity,
    private val clock: LocalClock,
) {
    suspend fun enqueue(
        op: Operator,
        entityType: String,
        entityLocalUuid: String,
        payload: JsonObject,
        capturedAt: String = clock.isoNow(),
        versionLock: Int = 1,
        localUuid: String = newLocalUuid(),
    ): String {
        db.queue().insert(
            SyncQueueItem(
                localUuid = localUuid,
                tenantId = op.tenantId,
                entityType = entityType,
                entityLocalUuid = entityLocalUuid,
                deviceId = device.id,
                idOperador = op.userId,
                capturedAt = capturedAt,
                syncedAt = null,
                syncStatus = SyncStatus.PENDING,
                versionLock = versionLock,
                payload = cipher.encrypt(PagpaJson.encodeToString(JsonObject.serializer(), payload)),
            )
        )
        return localUuid
    }

    fun decodePayload(item: SyncQueueItem): JsonObject? = cipher.decrypt(item.payload)?.let {
        runCatching { PagpaJson.decodeFromString(JsonObject.serializer(), it) }.getOrNull()
    }

    fun encodePayload(payload: JsonObject): String =
        cipher.encrypt(PagpaJson.encodeToString(JsonObject.serializer(), payload))

    suspend fun <R> transaction(block: suspend () -> R): R = db.withTransaction(block)

    val deviceId: String get() = device.id
}
