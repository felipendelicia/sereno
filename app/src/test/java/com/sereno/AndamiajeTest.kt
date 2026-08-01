package com.sereno

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Prueba de humo del andamiaje: si esto corre, existe el source set de tests JVM
 * (`app/src/test/java`), el applicationId es el del contrato y BuildConfig se genera.
 */
class AndamiajeTest {

    @Test
    fun `el applicationId es com_sereno`() {
        assertEquals("com.sereno", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun `la variante debug esta marcada como debug`() {
        assertTrue(BuildConfig.DEBUG)
    }
}
