package com.sereno.alarm

import android.app.NotificationManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.sereno.R
import com.sereno.core.Constantes
import com.sereno.core.MensajeWa
import com.sereno.data.SerenoStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * El efecto sonoro de la alarma y su reversion completa (spec §8).
 *
 * El estado mutable esta en el companion object porque `apagar()` se llama desde varios lugares
 * que no comparten instancia: el boton APAGAR (de la notificacion y de `AlarmActivity`, los dos
 * via `AlarmaService.intentApagar()`), el corte de seguridad y `onDestroy` del servicio.
 */
class AlarmController(private val context: Context, private val store: SerenoStore) {

    private val audio: AudioManager = context.getSystemService(AudioManager::class.java)

    private val vibrador: Vibrator =
        context.getSystemService(VibratorManager::class.java).defaultVibrator

    // ------------------------------------------------------------------------------------
    // SONAR
    // ------------------------------------------------------------------------------------

    suspend fun sonar(mensaje: MensajeWa) {
        candado.withLock {
            if (EstadoAlarma.sonando) {
                Log.i(TAG, "sonar() ignorado: ya estaba sonando")
                return@withLock
            }
            // Se marca ANTES de arrancar nada: si entra una rafaga de mensajes mientras se
            // configura el audio, TriggerPolicy tiene que ver `alarmaSonando = true` (spec §7.2).
            EstadoAlarma.sonando = true
            try {
                sonarInterno(mensaje)
            } catch (t: Throwable) {
                Log.e(TAG, "fallo el arranque de la alarma; se revierte todo", t)
                apagarInterno()
            }
        }
    }

