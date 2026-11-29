package com.pagpa.escolar.data.attendance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Mismos casos que acepta `parseCredentialPayload` del backend. */
class QrPayloadTest {
    private val token = "a".repeat(64)

    @Test
    fun `formato con prefijo y separadores variables`() {
        assertEquals(QrPayload(QrPayload.Estamento.EST, token, true), QrPayload.parse("GPA-EST-$token"))
        assertEquals(QrPayload.Estamento.ADM, QrPayload.parse("gpa'adm'$token")!!.estamento)
        assertEquals(QrPayload.Estamento.PRA, QrPayload.parse("GPAPRA$token")!!.estamento)
    }

    @Test
    fun `token crudo de carnes antiguos es de estudiante`() {
        val raw = "Ab_9-".repeat(9).take(43)
        assertEquals(QrPayload(QrPayload.Estamento.EST, raw, false), QrPayload.parse("  $raw "))
    }

    @Test
    fun `rechaza lo que no es credencial`() {
        assertNull(QrPayload.parse("https://ejemplo.com/qr"))
        assertNull(QrPayload.parse("corto"))
        assertNull(QrPayload.parse("GPA-XYZ-$token"))
        assertNull(QrPayload.parse("x".repeat(65)))
    }
}
