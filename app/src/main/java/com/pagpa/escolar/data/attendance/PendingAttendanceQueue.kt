package com.pagpa.escolar.data.attendance

import com.pagpa.escolar.data.network.PagpaJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** Una lectura hecha sin conexión, con la fecha y hora del teléfono en el momento de escanear. */
@Serializable
data class PendingScan(
    val localId: String,
    /** Cuenta que escaneó: solo esa cuenta la sincroniza (cada lectura pertenece a su institución). */
    val userId: String,
    val codigoQrToken: String,
    val fecha: String,
    val horaRegistro: String,
    val estado: String,
    val createdAt: Long,
)

/** Dónde se guarda la cola. En la app es un archivo cifrado con la clave del Keystore. */
interface QueueStorage {
    fun read(): String?
    fun write(value: String?)
}

/**
 * Cola `pending_attendance_sync`. El contenido del QR es un secreto de la credencial, por eso la cola
 * completa se guarda cifrada. Cada cambio se escribe antes de devolver.
 */
class PendingAttendanceQueue(private val storage: QueueStorage) {

    private val mutex = Mutex()
    private val _items = MutableStateFlow(load())
    /** Todas las lecturas pendientes del dispositivo. */
    val items: StateFlow<List<PendingScan>> = _items.asStateFlow()

    suspend fun add(scan: PendingScan) = mutex.withLock { persist(_items.value + scan) }

    fun forUser(userId: String): List<PendingScan> = _items.value.filter { it.userId == userId }

    suspend fun remove(ids: Collection<String>) = mutex.withLock {
        val set = ids.toSet()
        persist(_items.value.filterNot { it.localId in set })
    }

    private fun persist(next: List<PendingScan>) {
        storage.write(if (next.isEmpty()) null else PagpaJson.encodeToString(LIST, next))
        _items.value = next
    }

    private fun load(): List<PendingScan> = storage.read()?.let {
        runCatching { PagpaJson.decodeFromString(LIST, it) }.getOrNull()
    }.orEmpty()

    private companion object {
        val LIST = ListSerializer(PendingScan.serializer())
    }
}
