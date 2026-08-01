package com.sereno.core

import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tanda B: se rechaza por el TIPO DE CHAT, o sea por el sufijo del JID (spec §7.1).
 * Solo `@s.whatsapp.net` y `@lid` son chats 1-a-1.
 */
class ClasificadorRechazaChatTest {

    private fun clasificar(raw: RawNotif) =
        Clasificador.clasificar(raw, PAQUETE_PROPIO, PAQUETES_PERMITIDOS)

    @Test
    fun grupo_gus_se_rechaza() {
        assertNull("un @g.us no es un chat 1-a-1", clasificar(mensajeGrupo))
    }

    @Test
    fun newsletter_se_rechaza() {
        assertNull("un @newsletter no es un chat 1-a-1", clasificar(mensajeNewsletter))
    }

    @Test
    fun status_broadcast_se_rechaza() {
        assertNull("status@broadcast no es un chat 1-a-1", clasificar(mensajeEstado))
    }

    @Test
    fun sin_shortcutId_y_sin_el_extra_se_rechaza() {
        assertNull(
            "sin el extra android.isGroupConversation no se puede afirmar que sea 1-a-1",
            clasificar(sinShortcutSinExtra),
        )
    }

    @Test
    fun sin_shortcutId_pero_con_el_extra_en_true_se_rechaza() {
        assertNull(
            "esConversacionDeGrupo=true indica que es un chat de grupo, no 1-a-1",
            clasificar(sinShortcutGrupo),
        )
    }
}
