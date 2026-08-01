package com.sereno.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ReducersTest {

    // ---------- helpers ----------

    private val T0: Instant = Instant.parse("2026-08-01T12:00:00Z")
    private val JID_A = "5491111111111@s.whatsapp.net"
    private val JID_B = "5492222222222@lid"

    private fun mensaje(
        jid: String = JID_A,
        nombre: String = "Ana",
        agendado: Boolean = false,
        rowId: Long = 1L,
    ) = MensajeWa(
        jid = jid,
        nombreVisible = nombre,
        texto = "hola",
        agendado = agendado,
        lastRowId = rowId,
        cuandoMs = T0.toEpochMilli(),
    )

    private fun contacto(
        jid: String = JID_A,
        nombre: String = "Ana",
        agendado: Boolean = false,
        urgente: Boolean = false,
        visto: Instant = T0,
        rowId: Long = -1L,
    ) = Contacto(
        jid = jid,
        nombreVisible = nombre,
        agendado = agendado,
        urgente = urgente,
        vistoPorUltimaVez = visto,
        ultimoRowId = rowId,
    )

    private fun estadoCon(
        vararg contactos: Contacto,
        config: Config = Config(),
        registro: List<Entrada> = emptyList(),
    ) = EstadoPersistido(
        config = config,
        contactos = contactos.associateBy { it.jid },
        registro = registro,
    )

    // ---------- normalizarNombre ----------

    @Test
    fun normalizarNombre_recortaColapsaYBajaMayusculas() {
        assertEquals("juan perez", normalizarNombre("  JUAN   Perez  "))
        assertEquals("jorge", normalizarNombre("Jorge"))
    }

    @Test
    fun normalizarNombre_sacaDiacriticos() {
        assertEquals("jose angel munoz", normalizarNombre("José Ángel Muñoz"))
        assertEquals("nono", normalizarNombre("Ñoño"))
    }

    @Test
    fun normalizarNombre_sacaEmoji() {
        // ️ es el "variation selector" invisible que acompaña al corazon: va escapado
        // porque en un editor no se ve, y es justamente uno de los code points que hay que tirar.
        assertEquals("mama", normalizarNombre("Mamá ❤️"))
        assertEquals("fiesta", normalizarNombre("🎉 Fiesta 🎉"))
        // ‍ es el zero-width joiner que pega los tres emoji de la familia.
        assertEquals("familia", normalizarNombre("Familia 👨‍👩‍👧"))
        // 🏽 es U+1F3FD, el modificador de tono de piel que va pegado al pulgar.
        assertEquals("papa", normalizarNombre("Papá 👍🏽"))
    }

    @Test
    fun normalizarNombre_normalizaEspaciosRaros() {
        //   = espacio duro (no es isWhitespace).
        // ‎ = marca LTR invisible que mete BidiFormatter (spec §7.1).
        assertEquals("ana maria", normalizarNombre("Ana   María"))
        assertEquals("juan perez", normalizarNombre("‎Juan\tPerez\n"))
    }

    @Test
    fun normalizarNombre_cadenaVaciaYSoloSimbolos() {
        assertEquals("", normalizarNombre(""))
        assertEquals("", normalizarNombre("   "))
        assertEquals("", normalizarNombre("🎉"))
    }
}
