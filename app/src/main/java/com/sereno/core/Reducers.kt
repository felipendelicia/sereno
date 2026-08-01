package com.sereno.core

import java.text.Normalizer
import java.time.Duration
import java.time.Instant

/** Valor de `Entrada.veredicto` cuando la alarma sonó (el contrato fija "DISPARO" | "IGNORADO"). */
const val VEREDICTO_DISPARO = "DISPARO"

/** Valor de `Entrada.veredicto` cuando no sonó. */
const val VEREDICTO_IGNORADO = "IGNORADO"

/** `Entrada.motivo` cuando el veredicto fue Disparar: `Motivo` solo enumera razones de Ignorar. */
const val MOTIVO_DISPARO = "contacto urgente"

/**
 * Categorías Unicode que se tiran al normalizar un nombre:
 * - Mn (NON_SPACING_MARK): los diacríticos que separó NFD, y los variation selectors (U+FE0F).
 * - Me (ENCLOSING_MARK): el círculo de los keycaps (U+20E3).
 * - So (OTHER_SYMBOL): el grueso de los emoji, banderas incluidas.
 * - Sk (MODIFIER_SYMBOL): los modificadores de tono de piel (U+1F3FB..U+1F3FF).
 * - Cf (FORMAT): zero-width joiner (U+200D) y las marcas invisibles de BidiFormatter (spec §7.1).
 * Cc / Cs / Co / Cn caen por higiene: control, surrogates sueltos, uso privado y sin asignar.
 */
private val TIPOS_DESCARTADOS: Set<Int> = setOf(
    Character.NON_SPACING_MARK.toInt(),
    Character.ENCLOSING_MARK.toInt(),
    Character.OTHER_SYMBOL.toInt(),
    Character.MODIFIER_SYMBOL.toInt(),
    Character.FORMAT.toInt(),
    Character.CONTROL.toInt(),
    Character.SURROGATE.toInt(),
    Character.PRIVATE_USE.toInt(),
    Character.UNASSIGNED.toInt(),
)

/** trim, minúsculas, sin diacríticos, sin emoji, espacios colapsados (spec §6). */
fun normalizarNombre(bruto: String): String {
    // NFD parte "á" en "a" + acento combinante; el acento cae solo, por ser categoría Mn.
    val descompuesto = Normalizer.normalize(bruto, Normalizer.Form.NFD)
    val salida = StringBuilder(descompuesto.length)
    var i = 0
    while (i < descompuesto.length) {
        // Se recorre por code point y no por Char: un emoji ocupa dos Char (surrogate pair).
        val cp = Character.codePointAt(descompuesto, i)
        i += Character.charCount(cp)
        when {
            // isSpaceChar además de isWhitespace: el espacio duro U+00A0 no es isWhitespace.
            Character.isWhitespace(cp) || Character.isSpaceChar(cp) ->
                if (salida.isNotEmpty() && salida.last() != ' ') salida.append(' ')
            Character.getType(cp) in TIPOS_DESCARTADOS -> Unit
            else -> salida.appendCodePoint(cp)
        }
    }
    // lowercase() de Kotlin es independiente del locale: no sufre el problema de la "I" turca.
    return salida.toString().trim().lowercase()
}

/**
 * Upsert del contacto (lo crea si no existe), avanza ultimoRowId y vistoPorUltimaVez, y agrega la
 * Entrada al registro circular. Se llama SIEMPRE, haya sonado la alarma o no (spec §7.2): el
 * aprendizaje de contactos funciona esté armado o no.
 */
fun registrarMensaje(
    estado: EstadoPersistido,
    mensaje: MensajeWa,
    veredicto: Veredicto,
    ahora: Instant,
): EstadoPersistido {
    val previo = estado.contactos[mensaje.jid]
    val normalizado = normalizarNombre(mensaje.nombreVisible)
    val pendientes = estado.config.pendientesPorNombre
    // Alta manual sin JID: el pendiente se resuelve con el primer mensaje que coincida (spec §6).
    val coincidentes: Set<String> =
        if (normalizado.isEmpty()) emptySet()
        else pendientes.filter { normalizarNombre(it) == normalizado }.toSet()

    val contacto = Contacto(
        jid = mensaje.jid,
        nombreVisible = mensaje.nombreVisible,
        agendado = mensaje.agendado,
        // Sube a true por un pendiente resuelto; jamas baja desde una notificacion (spec §6).
        urgente = (previo?.urgente ?: false) || coincidentes.isNotEmpty(),
        vistoPorUltimaVez = ahora,
        // maxOf y no asignacion directa: WhatsApp repostea la misma notificacion y el row id
        // que llega puede ser mas viejo que el ultimo visto (spec §7.2).
        ultimoRowId = maxOf(previo?.ultimoRowId ?: -1L, mensaje.lastRowId),
    )

    val entrada = Entrada(
        cuando = ahora,
        remitente = mensaje.nombreVisible,
        veredicto = if (veredicto is Veredicto.Ignorar) VEREDICTO_IGNORADO else VEREDICTO_DISPARO,
        motivo = if (veredicto is Veredicto.Ignorar) veredicto.motivo.texto else MOTIVO_DISPARO,
    )

    return estado.copy(
        config =
            if (coincidentes.isEmpty()) estado.config
            else estado.config.copy(pendientesPorNombre = pendientes - coincidentes),
        contactos = estado.contactos + (mensaje.jid to contacto),
        // Circular: la entrada nueva va adelante y el take() tira la que sobra por el fondo.
        registro = (listOf(entrada) + estado.registro).take(Constantes.TOPE_REGISTRO),
    )
}

