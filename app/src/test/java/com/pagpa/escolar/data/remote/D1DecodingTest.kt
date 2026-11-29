package com.pagpa.escolar.data.remote

import com.pagpa.escolar.data.network.PagpaJson
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las columnas booleanas de D1 llegan como 0/1: el listado completo no debe fallar por eso. */
class D1DecodingTest {
    @Test
    fun `padron con carne_activo numerico`() {
        val json = """[
          {"id":"m1","estudiante_id":"e1","seccion_id":"s1","estado":"ACTIVO","nombres":"Ana","apellido_paterno":"Quispe",
           "nivel":"PRIMARIA","grado":3,"seccion":"A","codigo_qr_token":"GPA-EST-abcdefghijklmnop","carne_activo":1},
          {"id":"m2","estudiante_id":"e2","seccion_id":"s1","estado":"ACTIVO","nombres":"Luis","apellido_paterno":"Huamán",
           "nivel":"PRIMARIA","grado":3,"seccion":"A","codigo_qr_token":null,"carne_activo":null}
        ]"""
        val rows = PagpaJson.decodeFromString(ListSerializer(EnrollmentDto.serializer()), json)
        assertEquals(true, rows[0].carneActivo)
        assertNull(rows[1].carneActivo)
    }

    @Test
    fun `asistencia justificada como 0 y 1 o true`() {
        fun rec(v: String) = PagpaJson.decodeFromString(AttendanceRecordDto.serializer(),
            """{"id":"a","matricula_id":"m","fecha":"2026-11-28","estado":"PRESENTE","justificada":$v}""")
        assertTrue(rec("1").justificada)
        assertFalse(rec("0").justificada)
        assertTrue(rec("true").justificada)
    }
}
