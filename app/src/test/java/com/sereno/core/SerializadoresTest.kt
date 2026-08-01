package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SerializadoresTest {

    private val json = Json

    /** 1785000123456 ms = 2026-08-01T12:02:03.456Z. Con milisegundos != 0 a proposito. */
    private val instanteFijo = Instant.ofEpochMilli(1_785_000_123_456L)

    @Test
    fun instantVaYVuelveSinPerderMilisegundos() {
        val texto = json.encodeToString(InstantSerializer, instanteFijo)
        assertEquals(instanteFijo, json.decodeFromString(InstantSerializer, texto))
    }

    @Test
    fun instantSeSerializaComoNumeroYNoComoString() {
        assertEquals("1785000123456", json.encodeToString(InstantSerializer, instanteFijo))
    }

    @Test
    fun localTimeVaYVuelve() {
        val hora = LocalTime.of(9, 30)
        val texto = json.encodeToString(LocalTimeSerializer, hora)
        assertEquals(hora, json.decodeFromString(LocalTimeSerializer, texto))
    }

    @Test
    fun localTimeSeSerializaComoSegundoDelDia() {
        // 9 * 3600 + 30 * 60 = 34200
        assertEquals("34200", json.encodeToString(LocalTimeSerializer, LocalTime.of(9, 30)))
        assertEquals("0", json.encodeToString(LocalTimeSerializer, LocalTime.MIDNIGHT))
        assertEquals("86340", json.encodeToString(LocalTimeSerializer, LocalTime.of(23, 59)))
    }

    @Test
    fun dayOfWeekVaYVuelveEnLosDosExtremos() {
        for (dia in DayOfWeek.values()) {
            val texto = json.encodeToString(DayOfWeekSerializer, dia)
            assertEquals(dia, json.decodeFromString(DayOfWeekSerializer, texto))
        }
    }

    @Test
    fun dayOfWeekSeSerializaComoEnteroDeUnoASiete() {
        assertEquals("1", json.encodeToString(DayOfWeekSerializer, DayOfWeek.MONDAY))
        assertEquals("5", json.encodeToString(DayOfWeekSerializer, DayOfWeek.FRIDAY))
        assertEquals("7", json.encodeToString(DayOfWeekSerializer, DayOfWeek.SUNDAY))
    }

    @Test
    fun unNumeroEntreComillasNoSeAcepta() {
        // Blindaje contra una regresion a formato string: Json no es lenient por defecto.
        assertThrows(SerializationException::class.java) {
            json.decodeFromString(InstantSerializer, "\"1785000123456\"")
        }
    }
}
