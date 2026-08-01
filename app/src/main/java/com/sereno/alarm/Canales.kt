package com.sereno.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import com.sereno.R

/**
 * Decide el id de canal de alarma vigente. Pura a proposito: es la unica logica de la capa
 * `alarm/` que se puede testear en JVM (ver CanalesTest).
 *
 * Los ids son `const val`, asi que el compilador los inlinea aca y esta funcion no arrastra
 * ninguna dependencia de `android.*` al classpath del test.
 */
fun idCanalAlarmaVigente(
    existeBase: Boolean,
    baseHaceBypassDnd: Boolean,
    existeV2: Boolean,
    politicaConcedida: Boolean,
): String = when {
    // Migrar es de ida: volver al base dejaria al usuario con dos canales en Ajustes.
    existeV2 -> Canales.ID_ALARMA_V2
    // Primera creacion: se crea directo con el bypass que corresponda, no hace falta versionar.
    !existeBase -> Canales.ID_ALARMA_BASE
    // spec §9: `setBypassDnd(true)` se ignora en silencio si el canal se creo sin el permiso,
    // y un canal ya creado no se puede corregir. La unica salida es un id nuevo.
    politicaConcedida && !baseHaceBypassDnd -> Canales.ID_ALARMA_V2
    else -> Canales.ID_ALARMA_BASE
}

object Canales {

    const val ID_ALARMA_BASE = "sereno_alarma"
    const val ID_ALARMA_V2 = "sereno_alarma_v2"
    const val ID_FGS = "sereno_servicio"
    const val NOTIF_ID_ALARMA = 1001

    /**
     * `USAGE_ALARM` + `CONTENT_TYPE_SONIFICATION`. Se usa en tres lugares: el canal, el
     * MediaPlayer y el pedido de foco de audio. Es funcion y no propiedad para que cargar la
     * clase `Canales` desde un test de JVM no ejecute nada de `android.*`.
     */
    fun atributosAlarma(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /**
     * Crea los canales que falten y devuelve el id vigente del canal de alarma.
     * Idempotente: se puede llamar en cada notificacion, en cada `onResume` y desde el tile.
     */
    fun asegurarCanales(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java)

        // Canal de avisos de servicio. Baja importancia, mudo. Esta tarea lo crea pero no postea
        // nada aca: el que va en el startForeground es el canal de alarma. Quien lo usa es el
        // watchdog de la Tarea 10, con el aviso "Sereno esta ciego" cuando se cae el acceso a
        // notificaciones (un canal creado y nunca usado no se puede sacar despues de Ajustes).
        if (nm.getNotificationChannel(ID_FGS) == null) {
            val fgs = NotificationChannel(
                ID_FGS,
                "Sereno en segundo plano",
                NotificationManager.IMPORTANCE_LOW,
            )
            fgs.description = "Avisos del servicio: watchdog y estado del acceso a notificaciones."
            fgs.setSound(null, null)
            fgs.enableVibration(false)
            fgs.setShowBadge(false)
            nm.createNotificationChannel(fgs)
        }

        val base = nm.getNotificationChannel(ID_ALARMA_BASE)
        val v2 = nm.getNotificationChannel(ID_ALARMA_V2)
        val politica = nm.isNotificationPolicyAccessGranted

        val id = idCanalAlarmaVigente(
            existeBase = base != null,
            baseHaceBypassDnd = base?.canBypassDnd() == true,
            existeV2 = v2 != null,
            politicaConcedida = politica,
        )

        if (nm.getNotificationChannel(id) == null) {
            nm.createNotificationChannel(canalAlarma(id, politica))
        }
        if (id == ID_ALARMA_V2 && base != null) {
            // Se borra el viejo: dos canales de alarma en Ajustes confunden, y el usuario podria
            // bajarle la importancia al que ya no se usa creyendo que apaga la alarma (spec §9).
            nm.deleteNotificationChannel(ID_ALARMA_BASE)
        }
        return id
    }

    private fun canalAlarma(id: String, bypassDnd: Boolean): NotificationChannel {
        val canal = NotificationChannel(
            id,
            "Alarma de contacto urgente",
            // IMPORTANCE_HIGH es requisito duro del full-screen intent: la importancia del canal
            // es LO UNICO que decide si el FSI se lanza (spec §8.1).
            NotificationManager.IMPORTANCE_HIGH,
        )
        canal.description =
            "Suena como despertador cuando escribe alguien marcado como urgente."
        // Sin sonido propio del canal (el audio lo pone AlarmController), pero CON atributos de
        // alarma. spec §8.1 pide las dos cosas y la unica forma de tenerlas juntas es pasar los
        // atributos con el Uri en null: es lo que mira ZenModeFiltering.isAlarm().
        canal.setSound(null, atributosAlarma())
        // La vibracion la maneja AlarmController con su propio patron repetido; si la hiciera
        // tambien el canal, vibrarian las dos a la vez y se pisan.
        canal.enableVibration(false)
        canal.setShowBadge(false)
        canal.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        // Si falta ACCESS_NOTIFICATION_POLICY, el sistema lo pisa a false sin avisar (spec §9);
        // por eso existe `idCanalAlarmaVigente`.
        canal.setBypassDnd(bypassDnd)
        return canal
    }

    /** Importancia real del canal vigente. `IMPORTANCE_NONE` si el usuario lo bloqueo. */
    fun importanciaCanalAlarma(context: Context): Int {
        val nm = context.getSystemService(NotificationManager::class.java)
        val id = asegurarCanales(context)
        return nm.getNotificationChannel(id)?.importance ?: NotificationManager.IMPORTANCE_NONE
    }

    /**
     * La notificacion de la alarma (spec §8.1).
     *
     * Lo que NO lleva, y es intencional: `setSilent(true)` (en Android 16 bloquea el FSI),
     * grupo, y `BubbleMetadata`.
     */
    fun notificacionAlarma(context: Context, nombre: String, texto: String?): Notification {
        val idCanal = asegurarCanales(context)

        // Sin `action`: es un Intent explicito de la propia app a un componente sin
        // `intent-filter`.
        // CLEAR_TASK + NEW_TASK: cada disparo abre una instancia NUEVA de AlarmActivity, porque
        // `setTurnScreenOn` es one-shot por resume y reusar la instancia no prende la pantalla
        // la segunda vez (spec §8.1).
        val pantalla = Intent(context, AlarmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(AlarmaService.EXTRA_NOMBRE, nombre)
            putExtra(AlarmaService.EXTRA_TEXTO, texto)
        }
        val piPantalla = PendingIntent.getActivity(
            context,
            1,
            pantalla,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val piApagar = PendingIntent.getService(
            context,
            2,
            AlarmaService.intentApagar(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return Notification.Builder(context, idCanal)
            .setSmallIcon(R.drawable.ic_alarma)
            .setContentTitle("Mensaje urgente de $nombre")
            .setContentText(texto ?: "Toca APAGAR para cortar la alarma")
            // Doble cobertura para el filtro de Zen (junto con USAGE_ALARM del canal) y exime
            // del notification cooldown de Android 15+ (spec §8.1).
            .setCategory(Notification.CATEGORY_ALARM)
            // Se muestra completa sobre el bloqueo: el punto es ver quien escribio sin desbloquear.
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(piPantalla)
            // El segundo parametro es practicamente un no-op (solo setea FLAG_HIGH_PRIORITY, que
            // esta deprecado); lo que decide que el FSI se lance es la importancia del canal.
            .setFullScreenIntent(piPantalla, true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_alarma),
                    "APAGAR",
                    piApagar,
                ).build(),
            )
            .build()
    }
}
