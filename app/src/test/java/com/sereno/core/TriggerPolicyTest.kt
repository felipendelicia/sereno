package com.sereno.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Matriz de spec §7.2. El orden de evaluacion esta CONGELADO en el contrato, asi que ademas
 * de cada regla suelta se prueban las precedencias: cuando dos reglas aplican a la vez, el
 * motivo que se muestra tiene que ser el de la regla mas temprana.
 *
 * Cada caso verifica el veredicto Y el motivo de una sola vez, porque `Veredicto.Ignorar`
 * es data class y su igualdad incluye el motivo. El motivo es lo que el usuario lee en el
 * bloque Registro (spec §9.4), por eso los textos literales estan fijados en el ultimo test.
 */
class TriggerPolicyTest {

    private val zona: ZoneId = ZoneId.of("America/Argentina/Buenos_Aires")

    /** Martes 4 de agosto de 2026, 10:00. Cae ADENTRO de `laboral`. */
    private val martes10: Instant = LocalDateTime.of(2026, 8, 4, 10, 0).atZone(zona).toInstant()

    /** El mismo martes a las 22:00. Cae AFUERA de `laboral`. */
    private val martes22: Instant = LocalDateTime.of(2026, 8, 4, 22, 0).atZone(zona).toInstant()

    private val laboral = Horario(
        dias = setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        ),
        desde = LocalTime.of(9, 0),
        hasta = LocalTime.of(18, 0),
    )

    /** Misma franja horaria que `laboral` pero en dias que no incluyen el martes. */
    private val finDeSemana = Horario(
        dias = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
        desde = LocalTime.of(9, 0),
        hasta = LocalTime.of(18, 0),
    )

    private val jidAna = "5491122334455@s.whatsapp.net"

    private fun unaConfig(armadoManual: Boolean = false, horario: Horario? = null) =
        Config(armadoManual = armadoManual, horario = horario)

    private fun unContacto(urgente: Boolean = true, ultimoRowId: Long = 100L) = Contacto(
        jid = jidAna,
        nombreVisible = "Ana",
        agendado = true,
        urgente = urgente,
        vistoPorUltimaVez = martes10,
        ultimoRowId = ultimoRowId,
    )

    private fun unEstado(alarmaSonando: Boolean = false, contacto: Contacto? = unContacto()) =
        EstadoObservado(alarmaSonando = alarmaSonando, contacto = contacto)

    /** Por defecto rowId 101 > 100 del contacto: pasa la regla 5. */
    private fun unMensaje(lastRowId: Long = 101L, cuandoMs: Long) = MensajeWa(
        jid = jidAna,
        nombreVisible = "Ana",
        texto = "che, atendeme",
        agendado = true,
        lastRowId = lastRowId,
        cuandoMs = cuandoMs,
    )

    /**
     * Por defecto el mensaje tiene `when` == `ahora`, o sea recien llegado: asi el unico
     * caso que activa la regla 6 es el que la pasa explicita.
     */
    private fun veredictoDe(
        config: Config,
        estado: EstadoObservado = unEstado(),
        ahora: Instant = martes10,
        mensaje: MensajeWa = unMensaje(cuandoMs = ahora.toEpochMilli()),
    ): Veredicto = TriggerPolicy.decidir(mensaje, config, estado, ahora, zona)

    private fun assertIgnora(motivoEsperado: Motivo, veredicto: Veredicto) {
        assertEquals(Veredicto.Ignorar(motivoEsperado), veredicto)
    }

    private fun assertDispara(veredicto: Veredicto) {
        assertEquals(Veredicto.Disparar, veredicto)
    }

    // ------------------------------------------------------------------
    // Grupo A — regla 1: armado efectivo
    // armadoEfectivo = armadoManual || (horario != null && ahora en horario)
    // ------------------------------------------------------------------

    @Test
    fun desarmado_y_sin_horario_ignora_por_NO_ARMADO() {
        assertIgnora(
            Motivo.NO_ARMADO,
            veredictoDe(config = unaConfig(armadoManual = false, horario = null)),
        )
    }

    @Test
    fun desarmado_con_horario_pero_ahora_afuera_de_la_franja_ignora_por_FUERA_DE_HORARIO() {
        assertIgnora(
            Motivo.FUERA_DE_HORARIO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                ahora = martes22,
            ),
        )
    }

    @Test
    fun desarmado_con_horario_de_fin_de_semana_un_martes_ignora_por_FUERA_DE_HORARIO() {
        assertIgnora(
            Motivo.FUERA_DE_HORARIO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = finDeSemana),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun armado_manual_sin_horario_dispara() {
        assertDispara(veredictoDe(config = unaConfig(armadoManual = true, horario = null)))
    }

    @Test
    fun armado_manual_dispara_aunque_ahora_este_fuera_del_horario() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true, horario = laboral),
                ahora = martes22,
            ),
        )
    }

    @Test
    fun armado_por_horario_dentro_de_la_franja_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun desarmado_sin_horario_gana_sobre_remitente_desconocido() {
        assertIgnora(
            Motivo.NO_ARMADO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = null),
                estado = unEstado(contacto = null),
            ),
        )
    }

    @Test
    fun fuera_de_horario_gana_sobre_alarma_sonando() {
        assertIgnora(
            Motivo.FUERA_DE_HORARIO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                estado = unEstado(alarmaSonando = true),
                ahora = martes22,
            ),
        )
    }

    // ------------------------------------------------------------------
    // Grupo B — reglas 2 y 3: el remitente
    // ------------------------------------------------------------------

    @Test
    fun armado_manual_con_contacto_desconocido_ignora_por_REMITENTE_DESCONOCIDO() {
        assertIgnora(
            Motivo.REMITENTE_DESCONOCIDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = null),
            ),
        )
    }

    @Test
    fun armado_por_horario_con_contacto_desconocido_ignora_por_REMITENTE_DESCONOCIDO() {
        assertIgnora(
            Motivo.REMITENTE_DESCONOCIDO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                estado = unEstado(contacto = null),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun armado_manual_con_contacto_no_urgente_ignora_por_REMITENTE_NO_URGENTE() {
        assertIgnora(
            Motivo.REMITENTE_NO_URGENTE,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(urgente = false)),
            ),
        )
    }

    @Test
    fun armado_por_horario_con_contacto_no_urgente_ignora_por_REMITENTE_NO_URGENTE() {
        assertIgnora(
            Motivo.REMITENTE_NO_URGENTE,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                estado = unEstado(contacto = unContacto(urgente = false)),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun remitente_desconocido_gana_sobre_alarma_sonando() {
        assertIgnora(
            Motivo.REMITENTE_DESCONOCIDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(alarmaSonando = true, contacto = null),
            ),
        )
    }

    @Test
    fun remitente_no_urgente_gana_sobre_repost_con_el_mismo_rowId() {
        assertIgnora(
            Motivo.REMITENTE_NO_URGENTE,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(urgente = false, ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 100L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Grupo C — regla 4: la alarma ya esta sonando (rafaga, spec §10)
    // ------------------------------------------------------------------

    @Test
    fun armado_con_urgente_y_alarma_sonando_ignora_por_ALARMA_SONANDO() {
        assertIgnora(
            Motivo.ALARMA_SONANDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(alarmaSonando = true),
            ),
        )
    }

    @Test
    fun alarma_sonando_gana_sobre_repost_de_mensaje_viejo() {
        assertIgnora(
            Motivo.ALARMA_SONANDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(alarmaSonando = true, contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(
                    lastRowId = 100L,
                    cuandoMs = martes10.toEpochMilli() - 300_000L,
                ),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Grupo D — regla 5: antirrebote por `last_row_id`
    // ------------------------------------------------------------------

    @Test
    fun rowId_mayor_al_del_contacto_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 101L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_igual_al_del_contacto_ignora_por_NO_ES_MENSAJE_NUEVO() {
        assertIgnora(
            Motivo.NO_ES_MENSAJE_NUEVO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 100L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_menor_al_del_contacto_ignora_por_NO_ES_MENSAJE_NUEVO() {
        assertIgnora(
            Motivo.NO_ES_MENSAJE_NUEVO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 99L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_ausente_menos_uno_no_bloquea_y_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 500L)),
                mensaje = unMensaje(lastRowId = -1L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_cero_contra_contacto_recien_creado_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = -1L)),
                mensaje = unMensaje(lastRowId = 0L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun repost_de_mensaje_viejo_reporta_NO_ES_MENSAJE_NUEVO_y_no_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.NO_ES_MENSAJE_NUEVO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(
                    lastRowId = 100L,
                    cuandoMs = martes10.toEpochMilli() - 300_000L,
                ),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Grupo E — regla 6: `when` viejo. Constantes.VENTANA_MENSAJE_VIEJO_MS == 120_000
    // El `when` de WhatsApp es el timestamp DEL MENSAJE, no del posteo (spec §7.2).
    // ------------------------------------------------------------------

    @Test
    fun mensaje_de_hace_119999_ms_esta_adentro_de_la_ventana_y_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 119_999L),
            ),
        )
    }

    @Test
    fun mensaje_de_hace_exactamente_120000_ms_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 120_000L),
            ),
        )
    }

    @Test
    fun mensaje_de_hace_120001_ms_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 120_001L),
            ),
        )
    }

    @Test
    fun mensaje_con_when_en_el_futuro_dispara() {
        // Reloj del telefono corrido respecto del servidor: la diferencia da negativa y
        // negativo nunca es >= 120_000, asi que no bloquea.
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() + 60_000L),
            ),
        )
    }

    @Test
    fun mensaje_viejo_con_rowId_ausente_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 500L)),
                ahora = martes10,
                mensaje = unMensaje(
                    lastRowId = -1L,
                    cuandoMs = martes10.toEpochMilli() - 600_000L,
                ),
            ),
        )
    }

    @Test
    fun armado_por_horario_con_urgente_y_mensaje_viejo_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 3_600_000L),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Grupo F — el motivo es texto de UI: se fija literal
    // ------------------------------------------------------------------

    @Test
    fun los_textos_de_los_motivos_son_los_que_se_muestran_en_el_registro() {
        assertEquals("no armado", Motivo.NO_ARMADO.texto)
        assertEquals("fuera de horario", Motivo.FUERA_DE_HORARIO.texto)
        assertEquals("remitente nuevo", Motivo.REMITENTE_DESCONOCIDO.texto)
        assertEquals("no marcado como urgente", Motivo.REMITENTE_NO_URGENTE.texto)
        assertEquals("la alarma ya estaba sonando", Motivo.ALARMA_SONANDO.texto)
        assertEquals("repost, no es mensaje nuevo", Motivo.NO_ES_MENSAJE_NUEVO.texto)
        assertEquals("mensaje viejo (sincronizacion)", Motivo.MENSAJE_VIEJO.texto)
    }
}
