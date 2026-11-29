package com.pagpa.escolar.data.attendance

/**
 * Contenido del QR de las credenciales institucionales. Copia exacta de `parseCredentialPayload`
 * (school-management-system/backend/src/core/credential-payload.ts) para validar antes de llamar al servidor.
 *
 * Formato: `GPA-{EST|ADM|PRA}-{token}`. El separador puede variar (lectores con otra distribución de teclado)
 * o faltar, y el token crudo de carnés antiguos se interpreta como `EST`.
 */
data class QrPayload(val estamento: Estamento, val token: String, val prefixed: Boolean) {

    enum class Estamento { EST, ADM, PRA }

    companion object {
        private val PREFIXED = Regex("^GPA[^A-Za-z0-9]?(EST|ADM|PRA)[^A-Za-z0-9]?([A-Za-z0-9_-]{16,64})$", RegexOption.IGNORE_CASE)
        private val RAW = Regex("^[A-Za-z0-9_-]{16,64}$")

        fun parse(raw: String): QrPayload? {
            val value = raw.trim()
            PREFIXED.matchEntire(value)?.let { m ->
                return QrPayload(Estamento.valueOf(m.groupValues[1].uppercase()), m.groupValues[2], prefixed = true)
            }
            return if (RAW.matches(value)) QrPayload(Estamento.EST, value, prefixed = false) else null
        }
    }
}
