package com.sereno.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tabla de decision del id de canal de alarma (spec §9).
 *
 * Regla en una linea: se versiona a `sereno_alarma_v2` SOLO cuando el permiso de politica de
 * notificaciones aparece DESPUES de que el canal base ya existia sin `bypassDnd`. Una vez
 * migrado, nunca se vuelve al base.
 */
class CanalesTest {

    @Test
    fun `sin ningun canal creado usa el id base`() {
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = false,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = false,
            ),
        )
    }

    @Test
    fun `sin canales creados y con la politica ya concedida sigue usando el id base`() {
        // No hace falta versionar: el canal se va a crear de cero YA con setBypassDnd(true).
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = false,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = true,
            ),
        )
    }

    @Test
    fun `canal base sin bypass y sin politica se queda en el base`() {
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = false,
            ),
        )
    }

    @Test
    fun `politica concedida DESPUES de crear el canal base fuerza el v2`() {
        assertEquals(
            "sereno_alarma_v2",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = true,
            ),
        )
    }

    @Test
    fun `canal base que ya hace bypass no se migra`() {
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = true,
                existeV2 = false,
                politicaConcedida = true,
            ),
        )
    }

    @Test
    fun `una vez migrado a v2 no se vuelve al base aunque se revoque la politica`() {
        assertEquals(
            "sereno_alarma_v2",
            idCanalAlarmaVigente(
                existeBase = false,
                baseHaceBypassDnd = false,
                existeV2 = true,
                politicaConcedida = false,
            ),
        )
    }

    @Test
    fun `si existen los dos canales gana el v2`() {
        assertEquals(
            "sereno_alarma_v2",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = false,
                existeV2 = true,
                politicaConcedida = true,
            ),
        )
    }
}
