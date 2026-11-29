package com.pagpa.escolar.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinStoreTest {

    private class Memory : SecretStorage {
        val map = mutableMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    }

    private var clock = 1_000_000L
    private val storage = Memory()
    private fun store() = PinStore(storage, now = { clock }, iterations = 1_000)

    @Test
    fun `el PIN se guarda derivado, nunca en claro, y se valida`() {
        val pins = store()
        assertFalse(pins.hasPin.value)
        pins.setPin("482915")
        assertTrue(pins.hasPin.value)
        assertFalse(storage.map.values.any { it.contains("482915") })
        assertEquals(6, pins.pinLength())
        assertEquals(PinCheck.Ok, pins.verify("482915"))
        assertTrue(store().hasPin.value) // persiste entre instancias (reinicio de la app)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rechaza PIN fuera de 4 a 6 digitos`() = store().setPin("123")

    @Test
    fun `cinco errores obligan a esperar y la espera se duplica`() {
        val pins = store().apply { setPin("4829") }
        repeat(4) { assertEquals(PinCheck.Wrong(10 - 1 - it, null), pins.verify("0000")) }
        val quinto = pins.verify("0000") as PinCheck.Wrong
        assertEquals(clock + 30_000, quinto.lockedUntil)

        // Durante la espera ni siquiera el PIN correcto se comprueba.
        assertTrue(pins.verify("4829") is PinCheck.Locked)

        clock += 30_001
        val sexto = pins.verify("0000") as PinCheck.Wrong
        assertEquals(clock + 60_000, sexto.lockedUntil)
        clock += 60_001
        assertEquals(PinCheck.Ok, pins.verify("4829"))
        assertNull(pins.lockedUntil()) // un acierto reinicia el contador
    }

    @Test
    fun `al decimo error se borra el PIN`() {
        val pins = store().apply { setPin("4829") }
        repeat(9) {
            pins.verify("0000")
            clock += 10 * 60 * 60_000L
        }
        assertEquals(PinCheck.Wiped, pins.verify("0000"))
        assertFalse(pins.hasPin.value)
        assertTrue(storage.map.isEmpty())
    }

    @Test
    fun `atrasar el reloj no salta la espera`() {
        val pins = store().apply { setPin("4829") }
        repeat(5) { pins.verify("0000") }
        clock -= 24 * 60 * 60_000L
        assertNotNull(pins.lockedUntil())
        assertTrue(pins.verify("4829") is PinCheck.Locked)
    }

    @Test
    fun `contador de intentos sobrevive al reinicio`() {
        store().apply { setPin("4829"); repeat(5) { verify("1111") } }
        assertTrue(store().verify("4829") is PinCheck.Locked)
    }
}
