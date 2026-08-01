package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Si `hasta <= desde` la franja cruza la medianoche y `dias` refiere al dia en que ARRANCA.
 * Ej: dias={VIERNES}, desde=22:00, hasta=02:00 cubre viernes 22:00 -> sabado 02:00.
 * `desde` incluido, `hasta` excluido.
 */
fun Horario.contiene(ahora: Instant, zona: ZoneId): Boolean {
    val local = ahora.atZone(zona)
    val hora: LocalTime = local.toLocalTime()
    val dia: DayOfWeek = local.dayOfWeek
    return if (hasta > desde) {
        // Franja normal: empieza y termina el mismo dia.
        dia in dias && hora >= desde && hora < hasta
    } else {
        // Cruza la medianoche. Son dos tramos: el de la noche pertenece al dia que arranca,
        // el de la madrugada al dia SIGUIENTE al que arranca (por eso `dia.minus(1L)`).
        (dia in dias && hora >= desde) || (dia.minus(1L) in dias && hora < hasta)
    }
}

/** spec §7.2: armado efectivo = switch manual OR franja horaria activa. */
fun armadoEfectivo(config: Config, ahora: Instant, zona: ZoneId): Boolean =
    config.armadoManual || config.horario?.contiene(ahora, zona) == true

/**
 * Texto del bloque Armado (spec §9.2). Ej: "Armado hasta las 18:00",
 * "Desarmado — se arma solo lun a vie 9:00", "Desarmado".
 */
fun descripcionArmado(config: Config, ahora: Instant, zona: ZoneId): String {
    val horario = config.horario
    return when {
        // El switch manual no vence solo: prometer una hora de fin seria mentir.
        config.armadoManual -> "Armado"
        horario != null && horario.contiene(ahora, zona) ->
            "Armado hasta las ${aTexto(horario.hasta)}"
        horario != null ->
            "Desarmado — se arma solo ${diasATexto(horario.dias)} ${aTexto(horario.desde)}"
        else -> "Desarmado"
    }
}

/** "9:00" y "18:00": sin cero a la izquierda, como en los ejemplos del spec §9.2. */
private val FORMATO_HORA: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm", Locale.ROOT)

private fun aTexto(hora: LocalTime): String = hora.format(FORMATO_HORA)

/** Sin tildes, igual que el resto de los textos del proyecto. */
private val ABREVIATURAS: Map<DayOfWeek, String> = mapOf(
    DayOfWeek.MONDAY to "lun",
    DayOfWeek.TUESDAY to "mar",
    DayOfWeek.WEDNESDAY to "mie",
    DayOfWeek.THURSDAY to "jue",
    DayOfWeek.FRIDAY to "vie",
    DayOfWeek.SATURDAY to "sab",
    DayOfWeek.SUNDAY to "dom",
)

/** "lun a vie" si son un tramo corrido de 3 o mas, si no "lun, mie, vie". */
private fun diasATexto(dias: Set<DayOfWeek>): String {
    if (dias.isEmpty()) return "nunca"
    val ordenados = DayOfWeek.values().filter { it in dias }
    if (ordenados.size == 7) return "todos los dias"
    val corrido = ordenados.size >= 3 &&
        ordenados.last().value - ordenados.first().value == ordenados.size - 1
    return if (corrido) {
        "${ABREVIATURAS.getValue(ordenados.first())} a ${ABREVIATURAS.getValue(ordenados.last())}"
    } else {
        ordenados.joinToString(", ") { ABREVIATURAS.getValue(it) }
    }
}
