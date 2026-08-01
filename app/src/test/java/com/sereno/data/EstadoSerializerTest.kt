package com.sereno.data

import androidx.datastore.core.CorruptionException
import com.sereno.core.Config
import com.sereno.core.Contacto
import com.sereno.core.Entrada
import com.sereno.core.EstadoPersistido
import com.sereno.core.Horario
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

class EstadoSerializerTest {

    /** Lo mismo que hace DataStore en el telefono, pero sobre memoria. */
    private suspend fun leer(texto: String): EstadoPersistido =
        EstadoSerializer.readFrom(ByteArrayInputStream(texto.encodeToByteArray()))

    private suspend fun escribir(estado: EstadoPersistido): String {
        val salida = ByteArrayOutputStream()
        EstadoSerializer.writeTo(estado, salida)
        return salida.toByteArray().decodeToString()
    }

    private val estadoLleno = EstadoPersistido(
        config = Config(
            armadoManual = true,
            horario = Horario(
                dias = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                desde = LocalTime.of(9, 0),
                hasta = LocalTime.of(18, 30),
            ),
            forzarAltavoz = false,
            volumenAlarmaPrevio = 4,
            salidaAudioPrevia = 2,
            paquetes = setOf("com.whatsapp"),
            pendientesPorNombre = setOf("la vieja"),
        ),
        contactos = mapOf(
            "5491100000000@s.whatsapp.net" to Contacto(
                jid = "5491100000000@s.whatsapp.net",
                nombreVisible = "Ana",
                agendado = true,
                urgente = true,
                vistoPorUltimaVez = Instant.ofEpochMilli(1_770_000_000_000L),
                ultimoRowId = 42L,
            ),
        ),
        registro = listOf(
            Entrada(
                cuando = Instant.ofEpochMilli(1_770_000_001_000L),
                remitente = "Ana",
                veredicto = "DISPARO",
                motivo = "",
            ),
        ),
        heartbeatMs = 1_770_000_002_000L,
        onboardingCompletado = true,
        tileOfrecido = true,
    )

    @Test
    fun `round trip preserva todo el estado`() = runTest {
        assertEquals(estadoLleno, leer(escribir(estadoLleno)))
    }

    @Test
    fun `campo desconocido se ignora`() = runTest {
        // Simula un sereno.json escrito por una version futura de la app: el campo que no
        // conocemos se descarta y el resto se lee igual (Json { ignoreUnknownKeys = true }).
        val texto = """{"heartbeatMs":7,"campoDeUnaVersionFutura":{"x":[1,2,3]},"tileOfrecido":true}"""
        val estado = leer(texto)
        assertEquals(7L, estado.heartbeatMs)
        assertTrue(estado.tileOfrecido)
        assertEquals(EstadoPersistido().config, estado.config)
    }

    @Test
    fun `archivo vacio devuelve los defaults`() = runTest {
        assertEquals(EstadoPersistido(), leer(""))
        assertEquals(EstadoPersistido(), leer("   \n"))
    }

    @Test
    fun `objeto json vacio devuelve los defaults`() = runTest {
        assertEquals(EstadoPersistido(), leer("{}"))
    }

    @Test
    fun `json roto tira CorruptionException`() = runTest {
        try {
            leer("{ esto no es json ")
            fail("tenia que tirar CorruptionException")
        } catch (e: CorruptionException) {
            assertEquals("sereno.json ilegible", e.message)
        }
    }

    @Test
    fun `tipo equivocado tira CorruptionException`() = runTest {
        try {
            leer("""{"heartbeatMs":"hola"}""")
            fail("tenia que tirar CorruptionException")
        } catch (e: CorruptionException) {
            assertEquals("sereno.json ilegible", e.message)
        }
    }

    @Test
    fun `dia de la semana fuera de rango tira CorruptionException`() = runTest {
        // DayOfWeekSerializer (Tarea 2) valida el rango 1..7 y tira DateTimeException, que NO
        // hereda de SerializationException: este test es el que prueba que igual se traduce.
        try {
            leer("""{"config":{"horario":{"dias":[9],"desde":32400,"hasta":66600}}}""")
            fail("tenia que tirar CorruptionException")
        } catch (e: CorruptionException) {
            assertEquals("sereno.json ilegible", e.message)
        }
    }

    @Test
    fun `defaultValue es el estado por defecto`() {
        assertEquals(EstadoPersistido(), EstadoSerializer.defaultValue)
    }

    @Test
    fun `el formato en disco lleva todos los campos`() = runTest {
        // encodeDefaults = true: el archivo se escribe entero, no solo los campos que cambiaron.
        // Este assert congela el formato en disco: si alguien agrega un campo a EstadoPersistido
        // sin darse cuenta, este test se lo avisa.
        assertEquals(
            """{"config":{"armadoManual":false,"horario":null,"forzarAltavoz":true,""" +
                """"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,""" +
                """"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},""" +
                """"contactos":{},"registro":[],"heartbeatMs":0,"onboardingCompletado":false,""" +
                """"tileOfrecido":false}""",
            escribir(EstadoPersistido()),
        )
    }
}
