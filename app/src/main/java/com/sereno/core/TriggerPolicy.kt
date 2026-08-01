package com.sereno.core

import java.time.Instant
import java.time.ZoneId

/**
 * Decide si un mensaje ya clasificado tiene que hacer sonar la alarma (spec §7.2).
 *
 * Es una funcion pura: el reloj entra por `ahora` y todo lo mutable (si la alarma esta
 * sonando, el contacto guardado) entra por `estado`, ya resuelto por el llamador. Por eso
 * se prueba entera en la JVM, sin Robolectric ni emulador (spec §11).
 */
object TriggerPolicy {

    fun decidir(
        mensaje: MensajeWa,
        config: Config,
        estado: EstadoObservado,
        ahora: Instant,
        zona: ZoneId,
    ): Veredicto {
        // 1. Armado. El motivo depende de si hay horario configurado: sin horario el usuario
        //    solo tiene el switch, y "fuera de horario" no querria decir nada.
        if (!armadoEfectivo(config, ahora, zona)) {
            return Veredicto.Ignorar(
                if (config.horario == null) Motivo.NO_ARMADO else Motivo.FUERA_DE_HORARIO,
            )
        }

        // 2 y 3. Remitente. Se separan en dos motivos porque para el usuario son problemas
        //    distintos: "nunca lo vi" vs "lo vi pero no lo marcaste".
        val contacto = estado.contacto
            ?: return Veredicto.Ignorar(Motivo.REMITENTE_DESCONOCIDO)
        if (!contacto.urgente) return Veredicto.Ignorar(Motivo.REMITENTE_NO_URGENTE)

        // 4. Mientras suena, nada mas dispara: es la guarda de rafaga (spec §10).
        if (estado.alarmaSonando) return Veredicto.Ignorar(Motivo.ALARMA_SONANDO)

        // 5. Antirrebote. WhatsApp repostea la MISMA notificacion por refresh de Wear, cambio
        //    de contadores o marcado como leido en otro dispositivo; `last_row_id` es el
        //    contador monotonico de su propia base (spec §7.2).
        //    El `!= -1L` no es cosmetico: -1 significa que el extra NO vino, y sin el
        //    guard cualquier notificacion sin ese extra quedaria bloqueada para siempre
        //    contra un contacto que ya tiene rowId (-1 <= 100), o sea que un cambio de
        //    formato de WhatsApp apagaria la app en silencio. Sin contador, se deja pasar.
        if (mensaje.lastRowId != -1L && mensaje.lastRowId <= contacto.ultimoRowId) {
            return Veredicto.Ignorar(Motivo.NO_ES_MENSAJE_NUEVO)
        }

        // 6. Al volver de un corte de red WhatsApp postea mensajes de hace horas. Sin esto,
        //    reconectar despierta al usuario por un mensaje viejo (spec §7.2). El `>=` es
        //    del contrato: 120_000 exactos ya cuenta como viejo.
        if (ahora.toEpochMilli() - mensaje.cuandoMs >= Constantes.VENTANA_MENSAJE_VIEJO_MS) {
            return Veredicto.Ignorar(Motivo.MENSAJE_VIEJO)
        }

        return Veredicto.Disparar
    }
}
