package com.sereno.core

/**
 * Banco de fixtures del Clasificador (spec §11).
 *
 * Reglas del banco:
 *  - `rawNotif()` sin argumentos ES el caso feliz: un mensaje 1-a-1 normal de WhatsApp.
 *  - Cada fixture de rechazo cambia UN SOLO campo respecto del caso feliz, para que el test
 *    pruebe exactamente la regla que dice probar y ninguna otra.
 *  - Los valores salen de los bundles reales documentados en el spec, no son inventados.
 */

/** Nuestro propio applicationId. Nunca puede clasificar como mensaje (spec §7.1). */
const val PAQUETE_PROPIO = "com.sereno"

/** Los paquetes por defecto de Config: WhatsApp y WhatsApp Business. */
val PAQUETES_PERMITIDOS: Set<String> = Config().paquetes

/** 2026-08-01T00:00:00Z en epoch millis. Valor fijo: los tests no dependen del reloj. */
const val CUANDO_MS = 1_785_542_400_000L

/**
 * Constructor de RawNotif con TODOS los defaults en un caso válido. Cada test override solo el
 * campo que le interesa.
 */
fun rawNotif(
    paquete: String = "com.whatsapp",
    shortcutId: String? = "5491122334455@s.whatsapp.net",
    categoria: String? = "msg",
    canalId: String? = "individual_chat_defaults",
    esResumenDeGrupo: Boolean = false,
    esConversacionDeGrupo: Boolean? = false,
    tieneMessagingStyle: Boolean = true,
    remitente: String? = "Ana Gonzalez",
    textoUltimoMensaje: String? = "llegamos en 10",
    nombrePropio: String? = "Felipe",
    agendado: Boolean = true,
    lastRowId: Long = 1042L,
    cuandoMs: Long = CUANDO_MS,
): RawNotif = RawNotif(
    paquete = paquete,
    shortcutId = shortcutId,
    categoria = categoria,
    canalId = canalId,
    esResumenDeGrupo = esResumenDeGrupo,
    esConversacionDeGrupo = esConversacionDeGrupo,
    tieneMessagingStyle = tieneMessagingStyle,
    remitente = remitente,
    textoUltimoMensaje = textoUltimoMensaje,
    nombrePropio = nombrePropio,
    agendado = agendado,
    lastRowId = lastRowId,
    cuandoMs = cuandoMs,
)

// ---------------------------------------------------------------------------
// Casos que SE ACEPTAN
// ---------------------------------------------------------------------------

/** 1. Mensaje 1-a-1 normal. El caso feliz: todo lo demás se mide contra éste. */
val mensajeIndividual: RawNotif = rawNotif()

/**
 * 2. Contacto con privacidad de número: el JID es `@lid` y no expone el teléfono (spec §6).
 * `agendado = false` porque WhatsApp no puede matchearlo contra la agenda sin el número.
 */
val mensajeLid: RawNotif = rawNotif(
    shortcutId = "192837465564738@lid",
    remitente = "Bruno Diaz",
    agendado = false,
    lastRowId = 1043L,
)

/** 3. WhatsApp Business. Está en la lista por defecto y se acepta igual (spec §13). */
val mensajeW4b: RawNotif = rawNotif(
    paquete = "com.whatsapp.w4b",
    shortcutId = "5491199887766@s.whatsapp.net",
    remitente = "Cliente Perez",
    lastRowId = 77L,
)

/**
 * 4. Mensaje de media: el texto es el placeholder localizado que arma WhatsApp, no el contenido.
 * Se acepta igual: Sereno dispara por remitente, nunca por contenido (spec §10).
 */
val mensajeConMedia: RawNotif = rawNotif(textoUltimoMensaje = "📷 Foto")

/**
 * 5. Sin `shortcutId` pero con el extra `android.isGroupConversation` presente y en false.
 * Es el fallback del spec §7.1 y se acepta.
 */
val sinShortcutConExtra: RawNotif = rawNotif(shortcutId = null, esConversacionDeGrupo = false)

// ---------------------------------------------------------------------------
// Casos que SE RECHAZAN por el tipo de chat
// ---------------------------------------------------------------------------

/** 6. Grupo: el JID termina en `@g.us`. Los grupos están fuera de alcance (spec §4). */
val mensajeGrupo: RawNotif = rawNotif(shortcutId = "120363021234567890@g.us")

/** 7. Canal / newsletter: el JID termina en `@newsletter`. */
val mensajeNewsletter: RawNotif = rawNotif(shortcutId = "120363099887766554@newsletter")

