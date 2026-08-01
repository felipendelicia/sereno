package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HorariosTest {

    private val zona: ZoneId = ZoneId.of("America/Argentina/Buenos_Aires")

    /** 2026-08-03 es lunes, 2026-08-07 viernes, 2026-08-08 sabado, 2026-08-09 domingo. */
    private fun momento(dia: Int, hora: Int, minuto: Int): Instant =
        ZonedDateTime.of(
            LocalDate.of(2026, 8, dia),
            LocalTime.of(hora, minuto),
            zona,
        ).toInstant()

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

    /** Cruza la medianoche: viernes 22:00 -> sabado 02:00. */
    private val nocturno = Horario(
        dias = setOf(DayOfWeek.FRIDAY),
        desde = LocalTime.of(22, 0),
        hasta = LocalTime.of(2, 0),
    )

    // --- Horario.contiene, franja normal ---

    @Test
    fun franjaNormalContieneUnaHoraDelMedio() {
        assertTrue(laboral.contiene(momento(3, 12, 30), zona))
    }

    @Test
    fun elBordeDesdeEstaIncluido() {
        assertTrue(laboral.contiene(momento(3, 9, 0), zona))
    }

    @Test
    fun unMinutoAntesDeDesdeNoEntra() {
        assertFalse(laboral.contiene(momento(3, 8, 59), zona))
    }

    @Test
    fun elBordeHastaEstaExcluido() {
        assertFalse(laboral.contiene(momento(3, 18, 0), zona))
    }

    @Test
    fun unMinutoAntesDeHastaSiEntra() {
        assertTrue(laboral.contiene(momento(3, 17, 59), zona))
    }

    @Test
    fun unDiaQueNoEstaEnDiasNoEntraNiEnHorario() {
        // Domingo 12:30, plena franja horaria, pero el domingo no esta en `dias`.
        assertFalse(laboral.contiene(momento(9, 12, 30), zona))
    }

    // --- Horario.contiene, franja que cruza la medianoche ---

    @Test
    fun franjaNocturnaContieneLaNocheDelDiaQueArranca() {
        assertTrue(nocturno.contiene(momento(7, 23, 30), zona))
    }

    @Test
    fun franjaNocturnaContieneLaMadrugadaDelDiaSiguiente() {
        assertTrue(nocturno.contiene(momento(8, 1, 30), zona))
    }

    @Test
    fun franjaNocturnaExcluyeElBordeHastaDeLaMadrugada() {
        assertFalse(nocturno.contiene(momento(8, 2, 0), zona))
    }

    @Test
    fun franjaNocturnaNoContieneLaNocheDelDiaSiguiente() {
        // Sabado 23:30: el sabado no esta en `dias` y ya paso la madrugada del viernes.
        assertFalse(nocturno.contiene(momento(8, 23, 30), zona))
    }

    @Test
    fun franjaNocturnaNoContieneLaTardeDelDiaQueArranca() {
        assertFalse(nocturno.contiene(momento(7, 21, 59), zona))
    }

    // --- armadoEfectivo ---

    @Test
    fun armadoEfectivoPorHorarioSinSwitchManual() {
        val config = Config(armadoManual = false, horario = laboral)
        assertTrue(armadoEfectivo(config, momento(3, 12, 0), zona))
    }

    @Test
    fun armadoManualGanaAunFueraDeHorario() {
        // Domingo 03:00: el horario no cubre nada, pero el switch manual esta puesto.
        val config = Config(armadoManual = true, horario = laboral)
        assertTrue(armadoEfectivo(config, momento(9, 3, 0), zona))
    }

    @Test
    fun sinSwitchManualYFueraDeHorarioNoEstaArmado() {
        val config = Config(armadoManual = false, horario = laboral)
        assertFalse(armadoEfectivo(config, momento(9, 3, 0), zona))
    }

    @Test
    fun sinSwitchManualYSinHorarioNuncaEstaArmado() {
        assertFalse(armadoEfectivo(Config(), momento(3, 12, 0), zona))
    }

    // --- descripcionArmado ---

    @Test
    fun descripcionArmadoPorHorarioDiceHastaCuando() {
        val config = Config(armadoManual = false, horario = laboral)
        assertEquals("Armado hasta las 18:00", descripcionArmado(config, momento(3, 12, 0), zona))
    }

    @Test
    fun descripcionDesarmadoConHorarioDiceCuandoSeArma() {
        val config = Config(armadoManual = false, horario = laboral)
        assertEquals(
            "Desarmado — se arma solo lun a vie 9:00",
            descripcionArmado(config, momento(9, 12, 0), zona),
        )
    }

    @Test
    fun descripcionDesarmadoSinHorarioEsSoloDesarmado() {
        assertEquals("Desarmado", descripcionArmado(Config(), momento(3, 12, 0), zona))
    }

    @Test
    fun descripcionArmadoManualNoPrometeUnaHoraDeFin() {
        // El switch manual no vence: seria mentira decir "hasta las 18:00".
        val config = Config(armadoManual = true, horario = laboral)
        assertEquals("Armado", descripcionArmado(config, momento(3, 12, 0), zona))
    }

    @Test
    fun descripcionConDiasNoContiguosLosListaUnoPorUno() {
        val salteado = Horario(
            dias = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            desde = LocalTime.of(14, 30),
            hasta = LocalTime.of(20, 0),
        )
        assertEquals(
            "Desarmado — se arma solo lun, mie, vie 14:30",
            descripcionArmado(Config(horario = salteado), momento(9, 12, 0), zona),
        )
    }

    @Test
    fun descripcionConLosSieteDiasDiceTodosLosDias() {
        val siempre = Horario(
            dias = DayOfWeek.values().toSet(),
            desde = LocalTime.of(23, 0),
            hasta = LocalTime.of(23, 30),
        )
        assertEquals(
            "Desarmado — se arma solo todos los dias 23:00",
            descripcionArmado(Config(horario = siempre), momento(3, 12, 0), zona),
        )
    }
}
