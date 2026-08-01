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

    // ---------- registrarMensaje ----------

    @Test
    fun registrarMensaje_creaContactoNuevo() {
        val estado = EstadoPersistido()

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(nombre = "Ana", agendado = true, rowId = 7L),
            veredicto = Veredicto.Disparar,
            ahora = T0,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertEquals("Ana", c.nombreVisible)
        assertTrue("agendado sale del mensaje", c.agendado)
        assertFalse("una notificacion sola NUNCA marca urgente", c.urgente)
        assertEquals(7L, c.ultimoRowId)
        assertEquals(T0, c.vistoPorUltimaVez)

        assertEquals(1, nuevo.registro.size)
        assertEquals("Ana", nuevo.registro[0].remitente)
        assertEquals(VEREDICTO_DISPARO, nuevo.registro[0].veredicto)
        assertEquals(MOTIVO_DISPARO, nuevo.registro[0].motivo)
        assertEquals(T0, nuevo.registro[0].cuando)

        // El reducer es puro: el estado de entrada queda intacto.
        assertTrue(estado.contactos.isEmpty())
        assertTrue(estado.registro.isEmpty())
    }

    @Test
    fun registrarMensaje_actualizaRowIdYVistoPorUltimaVez() {
        val despues = T0.plusSeconds(3600)
        val estado = estadoCon(contacto(visto = T0, rowId = 5L))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(rowId = 9L),
            veredicto = Veredicto.Ignorar(Motivo.ALARMA_SONANDO),
            ahora = despues,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertEquals(9L, c.ultimoRowId)
        assertEquals(despues, c.vistoPorUltimaVez)
        assertEquals(1, nuevo.contactos.size)
        assertEquals(VEREDICTO_IGNORADO, nuevo.registro[0].veredicto)
        assertEquals("la alarma ya estaba sonando", nuevo.registro[0].motivo)
    }

    @Test
    fun registrarMensaje_preservaUrgenteYActualizaAgendado() {
        val estado = estadoCon(contacto(urgente = true, agendado = false))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(agendado = true),
            veredicto = Veredicto.Disparar,
            ahora = T0,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertTrue("urgente no se pisa nunca desde una notificacion", c.urgente)
        assertTrue("agendado si toma el valor nuevo del mensaje", c.agendado)
    }

    @Test
    fun registrarMensaje_noRetrocedeElRowId() {
        val estado = estadoCon(contacto(rowId = 9L))

        val repost = registrarMensaje(
            estado, mensaje(rowId = 4L), Veredicto.Ignorar(Motivo.NO_ES_MENSAJE_NUEVO), T0,
        )
        assertEquals(9L, repost.contactos.getValue(JID_A).ultimoRowId)

        val sinExtra = registrarMensaje(
            estado, mensaje(rowId = -1L), Veredicto.Ignorar(Motivo.NO_ES_MENSAJE_NUEVO), T0,
        )
        assertEquals("last_row_id -1 significa 'el extra no estaba': no puede pisar nada",
            9L, sinExtra.contactos.getValue(JID_A).ultimoRowId)
    }

    @Test
    fun registrarMensaje_registroCircularTiraLaEntrada21() {
        val viejas = (1..20).map {
            Entrada(
                cuando = T0.minusSeconds(it.toLong()),
                remitente = "viejo$it",
                veredicto = VEREDICTO_IGNORADO,
                motivo = "no armado",
            )
        }
        val estado = EstadoPersistido(registro = viejas)

        val nuevo = registrarMensaje(estado, mensaje(nombre = "Ana"), Veredicto.Disparar, T0)

        assertEquals(Constantes.TOPE_REGISTRO, nuevo.registro.size)
        assertEquals("Ana", nuevo.registro[0].remitente)   // mas reciente primero
        assertEquals("viejo1", nuevo.registro[1].remitente)
        assertEquals("viejo19", nuevo.registro[19].remitente)
        assertFalse("la entrada 21 se cae por el fondo", nuevo.registro.any { it.remitente == "viejo20" })
    }

    @Test
    fun registrarMensaje_resuelvePendientePorNombreNormalizado() {
        val estado = EstadoPersistido(config = Config(pendientesPorNombre = setOf("mama", "jorge")))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(nombre = "Mamá 💚"),
            veredicto = Veredicto.Ignorar(Motivo.REMITENTE_DESCONOCIDO),
            ahora = T0,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertTrue("el pendiente \"mama\" tiene que dejar el contacto en urgente=true", c.urgente)
        assertEquals("el nombre crudo se guarda tal cual, solo para mostrar", "Mamá 💚", c.nombreVisible)
        assertEquals("el pendiente resuelto sale de la lista", setOf("jorge"), nuevo.config.pendientesPorNombre)
    }

    @Test
    fun registrarMensaje_noResuelvePendienteQueNoCoincide() {
        val estado = EstadoPersistido(config = Config(pendientesPorNombre = setOf("jorge")))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(nombre = "Jorgelina"),
            veredicto = Veredicto.Ignorar(Motivo.REMITENTE_DESCONOCIDO),
            ahora = T0,
        )

        assertFalse("la coincidencia es igualdad exacta del normalizado, nunca por prefijo",
            nuevo.contactos.getValue(JID_A).urgente)
        assertEquals(setOf("jorge"), nuevo.config.pendientesPorNombre)
    }

    // ---------- sembrar ----------

    @Test
    fun sembrar_avanzaRowIdSinTocarRegistroNiUrgente() {
        val despues = T0.plusSeconds(7200)
        val entradaVieja = Entrada(T0, "Ana", VEREDICTO_DISPARO, MOTIVO_DISPARO)
        val estado = estadoCon(
            contacto(nombre = "Ana", urgente = true, visto = T0, rowId = 5L),
            registro = listOf(entradaVieja),
        )

        val nuevo = sembrar(estado, listOf(mensaje(nombre = "NOMBRE_DISTINTO", rowId = 11L)), despues)

        val c = nuevo.contactos.getValue(JID_A)
        assertEquals(11L, c.ultimoRowId)
        assertTrue("sembrar no puede pisar urgente=true", c.urgente)
        assertEquals("sembrar no es evidencia de haberlo visto ahora", T0, c.vistoPorUltimaVez)
        assertEquals("sembrar no pisa nombreVisible: la notificacion vieja no debe renombrar",
            "Ana", c.nombreVisible)
        assertEquals("sembrar no escribe en el registro", listOf(entradaVieja), nuevo.registro)
    }

    @Test
    fun sembrar_creaContactoNuevoSinMarcarUrgenteNiResolverPendientes() {
        val estado = EstadoPersistido(config = Config(pendientesPorNombre = setOf("ana")))

        val nuevo = sembrar(estado, listOf(mensaje(nombre = "Ana", agendado = true, rowId = 3L)), T0)

        val c = nuevo.contactos.getValue(JID_A)
        assertFalse("el sembrado nunca marca urgente (spec §7.3)", c.urgente)
        assertEquals("el pendiente sigue pendiente", setOf("ana"), nuevo.config.pendientesPorNombre)
        assertEquals(3L, c.ultimoRowId)
        assertEquals(T0, c.vistoPorUltimaVez)
        assertTrue(c.agendado)
        assertTrue(nuevo.registro.isEmpty())
    }

    @Test
    fun sembrar_noRetrocedeYPliegaVariosMensajesDelMismoChat() {
        val estado = estadoCon(contacto(rowId = 8L))

        val nuevo = sembrar(
            estado,
            listOf(
                mensaje(rowId = 2L),
                mensaje(rowId = 12L),
                mensaje(jid = JID_B, nombre = "Beto", rowId = 4L),
            ),
            T0,
        )

        assertEquals(12L, nuevo.contactos.getValue(JID_A).ultimoRowId)
        assertEquals(4L, nuevo.contactos.getValue(JID_B).ultimoRowId)
        assertEquals(2, nuevo.contactos.size)
    }

    @Test
    fun sembrar_noRetrocedeRowIdEnContactoExistente() {
        val estado = estadoCon(contacto(rowId = 9L))

        val nuevo = sembrar(estado, listOf(mensaje(rowId = 4L)), T0)

        assertEquals("un rowId menor no puede pisar el existente",
            9L, nuevo.contactos.getValue(JID_A).ultimoRowId)
    }

    @Test
    fun sembrar_avanzaDesdeInitialRowIdNegativo() {
        val estado = estadoCon(contacto(rowId = -1L))

        val nuevo = sembrar(estado, listOf(mensaje(rowId = 4L)), T0)

        assertEquals("rowId inicial -1L avanza al primero que llega",
            4L, nuevo.contactos.getValue(JID_A).ultimoRowId)
    }

    @Test
    fun sembrar_conRowIdAusenteNoRetrocede() {
        val estado = estadoCon(contacto(rowId = 9L))

        val nuevo = sembrar(estado, listOf(mensaje(rowId = -1L)), T0)

        assertEquals("lastRowId = -1 significa 'el extra no estaba': no puede pisar nada",
            9L, nuevo.contactos.getValue(JID_A).ultimoRowId)
    }

    // ---------- marcarUrgente / pendientes ----------

    @Test
    fun marcarUrgente_jidInexistenteDevuelveElMismoEstado() {
        val estado = estadoCon(contacto())
        // El jid puede haber desaparecido entre que la UI lo pinto y el usuario lo toco.
        assertEquals(estado, marcarUrgente(estado, "9999@lid", true))
    }

    @Test
    fun marcarUrgente_marcaYDesmarca() {
        val estado = estadoCon(contacto(urgente = false))

        val marcado = marcarUrgente(estado, JID_A, true)
        assertTrue(marcado.contactos.getValue(JID_A).urgente)

        val desmarcado = marcarUrgente(marcado, JID_A, false)
        assertFalse(desmarcado.contactos.getValue(JID_A).urgente)

        assertFalse("el estado de entrada nunca se muta", estado.contactos.getValue(JID_A).urgente)
    }

    @Test
    fun agregarPendiente_normalizaIgnoraVacioYNoDuplica() {
        val uno = agregarPendiente(EstadoPersistido(), "  Tía  Ángela 🎈 ")
        assertEquals(setOf("tia angela"), uno.config.pendientesPorNombre)

        val repetido = agregarPendiente(uno, "TIA ANGELA")
        assertEquals("se guarda normalizado, asi que no puede duplicarse",
            setOf("tia angela"), repetido.config.pendientesPorNombre)

        val vacio = agregarPendiente(EstadoPersistido(), "   🎈 ")
        assertTrue("un nombre que normaliza a vacio no entra", vacio.config.pendientesPorNombre.isEmpty())
    }

    @Test
    fun quitarPendiente_normalizaYEsInocuoSiNoEsta() {
        val estado = EstadoPersistido(
            config = Config(pendientesPorNombre = setOf("tia angela", "jorge")),
        )

        assertEquals(setOf("jorge"), quitarPendiente(estado, "  Tía Ángela ").config.pendientesPorNombre)
        assertEquals(estado, quitarPendiente(estado, "nadie"))
    }

    // ---------- consultas ----------

    @Test
    fun contactosDesatendidos_umbralDeTresDias() {
        val estado = estadoCon(
            contacto(jid = "a@lid", nombre = "Cinco dias",   urgente = true,
                     visto = T0.minus(Duration.ofDays(5))),
            contacto(jid = "b@lid", nombre = "Justo 3 dias", urgente = true,
                     visto = T0.minus(Duration.ofDays(3))),
            contacto(jid = "c@lid", nombre = "3 dias + 1ms", urgente = true,
                     visto = T0.minus(Duration.ofDays(3)).minusMillis(1)),
            contacto(jid = "d@lid", nombre = "Ayer",         urgente = true,
                     visto = T0.minus(Duration.ofDays(1))),
            contacto(jid = "e@lid", nombre = "No urgente",   urgente = false,
                     visto = T0.minus(Duration.ofDays(40))),
        )

        val desatendidos = contactosDesatendidos(estado, T0)

        // "mas de 3 dias" es estricto: el borde exacto (b) NO avisa, un milisegundo despues (c) si.
        // Un contacto no urgente no aparece nunca, por viejo que sea (e).
        // Orden: el mas abandonado primero.
        assertEquals(listOf("a@lid", "c@lid"), desatendidos.map { it.jid })
    }

    @Test
    fun contactosDesatendidos_desempataPorJidAscendente() {
        val mismovisto = T0.minus(Duration.ofDays(5))
        val estado = estadoCon(
            contacto(jid = "z@lid", nombre = "Z", urgente = true, visto = mismovisto),
            contacto(jid = "a@lid", nombre = "A", urgente = true, visto = mismovisto),
            contacto(jid = "m@lid", nombre = "M", urgente = true, visto = mismovisto),
        )

        val desatendidos = contactosDesatendidos(estado, T0)

        // Cuando vistoPorUltimaVez es igual, desempacar por jid ascendente para que la lista no baile.
        assertEquals(listOf("a@lid", "m@lid", "z@lid"), desatendidos.map { it.jid })
    }

    @Test
    fun contactosPorRecencia_ordenaDescendenteYDesempataPorJid() {
        val estado = estadoCon(
            contacto(jid = "a@lid", visto = T0.minusSeconds(10)),
            contacto(jid = "b@lid", visto = T0),
            contacto(jid = "c@lid", visto = T0.minusSeconds(500)),
        )
        assertEquals(listOf("b@lid", "a@lid", "c@lid"), contactosPorRecencia(estado).map { it.jid })

        val empate = estadoCon(
            contacto(jid = "z@lid", visto = T0),
            contacto(jid = "a@lid", visto = T0),
        )
        assertEquals("el empate se resuelve por jid para que la lista no baile",
            listOf("a@lid", "z@lid"), contactosPorRecencia(empate).map { it.jid })

        assertTrue(contactosPorRecencia(EstadoPersistido()).isEmpty())
    }
}
