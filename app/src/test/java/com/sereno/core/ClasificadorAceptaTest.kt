package com.sereno.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tanda A: lo que el Clasificador TIENE que aceptar, con el MensajeWa exacto que devuelve. */
class ClasificadorAceptaTest {

    private fun clasificar(raw: RawNotif) =
        Clasificador.clasificar(raw, PAQUETE_PROPIO, PAQUETES_PERMITIDOS)

    @Test
    fun mensaje_1a1_normal_produce_el_MensajeWa_esperado() {
        assertEquals(
            MensajeWa(
                jid = "5491122334455@s.whatsapp.net",
                nombreVisible = "Ana Gonzalez",
                texto = "llegamos en 10",
                agendado = true,
                lastRowId = 1042L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeIndividual),
        )
    }

    @Test
    fun contacto_lid_se_acepta_con_el_jid_crudo() {
        assertEquals(
            MensajeWa(
                jid = "192837465564738@lid",
                nombreVisible = "Bruno Diaz",
                texto = "llegamos en 10",
                agendado = false,
                lastRowId = 1043L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeLid),
        )
    }

    @Test
    fun whatsapp_business_se_acepta() {
        assertEquals(
            MensajeWa(
                jid = "5491199887766@s.whatsapp.net",
                nombreVisible = "Cliente Perez",
                texto = "llegamos en 10",
                agendado = true,
                lastRowId = 77L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeW4b),
        )
    }

    @Test
    fun mensaje_de_media_se_acepta_con_el_texto_placeholder_tal_cual() {
        assertEquals(
            MensajeWa(
                jid = "5491122334455@s.whatsapp.net",
                nombreVisible = "Ana Gonzalez",
                texto = "📷 Foto",
                agendado = true,
                lastRowId = 1042L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeConMedia),
        )
    }

    @Test
    fun sin_shortcutId_pero_con_el_extra_en_false_se_acepta_con_jid_por_nombre() {
        assertEquals(
            MensajeWa(
                jid = "nombre:Ana Gonzalez",
                nombreVisible = "Ana Gonzalez",
                texto = "llegamos en 10",
                agendado = true,
                lastRowId = 1042L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(sinShortcutConExtra),
        )
    }
}
