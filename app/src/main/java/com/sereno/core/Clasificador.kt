package com.sereno.core

/**
 * Decide si una notificación es un mensaje 1-a-1 de WhatsApp (spec §7.1).
 *
 * WHITELIST, nunca lista negra: WhatsApp postea `MessagingStyle` para cosas que NO son mensajes de
 * chat (grupo suspendido, recordatorios, respuestas a estados), varias hasta con `shortcutId` de
 * JID. Filtrar por lista negra es perder.
 */
object Clasificador {

    /** `Notification.CATEGORY_MESSAGE`, escrito como literal: core/ no importa android.*. */
    const val CATEGORIA_MENSAJE = "msg"

    /**
     * Prefijo del JID sintético que se usa cuando la notificación no trae `shortcutId`.
     * No puede colisionar con un JID real: todos terminan en `@s.whatsapp.net` o `@lid`.
     */
    const val PREFIJO_JID_POR_NOMBRE = "nombre:"

    /** null = no es un mensaje 1-a-1 de WhatsApp. */
    fun clasificar(
        raw: RawNotif,
        paquetePropio: String,
        paquetesPermitidos: Set<String>,
    ): MensajeWa? {
        val remitente = raw.remitente
        if (remitente.isNullOrBlank()) return null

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
