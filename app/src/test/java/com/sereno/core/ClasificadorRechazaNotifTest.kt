package com.sereno.core

import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tanda C: el chat es 1-a-1, pero la notificación NO es un mensaje entrante (spec §7.1).
 * Son los casos que hacen que la lista negra no sirva: varios traen MessagingStyle, categoría
 * "msg" y un shortcutId de JID individual perfectamente válido.
 */
class ClasificadorRechazaNotifTest {

    private fun clasificar(raw: RawNotif) =
        Clasificador.clasificar(raw, PAQUETE_PROPIO, PAQUETES_PERMITIDOS)

    @Test
    fun resumen_de_grupo_se_rechaza() {
        assertNull("FLAG_GROUP_SUMMARY no es un mensaje", clasificar(resumenDeGrupo))
    }

    @Test
    fun canal_critical_app_alerts_se_rechaza() {
        assertNull("critical_app_alerts@1 es el aviso de grupo suspendido", clasificar(avisoGrupoSuspendido))
    }

    @Test
    fun canal_other_notifications_se_rechaza() {
        assertNull("other_notifications@1 es un recordatorio", clasificar(recordatorio))
    }

    /**
     * El id de canal se compara con startsWith, NUNCA con equals: WhatsApp renueva los ids con
     * sufijo incremental (spec §13). Un `critical_app_alerts@2` tiene que caer igual.
     */
    @Test
    fun canal_excluido_con_sufijo_nuevo_tambien_se_rechaza() {
        assertNull(
            "el sufijo del canal cambia con las versiones de WhatsApp",
            clasificar(rawNotif(canalId = "critical_app_alerts@2")),
        )
    }

    @Test
    fun respuesta_a_estado_se_rechaza() {
        assertNull("el Person prefijado con la flecha U+2936 es una respuesta a un estado", clasificar(respuestaAEstado))
    }

    @Test
    fun mensaje_propio_se_rechaza() {
        assertNull("el remitente resuelto es el nombre propio", clasificar(mensajePropio))
    }

    @Test
    fun notificacion_del_propio_paquete_se_rechaza_aunque_este_en_la_lista() {
        // Con com.sereno DENTRO de los paquetes permitidos, lo único que puede rechazarla es la
        // regla `pkg != paquetePropio`. Sin ella la alarma de Sereno se auto-alimenta (spec §7.1).
        assertNull(
            "la notificacion de la propia alarma no puede disparar la alarma",
            Clasificador.clasificar(notifDeSereno, PAQUETE_PROPIO, PAQUETES_PERMITIDOS + PAQUETE_PROPIO),
        )
    }

    @Test
    fun categoria_distinta_de_msg_se_rechaza() {
        assertNull("category != CATEGORY_MESSAGE", clasificar(categoriaNoMsg))
    }

    @Test
    fun sin_messaging_style_se_rechaza() {
        assertNull("sin MessagingStyle no hay mensaje que leer", clasificar(sinMessagingStyle))
    }

    @Test
    fun paquete_no_permitido_se_rechaza() {
        assertNull("el paquete no esta en Config.paquetes", clasificar(mensajeDeOtraApp))
    }

    @Test
    fun sin_remitente_se_rechaza() {
        assertNull("sin Person no hay nombre, y android.title no se usa", clasificar(sinRemitente))
    }

    @Test
    fun remitente_en_blanco_se_rechaza() {
        assertNull("un Person con solo espacios no sirve como nombre", clasificar(remitenteEnBlanco))
    }
}
