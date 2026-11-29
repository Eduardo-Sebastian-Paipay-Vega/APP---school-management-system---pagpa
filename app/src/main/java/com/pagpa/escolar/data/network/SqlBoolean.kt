package com.pagpa.escolar.data.network

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Booleano de D1/SQLite. Las columnas `INTEGER` (`activo`, `justificada`, `publicada`…) llegan como `0`/`1`
 * y el decodificador estándar solo acepta `true`/`false`: sin esto falla el listado completo.
 */
object SqlBoolean : KSerializer<Boolean> {
    override val descriptor = PrimitiveSerialDescriptor("SqlBoolean", PrimitiveKind.BOOLEAN)

    override fun deserialize(decoder: Decoder): Boolean {
        if (decoder !is JsonDecoder) return decoder.decodeBoolean()
        val p = decoder.decodeJsonElement() as? JsonPrimitive ?: throw SerializationException("Se esperaba un booleano")
        return p.booleanOrNull ?: p.intOrNull?.let { it != 0 }
            ?: throw SerializationException("Booleano no válido: ${p.content}")
    }

    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
}
