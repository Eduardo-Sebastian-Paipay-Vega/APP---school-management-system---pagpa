package com.pagpa.escolar.data.security

import com.pagpa.escolar.data.network.PagpaJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Clave-valor donde se guarda el registro del PIN (en la app: [SecureStore], cifrado con el Keystore). */
interface SecretStorage {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** Resultado de comprobar un PIN. */
sealed interface PinCheck {
    data object Ok : PinCheck
    /** PIN incorrecto. [lockedUntil] ≠ null: hay que esperar antes del siguiente intento. */
    data class Wrong(val attemptsBeforeWipe: Int, val lockedUntil: Long?) : PinCheck
    /** Todavía en enfriamiento: no se comprobó el PIN. */
    data class Locked(val until: Long) : PinCheck
    /** Demasiados errores: se borró el PIN; hay que entrar con usuario y contraseña. */
    data object Wiped : PinCheck
}

/**
 * PIN local de 4 a 6 dígitos. Nunca sale del teléfono ni se guarda en claro:
 *  - se deriva con PBKDF2-HMAC-SHA256 ([ITERATIONS] iteraciones, salt aleatorio de 16 bytes), porque un PIN
 *    tiene como mucho un millón de combinaciones y un SHA-256 simple se rompería en segundos;
 *  - el registro (salt, hash, intentos) se guarda en [SecretStorage], que en la app está cifrado con una
 *    clave del Android Keystore.
 *
 * Intentos: tras [FREE_ATTEMPTS] errores seguidos hay que esperar [BASE_LOCK_MS] (se duplica con cada error);
 * al llegar a [MAX_ATTEMPTS] se borra el PIN. Un acierto reinicia el contador.
 */
class PinStore(
    private val storage: SecretStorage,
    private val now: () -> Long = System::currentTimeMillis,
    private val iterations: Int = ITERATIONS,
) {
    private val _hasPin = MutableStateFlow(load() != null)
    /** Hay un PIN registrado en este dispositivo. */
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    /** Registra (o reemplaza) el PIN. Lento a propósito: llamar fuera del hilo principal. */
    fun setPin(pin: String) {
        require(isValidPin(pin)) { "El PIN debe tener de $MIN_LENGTH a $MAX_LENGTH dígitos." }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        save(Record(b64(salt), b64(derive(pin, salt, iterations)), iterations, pin.length, failures = 0, lockedUntil = 0, lastFailureAt = 0))
    }

    /** Comprueba el PIN y actualiza el contador de intentos. Lento a propósito: fuera del hilo principal. */
    fun verify(pin: String): PinCheck {
        val record = load() ?: return PinCheck.Wiped
        val t = now()
        lockedUntil(record, t)?.let { return PinCheck.Locked(it) }

        val expected = unb64(record.hash)
        val actual = derive(pin, unb64(record.salt), record.iterations)
        if (isValidPin(pin) && MessageDigest.isEqual(expected, actual)) {
            if (record.failures != 0) save(record.copy(failures = 0, lockedUntil = 0, lastFailureAt = 0))
            return PinCheck.Ok
        }

        val failures = record.failures + 1
        if (failures >= MAX_ATTEMPTS) {
            clear()
            return PinCheck.Wiped
        }
        val lock = if (failures >= FREE_ATTEMPTS) t + (BASE_LOCK_MS shl (failures - FREE_ATTEMPTS)) else 0L
        save(record.copy(failures = failures, lockedUntil = lock, lastFailureAt = t))
        return PinCheck.Wrong(MAX_ATTEMPTS - failures, lock.takeIf { it > 0 })
    }

    /** Cantidad de dígitos del PIN registrado. */
    fun pinLength(): Int? = load()?.length

    /** Hora (epoch ms) hasta la que no se aceptan intentos, o `null` si se puede intentar ya. */
    fun lockedUntil(): Long? = load()?.let { lockedUntil(it, now()) }

    /** Borra el PIN (cerrar sesión, "olvidé mi PIN" o demasiados errores). */
    fun clear() {
        storage.put(KEY, null)
        _hasPin.value = false
    }

    private fun lockedUntil(record: Record, t: Long): Long? {
        // Si el reloj se atrasó tras un error, la espera cuenta desde ahora (no se salta cambiando la hora).
        if (record.lockedUntil == 0L) return null
        if (t < record.lastFailureAt) return t + (record.lockedUntil - record.lastFailureAt)
        return record.lockedUntil.takeIf { it > t }
    }

    private fun load(): Record? = storage.get(KEY)?.let {
        runCatching { PagpaJson.decodeFromString(Record.serializer(), it) }.getOrNull()
    }

    private fun save(record: Record) {
        storage.put(KEY, PagpaJson.encodeToString(Record.serializer(), record))
        _hasPin.value = true
    }

    @Serializable
    private data class Record(
        val salt: String,
        val hash: String,
        val iterations: Int,
        /** Longitud del PIN: la pantalla de desbloqueo lo comprueba al completar los dígitos. */
        val length: Int,
        val failures: Int,
        val lockedUntil: Long,
        val lastFailureAt: Long,
    )

    companion object {
        const val MIN_LENGTH = 4
        const val MAX_LENGTH = 6
        const val FREE_ATTEMPTS = 5
        const val MAX_ATTEMPTS = 10
        const val BASE_LOCK_MS = 30_000L
        const val ITERATIONS = 120_000
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256
        private const val KEY = "pin_record"

        fun isValidPin(pin: String) = pin.length in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }

        private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
            val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, HASH_BITS)
            return try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
        private fun unb64(text: String) = Base64.getDecoder().decode(text)
    }
}
