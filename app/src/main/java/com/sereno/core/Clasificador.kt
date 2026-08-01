package com.sereno.core

/**
 * Decide si una notificación es un mensaje 1-a-1 de WhatsApp (spec §7.1).
 *
 * WHITELIST, nunca lista negra: WhatsApp postea `MessagingStyle` para cosas que NO son mensajes de
 * chat (grupo suspendido, recordatorios, respuestas a estados), varias hasta con `shortcutId` de
 * JID. Filtrar por lista negra es perder.
 *
 * Puro: sin `android.*`, sin estado, sin reloj. Se prueba entero con JUnit (spec §11).
 */
object Clasificador {

    /** `Notification.CATEGORY_MESSAGE`, escrito como literal: core/ no importa android.*. */
    const val CATEGORIA_MENSAJE = "msg"

    /**
     * Prefijo del JID sintético que se usa cuando la notificación no trae `shortcutId`.
     * No puede colisionar con un JID real: todos terminan en `@s.whatsapp.net` o `@lid`.
     */
    const val PREFIJO_JID_POR_NOMBRE = "nombre:"

    /**
     * Canales por los que WhatsApp postea `MessagingStyle` que NO es un mensaje de chat:
     * `critical_app_alerts@1` (grupo suspendido) y `other_notifications@1` (recordatorios).
     * Son la única excepción negativa de la whitelist, y existe porque esas notificaciones son
     * indistinguibles de un mensaje real por cualquier otro campo (spec §7.1).
     */
    private val PREFIJOS_CANAL_EXCLUIDO = listOf("critical_app_alerts", "other_notifications")

    /**
     * U+2936 y U+2937 (las flechas ⤶ / ⤷): WhatsApp prefija con ellas el `Person` de una respuesta
     * a un estado. Van como escape Unicode porque las dos son visualmente casi idénticas y un
     * copy-paste las intercambia sin que se note.
     */
    private val PREFIJOS_RESPUESTA_ESTADO = listOf("\u2936", "\u2937")

    /** null = no es un mensaje 1-a-1 de WhatsApp. */
    fun clasificar(
        raw: RawNotif,
        paquetePropio: String,
        paquetesPermitidos: Set<String>,
    ): MensajeWa? {
        // 1. Paquete. El `!= paquetePropio` es aparte de la lista: sin él la notificación de
        //    alarma de Sereno se auto-alimenta (spec §7.1).
        if (raw.paquete !in paquetesPermitidos) return null
        if (raw.paquete == paquetePropio) return null

        // 2. Tipo de notificación.
        if (raw.esResumenDeGrupo) return null
        if (raw.categoria != CATEGORIA_MENSAJE) return null
        if (!raw.tieneMessagingStyle) return null

        // 3. Canal. startsWith, NUNCA equals: WhatsApp renueva los ids con sufijo incremental
        //    (`other_notifications@1`, `@2`, …) — spec §13.
        val canalId = raw.canalId.orEmpty()
        if (PREFIJOS_CANAL_EXCLUIDO.any { canalId.startsWith(it) }) return null

        // 4. Nombre. Sale del Person del último Message, nunca de android.title (spec §7.1);
        //    RawNotif directamente no trae el title, así que acá no hay a qué caer.
        val remitente = raw.remitente
        if (remitente.isNullOrBlank()) return null
        if (PREFIJOS_RESPUESTA_ESTADO.any { remitente.startsWith(it) }) return null
        // WhatsApp mete también los mensajes fromMe en la MessagingStyle, así que el "último
        // entrante" puede ser uno propio (spec §7.1).
        if (remitente == raw.nombrePropio) return null

        // 5. Tipo de chat.
        val jid = resolverJid(raw, remitente) ?: return null

        return MensajeWa(
            jid = jid,
            nombreVisible = remitente,
            texto = raw.textoUltimoMensaje,
            agendado = raw.agendado,
            lastRowId = raw.lastRowId,
            cuandoMs = raw.cuandoMs,
        )
    }

    /**
     * Identidad del chat: el `shortcutId`, siempre (spec §6). WhatsApp lo setea con el JID crudo,
     * y el sufijo dice qué tipo de chat es.
     */
    private fun resolverJid(raw: RawNotif, remitente: String): String? {
        val shortcutId = raw.shortcutId
        if (shortcutId != null) {
            val esIndividual = shortcutId.endsWith(Constantes.SUFIJO_INDIVIDUAL) ||
                shortcutId.endsWith(Constantes.SUFIJO_LID)
            // Descarta @g.us, @newsletter y status@broadcast sin nombrarlos: whitelist.
            return if (esIndividual) shortcutId else null
        }
        // Fallback del spec §7.1: solo si el extra android.isGroupConversation ESTABA presente
        // (null = ausente) y valía false. `MessagingStyle.isGroupConversation()` devuelve el
        // default y miente cuando el extra falta, por eso no alcanza con "no es true".
        if (raw.esConversacionDeGrupo != false) return null
        return PREFIJO_JID_POR_NOMBRE + remitente
    }
}
