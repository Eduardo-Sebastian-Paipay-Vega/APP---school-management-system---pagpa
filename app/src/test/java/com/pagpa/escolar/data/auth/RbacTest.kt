package com.pagpa.escolar.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checklist de paridad #2 de `CONTRATO_WEB_A_MOVIL.md`. */
class RbacTest {
    @Test
    fun `porteria solo ve puerta y visitantes`() {
        assertEquals(setOf(Feature.GATE_SCAN, Feature.GATE_VISITORS), Rbac.featuresFor("PORTERIA"))
    }

    @Test
    fun `auxiliar ve asistencia alumnos y observaciones`() {
        val f = Rbac.featuresFor("AUXILIAR")
        assertTrue(f.containsAll(setOf(Feature.ACADEMIC_ATTENDANCE, Feature.STUDENT_RECORDS, Feature.OBSERVATIONS_READ,
            Feature.OBSERVATIONS_WRITE, Feature.JUSTIFY_ATTENDANCE)))
        assertFalse(Feature.ENROLLMENT_STATUS in f)
    }

    @Test
    fun `docente no justifica ni cambia matriculas`() {
        val f = Rbac.featuresFor("DOCENTE")
        assertTrue(Feature.ACADEMIC_ATTENDANCE in f)
        assertFalse(Feature.JUSTIFY_ATTENDANCE in f)
        assertFalse(Feature.ENROLLMENT_STATUS in f)
        assertFalse(Feature.AUDIT_REPORT in f)
    }

    @Test
    fun `secretaria no escribe observaciones`() {
        val f = Rbac.featuresFor("SECRETARIA")
        assertFalse(Feature.OBSERVATIONS_WRITE in f)
        assertTrue(Feature.ENROLLMENT_STATUS in f)
    }

    @Test
    fun `familia solo lectura`() {
        assertEquals(setOf(Feature.FAMILY_VIEW, Feature.GRADES_READ, Feature.OBSERVATIONS_READ), Rbac.featuresFor("APODERADO"))
    }

    @Test
    fun `rol activo limita las funciones`() {
        val roles = listOf("DIRECTIVO", "DOCENTE")
        assertEquals("DIRECTIVO", Rbac.defaultRole(roles))
        assertFalse(Feature.AUDIT_REPORT in Rbac.features(roles, "DOCENTE"))
        // Un rol que el usuario no tiene se ignora.
        assertTrue(Feature.AUDIT_REPORT in Rbac.features(roles, "SUPERADMIN"))
    }

    @Test
    fun `rol desconocido no ve nada`() {
        assertTrue(Rbac.featuresFor("INVITADO").isEmpty())
    }
}