/** 8. Estado (status): el JID es literalmente `status@broadcast`. */
val mensajeEstado: RawNotif = rawNotif(shortcutId = "status@broadcast")

/**
 * 9. Sin `shortcutId` y SIN el extra `android.isGroupConversation`: se rechaza.
 * El `containsKey` importa — `MessagingStyle.isGroupConversation()` devuelve el default (false)
 * y MIENTE si el extra falta (spec §7.1). `null` acá significa "el extra no estaba".
 */
val sinShortcutSinExtra: RawNotif = rawNotif(shortcutId = null, esConversacionDeGrupo = null)

/**
 * 9b. Sin `shortcutId` pero con el extra `android.isGroupConversation` presente y en true:
 * se rechaza. Prueba la rama `if (raw.esConversacionDeGrupo != false) return null`.
 */
val sinShortcutGrupo: RawNotif = rawNotif(shortcutId = null, esConversacionDeGrupo = true)

// ---------------------------------------------------------------------------
// Casos que SE RECHAZAN por el tipo de notificación
// ---------------------------------------------------------------------------

/** 10. Resumen de grupo de notificaciones (`FLAG_GROUP_SUMMARY`). */
val resumenDeGrupo: RawNotif = rawNotif(esResumenDeGrupo = true)

/**
 * 11. Aviso de "grupo suspendido": canal `critical_app_alerts@1`. Trae MessagingStyle Y un
 * shortcutId de JID individual perfectamente válido — el canal es lo único que la distingue de un
 * mensaje real (spec §7.1). Por eso el fixture deja el shortcutId del caso feliz.
 */
val avisoGrupoSuspendido: RawNotif = rawNotif(canalId = "critical_app_alerts@1")

/** 12. Recordatorio: canal `other_notifications@1`. Mismo caso que el anterior. */
val recordatorio: RawNotif = rawNotif(canalId = "other_notifications@1")

/**
 * 13. Respuesta a un estado: WhatsApp prefija el `Person` con la flecha U+2936.
 * Se escribe con escape Unicode a propósito: U+2936 y U+2937 son visualmente casi idénticas y un
 * copy-paste las intercambia sin que nadie lo note.
 */
val respuestaAEstado: RawNotif = rawNotif(remitente = "\u2936 Ana Gonzalez")  // U+2936

/**
 * 14. Mensaje propio: WhatsApp agrega también los mensajes `fromMe` a la MessagingStyle, así que
 * `findLatestIncomingMessage()` puede devolver el Person propio (spec §7.1). El remitente resuelto
 * es igual a `nombrePropio` (default "Felipe") y se descarta.
 */
val mensajePropio: RawNotif = rawNotif(remitente = "Felipe")

/**
 * 15. Notificación del propio paquete. Sin esta regla la notificación de alarma de Sereno se
 * auto-alimenta (spec §7.1). Todo lo demás queda válido a propósito: el test la corre con
 * `com.sereno` DENTRO de los paquetes permitidos, así que lo único que puede rechazarla es la
 * regla `pkg != paquetePropio`.
 */
val notifDeSereno: RawNotif = rawNotif(paquete = PAQUETE_PROPIO)

/** 16. Categoría distinta de "msg" (acá `Notification.CATEGORY_STATUS`). */
val categoriaNoMsg: RawNotif = rawNotif(categoria = "status")

/**
 * 17. Sin `MessagingStyle` reconstruible con `extractMessagingStyleFromNotification()`.
 * En producción el `remitente` vendría null (sale de la MessagingStyle); acá se lo deja poblado a
 * propósito para que el test pruebe la regla del MessagingStyle y no la del remitente ausente.
 */
val sinMessagingStyle: RawNotif = rawNotif(tieneMessagingStyle = false)

/** 18. Otra app de mensajería: el paquete no está en `Config.paquetes`. */
val mensajeDeOtraApp: RawNotif = rawNotif(paquete = "org.telegram.messenger")

/**
 * 19. Sin `Person` en el último Message: no hay de dónde sacar el nombre, y el spec §7.1 prohíbe
 * caer a `android.title` (el framework lo pisa en `fixTitleAndTextExtras()`). Se rechaza.
 */
val sinRemitente: RawNotif = rawNotif(remitente = null)

/** 20. Igual que el anterior, pero el Person trae solo espacios. */
val remitenteEnBlanco: RawNotif = rawNotif(remitente = "   ")