    private suspend fun sonarInterno(mensaje: MensajeWa) {
        val config = store.esperarCargado().config

        // ---- Paso 1: sentinela en disco, escritura SINCRONA, ANTES de tocar el volumen. ----
        // `actualizar()` vuelve recien cuando el disco ya tiene el valor nuevo (contrato de
        // SerenoStore), asi que esperar el `actualizar()` ES la escritura sincrona del spec §8.1.
        var sentinelaOk = config.volumenAlarmaPrevio != null
        if (sentinelaOk) {
            // Ya habia un sentinela puesto: una alarma anterior no llego a restaurar. Se respeta
            // el valor viejo, que es el volumen REAL del usuario; el actual ya esta al maximo.
            Log.w(TAG, "sentinela previo pendiente (${config.volumenAlarmaPrevio}); no se pisa")
        } else {
            val actual = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            val salida = tipoSalidaActiva()
            sentinelaOk = runCatching {
                store.actualizar { estado ->
                    estado.copy(
                        config = estado.config.copy(
                            volumenAlarmaPrevio = actual,
                            salidaAudioPrevia = salida,
                        ),
                    )
                }
            }.onFailure {
                Log.e(TAG, "no se pudo persistir el sentinela: NO se toca el volumen", it)
            }.isSuccess
        }

        // ---- Paso 2: volumen de alarma al maximo. ----
        if (sentinelaOk) {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            // flags = 0 SIEMPRE: FLAG_ALLOW_RINGER_MODES tira SecurityException y FLAG_SHOW_UI
            // abre un popup sobre el lockscreen (spec §8.2).
            runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, max, 0) }
                .onFailure { Log.w(TAG, "setStreamVolume fallo", it) }
            // Con flags = 0 la llamada NO lanza excepcion bajo DND: es un no-op silencioso. La
            // unica forma de saber si funciono es releer (spec §8.2).
            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
                // 0 significa MUTEADO por convencion de AudioService: el minimo real de alarma
                // es 1. Antes de dar el volumen por perdido, se intenta desmutear (spec §8.2).
                runCatching {
                    audio.adjustStreamVolume(AudioManager.STREAM_ALARM, AudioManager.ADJUST_UNMUTE, 0)
                }.onFailure { Log.w(TAG, "ADJUST_UNMUTE rechazado", it) }
                runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, max, 0) }
                if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
                    Log.w(TAG, "STREAM_ALARM sigue muteado: queda solo la vibracion")
                }
            }
        }

        // ---- Paso 3: MediaPlayer con el tono propio, en loop. ----
        // NO se usa Ringtone: Ringtone.play() chequea getStreamVolume() != 0 y no suena, sin
        // avisar, si el stream esta muteado (spec §8.3).
        var reproductorNuevo: MediaPlayer? = null
        try {
            val mp = MediaPlayer()
            reproductorNuevo = mp
            mp.setAudioAttributes(Canales.atributosAlarma())
            context.resources.openRawResourceFd(R.raw.sereno_alarma).use { afd ->
                // MediaPlayer duplica el descriptor, asi que cerrar el AssetFileDescriptor aca
                // (lo hace `use`) es correcto.
                mp.setDataSource(afd)
            }
            mp.isLooping = true
            // PARTIAL_WAKE_LOCK: sin esto el CPU entra en suspension y el audio se corta.
            // Requiere el permiso WAKE_LOCK, declarado en el manifest.
            mp.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setVolume(1f, 1f)
            mp.prepare()

            // ---- Paso 4: forzar el altavoz del telefono. ----
            // STREAM_ALARM se rutea a la salida activa: con auriculares BT conectados la alarma
            // sonaria SOLO ahi, y si estan en el escritorio no despierta a nadie (spec §8.4).
            if (config.forzarAltavoz) {
                val altavoz = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (altavoz != null) {
                    mp.setPreferredDevice(altavoz)
                } else {
                    Log.w(TAG, "no se encontro TYPE_BUILTIN_SPEAKER; se usa la salida por defecto")
                }
            }

            mp.start()
            // Referencia fuerte y de proceso: sin esto el GC puede llevarse el player mientras
            // suena, y el audio se corta solo (spec §8.3).
            reproductor = mp
        } catch (t: Throwable) {
            Log.e(TAG, "MediaPlayer fallo; siguen la vibracion y la notificacion", t)
            runCatching { reproductorNuevo?.release() }
            reproductor = null
        }

        // ---- Paso 5: vibracion en patron repetido. ----
        runCatching {
            val efecto = VibrationEffect.createWaveform(PATRON_VIBRACION, 0)
            vibrador.vibrate(
                efecto,
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        }.onFailure { Log.w(TAG, "no se pudo vibrar", it) }

        // ---- Paso 6: postear la notificacion. ----
        // Se postea aca ADEMAS de en el startForeground del servicio: en el camino en que
        // startForeground tira ForegroundServiceStartNotAllowedException (spec §5) esta es la
        // UNICA notificacion que se llega a postear, y sin ella no hay boton de apagado.
        // En el camino feliz es una actualizacion de la misma id: no vuelve a disparar el FSI,
        // porque esa decision se toma solo cuando la notificacion se agrega (spec §8.1).
        runCatching {
            context.getSystemService(NotificationManager::class.java).notify(
                Canales.NOTIF_ID_ALARMA,
                Canales.notificacionAlarma(context, mensaje.nombreVisible, mensaje.texto),
            )
        }.onFailure { Log.w(TAG, "no se pudo postear la notificacion", it) }

        // ---- Paso 7: foco de audio, AL FINAL, y se reproduce igual si falla. ----
        runCatching {
            val pedido = AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(Canales.atributosAlarma())
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(OYENTE_FOCO)
                .build()
            // Se guarda ANTES de pedirlo y aunque el pedido falle: `apagar()` tiene que
            // abandonarlo en todos los caminos o el telefono queda con los sonidos de otras apps
            // suprimidos (spec §8.7).
            solicitudFoco = pedido
            val resultado = audio.requestAudioFocus(pedido)
            if (resultado != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                Log.w(TAG, "foco de audio no concedido ($resultado); se reproduce igual")
            }
        }.onFailure { Log.w(TAG, "requestAudioFocus fallo; se reproduce igual", it) }

        // ---- Paso 8: corte de seguridad a los 2 minutos. ----
        // Handler.postDelayed usa uptimeMillis, que no avanza en suspension profunda; no importa
        // porque el PARTIAL_WAKE_LOCK del MediaPlayer mantiene el CPU despierto mientras suena.
        // Delega en el propio servicio para no duplicar el camino de apagado.
        val ctxApp = context.applicationContext
        val tarea = Runnable {
            Log.w(TAG, "corte de seguridad: 2 minutos sonando")
            runCatching { ctxApp.startService(AlarmaService.intentApagar(ctxApp)) }
        }
        corte = tarea
        manija.postDelayed(tarea, Constantes.CORTE_SEGURIDAD_MS)
    }

    // ------------------------------------------------------------------------------------
    // APAGAR
    // ------------------------------------------------------------------------------------

    /** Idempotente: llamarlo diez veces seguidas tiene el mismo efecto que llamarlo una. */
    suspend fun apagar() {
        candado.withLock { apagarInterno() }
    }

    private suspend fun apagarInterno() {
        try {
            corte?.let { manija.removeCallbacks(it) }
            corte = null
            reproductor?.let { mp ->
                runCatching { mp.stop() }
                runCatching { mp.release() }
            }
            reproductor = null
            runCatching { vibrador.cancel() }
        } finally {
            // El foco se abandona en TODOS los caminos, incluido el de error (spec §8.7).
            solicitudFoco?.let { pedido ->
                runCatching { audio.abandonAudioFocusRequest(pedido) }
            }
            solicitudFoco = null
            EstadoAlarma.sonando = false
            // Simetrico del paso 6 de sonar(). stopForeground(STOP_FOREGROUND_REMOVE) solo borra la
            // notificacion si ESTE servicio llego a hacer startForeground, y hay tres caminos del
            // propio diseño donde eso no pasa: el catch de ForegroundServiceStartNotAllowedException
            // (spec §5), el fallback del listener y el apagado desde el watchdog.
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    .cancel(Canales.NOTIF_ID_ALARMA)
            }
            restaurarVolumen()
        }
    }

    /**
     * Restaura `STREAM_ALARM` y limpia el sentinela. Si `volumenAlarmaPrevio` es null no hace
     * nada: eso es lo que lo vuelve idempotente.
     *
     * Corre en `NonCancellable` porque se lo llama desde `onDestroy` del servicio, donde el
     * scope se esta cancelando; sin esto el `store.actualizar()` se aborta a mitad y el volumen
     * queda al maximo, que es exactamente la falla "volumen colgado" del spec §10.
     */
    private suspend fun restaurarVolumen() = withContext(NonCancellable) {
        val config = runCatching { store.esperarCargado().config }.getOrNull() ?: return@withContext
        val previo = config.volumenAlarmaPrevio ?: return@withContext

        val mismaSalida = config.salidaAudioPrevia == null ||
            config.salidaAudioPrevia == tipoSalidaActiva()
        runCatching {
            if (mismaSalida) {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, previo, 0)
            } else {
                // La salida cambio mientras sonaba (se conectaron o desconectaron auriculares).
                // El indice guardado pertenece a la otra salida, pero dejar STREAM_ALARM al
                // maximo persiste en Settings.System y sobrevive al reboot (spec §8): restaurar
                // un indice aproximado es estrictamente mejor que no restaurar nada.
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                audio.setStreamVolume(AudioManager.STREAM_ALARM, previo.coerceIn(0, max), 0)
                Log.w(TAG, "la salida cambio; el volumen se restauro aproximado")
            }
        }.onFailure { Log.e(TAG, "no se pudo restaurar el volumen", it) }

        runCatching {
            store.actualizar { estado ->
                estado.copy(
                    config = estado.config.copy(
                        volumenAlarmaPrevio = null,
                        salidaAudioPrevia = null,
                    ),
                )
            }
        }.onFailure { Log.e(TAG, "no se pudo limpiar el sentinela", it) }
    }

    // ------------------------------------------------------------------------------------

    /**
     * Tipo (`AudioDeviceInfo.type`) de la salida por la que va a sonar la alarma ahora mismo.
     *
     * No hay API publica que lo diga directamente, asi que se resuelve por prioridad sobre las
     * salidas conectadas: lo emparejado o enchufado le gana al altavoz, que es el orden que usa
     * el ruteo real. Se usa SOLO como clave del volumen guardado (spec §6: "el volumen se
     * persiste POR salida"), nunca para decidir si suena o no.
     */
    private fun tipoSalidaActiva(): Int {
        val conectadas = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { it.type }
            .toSet()
        return PRIORIDAD_SALIDAS.firstOrNull { it in conectadas }
            ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
    }

    companion object {
        private const val TAG = "SerenoAlarma"

        /** Serializa sonar/apagar entre si: son las dos operaciones que tocan el mismo estado. */
        private val candado = Mutex()

        @Volatile
        private var reproductor: MediaPlayer? = null

        @Volatile
        private var solicitudFoco: AudioFocusRequest? = null

        private val manija = Handler(Looper.getMainLooper())

        @Volatile
        private var corte: Runnable? = null

        /**
         * Pares (silencio, vibracion) en ms: 0 de espera, 800 vibrando, 400 quieto, 800
         * vibrando, 2000 quieto. Total 4000 ms, el mismo periodo que el tono.
         * El `0` de `createWaveform(patron, 0)` es el indice desde el que repite: repite todo.
         */
        private val PATRON_VIBRACION = longArrayOf(0, 800, 400, 800, 2000)

        /**
         * Ignora TODO, incluido AUDIOFOCUS_LOSS: es un despertador, no un reproductor
         * (spec §8.7). Existe solo porque AudioFocusRequest.Builder exige un listener para los
         * gain transitorios y tira IllegalStateException sin el.
         */
        private val OYENTE_FOCO = AudioManager.OnAudioFocusChangeListener { }

        private val PRIORIDAD_SALIDAS = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )
    }
}
