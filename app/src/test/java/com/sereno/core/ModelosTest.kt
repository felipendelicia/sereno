package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelosTest {

    /** La misma configuracion que usa el DataStore real (contrato de data/). */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val instanteFijo = Instant.ofEpochMilli(1_785_000_123_456L)

    private val estadoCompleto = EstadoPersistido(
        config = Config(
            armadoManual = true,
            horario = Horario(
                dias = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                desde = LocalTime.of(9, 0),
                hasta = LocalTime.of(18, 0),
            ),
            forzarAltavoz = false,
            volumenAlarmaPrevio = 4,
            salidaAudioPrevia = 2,
            paquetes = setOf("com.whatsapp"),
            pendientesPorNombre = setOf("mama"),
        ),
        contactos = mapOf(
            "5491100000000@s.whatsapp.net" to Contacto(
                jid = "5491100000000@s.whatsapp.net",
                nombreVisible = "Mama",
                agendado = true,
                urgente = true,
                vistoPorUltimaVez = instanteFijo,
                ultimoRowId = 4242L,
            ),
            "1234567890123@lid" to Contacto(
                jid = "1234567890123@lid",
                nombreVisible = "Jefe",
                vistoPorUltimaVez = instanteFijo,
            ),
        ),
        registro = listOf(
            Entrada(
                cuando = instanteFijo,
                remitente = "Mama",
                veredicto = "DISPARO",
                motivo = "",
            ),
            Entrada(
                cuando = instanteFijo,
                remitente = "Jefe",
                veredicto = "IGNORADO",
                motivo = Motivo.REMITENTE_NO_URGENTE.texto,
            ),
        ),
        heartbeatMs = 1_785_000_000_000L,
        onboardingCompletado = true,
        tileOfrecido = true,
    )

    @Test
    fun estadoPersistidoConHorarioVaYVuelveEntero() {
        val texto = json.encodeToString(EstadoPersistido.serializer(), estadoCompleto)
        assertEquals(estadoCompleto, json.decodeFromString(EstadoPersistido.serializer(), texto))
    }

    @Test
    fun estadoPersistidoConHorarioNuloVaYVuelveEntero() {
        val sinHorario = estadoCompleto.copy(
            config = estadoCompleto.config.copy(horario = null, volumenAlarmaPrevio = null),
        )
        val texto = json.encodeToString(EstadoPersistido.serializer(), sinHorario)
        assertTrue(texto, texto.contains("\"horario\":null"))
        assertTrue(texto, texto.contains("\"volumenAlarmaPrevio\":null"))
        assertEquals(sinHorario, json.decodeFromString(EstadoPersistido.serializer(), texto))
    }

    @Test
    fun losTiposDeJavaTimeQuedanComoNumerosEnElArchivo() {
        val texto = json.encodeToString(EstadoPersistido.serializer(), estadoCompleto)
        assertTrue(texto, texto.contains("\"dias\":[1,5]"))
        assertTrue(texto, texto.contains("\"desde\":32400"))
        assertTrue(texto, texto.contains("\"hasta\":64800"))
        assertTrue(texto, texto.contains("\"vistoPorUltimaVez\":1785000123456"))
        assertTrue(texto, texto.contains("\"cuando\":1785000123456"))
    }

    @Test
    fun unCampoDesconocidoNoRompeLaLectura() {
        val conCampoExtra = """
            {"heartbeatMs":77,"onboardingCompletado":true,"funcionDelFuturo":{"a":1,"b":[2,3]}}
        """.trimIndent()
        val leido = json.decodeFromString(EstadoPersistido.serializer(), conCampoExtra)
        assertEquals(77L, leido.heartbeatMs)
        assertTrue(leido.onboardingCompletado)
        assertEquals(Config(), leido.config)
    }

    @Test
    fun sinIgnoreUnknownKeysElMismoJsonExplota() {
        // Prueba que el flag es lo que salva la lectura, no una casualidad del formato.
        val conCampoExtra = """{"heartbeatMs":77,"funcionDelFuturo":1}"""
        assertThrows(SerializationException::class.java) {
            Json.decodeFromString(EstadoPersistido.serializer(), conCampoExtra)
        }
    }

    @Test
    fun unJsonVacioDaTodosLosValoresPorDefecto() {
        val leido = json.decodeFromString(EstadoPersistido.serializer(), "{}")
        assertEquals(EstadoPersistido(), leido)
        assertEquals(false, leido.config.armadoManual)
        assertEquals(null, leido.config.horario)
        assertEquals(true, leido.config.forzarAltavoz)
        assertEquals(null, leido.config.volumenAlarmaPrevio)
        assertEquals(setOf("com.whatsapp", "com.whatsapp.w4b"), leido.config.paquetes)
        assertEquals(emptySet<String>(), leido.config.pendientesPorNombre)
        assertEquals(emptyMap<String, Contacto>(), leido.contactos)
        assertEquals(emptyList<Entrada>(), leido.registro)
        assertEquals(0L, leido.heartbeatMs)
        assertEquals(false, leido.onboardingCompletado)
        assertEquals(false, leido.tileOfrecido)
    }

    @Test
    fun elVeredictoDistingueDispararDeIgnorar() {
        val ignorar: Veredicto = Veredicto.Ignorar(Motivo.MENSAJE_VIEJO)
        assertEquals(Veredicto.Disparar, Veredicto.Disparar)
        assertEquals(Veredicto.Ignorar(Motivo.MENSAJE_VIEJO), ignorar)
        assertEquals("mensaje viejo (sincronizacion)", (ignorar as Veredicto.Ignorar).motivo.texto)
    }
}