/**
 * Solo avanza ultimoRowId y crea el contacto si falta. NO toca el registro ni `urgente` ni
 * `vistoPorUltimaVez` de los contactos que ya existían. Es lo que usa el sembrado de
 * `onListenerConnected` para que una reconexion no despierte a nadie con mensajes ya vistos
 * (spec §7.3).
 */
fun sembrar(estado: EstadoPersistido, mensajes: List<MensajeWa>, ahora: Instant): EstadoPersistido {
    if (mensajes.isEmpty()) return estado
    val contactos = estado.contactos.toMutableMap()
    for (mensaje in mensajes) {
        val previo = contactos[mensaje.jid]
        contactos[mensaje.jid] =
            previo?.copy(ultimoRowId = maxOf(previo.ultimoRowId, mensaje.lastRowId))
                ?: Contacto(
                    jid = mensaje.jid,
                    nombreVisible = mensaje.nombreVisible,
                    agendado = mensaje.agendado,
                    urgente = false,
                    // Unico caso en que `ahora` se usa: el campo no admite null y es el contacto
                    // recien creado, asi que arranca su reloj de "desatendido" ahora.
                    vistoPorUltimaVez = ahora,
                    ultimoRowId = mensaje.lastRowId,
                )
    }
    return estado.copy(contactos = contactos)
}

/** Si el jid no existe devuelve el mismo estado: la UI puede pedirlo sobre un contacto ya borrado. */
fun marcarUrgente(estado: EstadoPersistido, jid: String, urgente: Boolean): EstadoPersistido {
    val contacto = estado.contactos[jid] ?: return estado
    if (contacto.urgente == urgente) return estado
    return estado.copy(contactos = estado.contactos + (jid to contacto.copy(urgente = urgente)))
}

/** Guarda el alta manual ya normalizada, para que la comparacion posterior sea un igual seco. */
fun agregarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido {
    val normalizado = normalizarNombre(nombre)
    if (normalizado.isEmpty()) return estado
    if (normalizado in estado.config.pendientesPorNombre) return estado
    return estado.copy(
        config = estado.config.copy(
            pendientesPorNombre = estado.config.pendientesPorNombre + normalizado,
        ),
    )
}

/** Normaliza los dos lados: un pendiente escrito por una version vieja pudo quedar sin normalizar. */
fun quitarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido {
    val normalizado = normalizarNombre(nombre)
    val quedan = estado.config.pendientesPorNombre
        .filterNot { normalizarNombre(it) == normalizado }
        .toSet()
    if (quedan.size == estado.config.pendientesPorNombre.size) return estado
    return estado.copy(config = estado.config.copy(pendientesPorNombre = quedan))
}

/**
 * Urgentes cuyo vistoPorUltimaVez tiene MAS de DIAS_SIN_VER_AVISO dias (spec §10). Es el aviso
 * pasivo de "¿lo tenes silenciado o archivado?": si el chat esta muteado, archivado o bloqueado,
 * WhatsApp no llama a notify() y Sereno es ciego (spec §2.1). El borde exacto no avisa.
 * Se devuelve el mas abandonado primero.
 */
fun contactosDesatendidos(estado: EstadoPersistido, ahora: Instant): List<Contacto> {
    val umbral = Duration.ofDays(Constantes.DIAS_SIN_VER_AVISO)
    return estado.contactos.values
        .filter { it.urgente && Duration.between(it.vistoPorUltimaVez, ahora) > umbral }
        .sortedWith(compareBy<Contacto> { it.vistoPorUltimaVez }.thenBy { it.jid })
}

/** Contactos ordenados por vistoPorUltimaVez descendente (orden de la UI, spec §9.3). */
fun contactosPorRecencia(estado: EstadoPersistido): List<Contacto> =
    estado.contactos.values
        .sortedWith(compareByDescending<Contacto> { it.vistoPorUltimaVez }.thenBy { it.jid })
