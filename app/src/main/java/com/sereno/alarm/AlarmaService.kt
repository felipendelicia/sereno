package com.sereno.alarm

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import com.sereno.SerenoApp
import com.sereno.core.MensajeWa
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service `specialUse` que sostiene la alarma mientras suena (spec §5).
 *
 * Se usa un FGS por dos razones concretas: sostener la reproduccion aunque la Activity nunca
 * llegue a lanzarse (el FSI no dispara con la pantalla encendida y desbloqueada, spec §8.1) y
 * ofrecer el boton de apagado en la notificacion. NO se usa un FGS para mantener vivo el
 * listener: eso ya lo hace el binding de system_server.
 */
class AlarmaService : Service() {

    private val trabajo = SupervisorJob()
    private val alcance = CoroutineScope(Dispatchers.Default + trabajo)
    private lateinit var controlador: AlarmController

    override fun onCreate() {
        super.onCreate()
        controlador = AlarmController(applicationContext, SerenoApp.de(this).store)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.e(TAG, "DIAG onStartCommand startId=$startId flags=$flags action=${intent?.action} extras=${intent?.extras}")
        when (intent?.action) {
            ACCION_SONAR -> arrancar(intent)
            ACCION_APAGAR -> apagarYParar()
            else -> {
                // Solo se llega aca con un intent malformado (nunca desde intentSonar/intentApagar).
                // `stopSelf()` es seguro incluso si vino por startForegroundService: el sistema
                // cancela el plazo de 5 s para llamar a startForeground cuando el servicio muere.
                Log.w(TAG, "intent sin accion conocida: ${intent?.action}")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun arrancar(intent: Intent) {
        val mensaje = MensajeWa(
            jid = intent.getStringExtra(EXTRA_JID).orEmpty(),
            nombreVisible = intent.getStringExtra(EXTRA_NOMBRE)
                ?.takeIf { it.isNotBlank() }
                ?: "un contacto urgente",
            texto = intent.getStringExtra(EXTRA_TEXTO),
            agendado = false,
            lastRowId = -1L,
            cuandoMs = System.currentTimeMillis(),
        )

        // startForeground va PRIMERO y sincrono: si no llega en ~5 s desde el
        // startForegroundService, el sistema mata el proceso. El paso 6 de spec §8 (postear la
        // notificacion) lo repite AlarmController.sonar() con la misma id: en el camino feliz es
        // una actualizacion sin efecto, y en el camino de la excepcion de abajo es la unica
        // notificacion que se postea.
        Log.i(TAG, "DIAG antes de startForeground")
        try {
            startForeground(
                Canales.NOTIF_ID_ALARMA,
                Canales.notificacionAlarma(this, mensaje.nombreVisible, mensaje.texto),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            Log.i(TAG, "DIAG startForeground retorno sin excepcion")
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // spec §5: se captura y se reproduce IGUAL, sin foreground service. Consecuencia
            // conocida: sin FGS, `requestAudioFocus` devuelve AUDIOFOCUS_REQUEST_FAILED desde
            // Android 15, que es justamente el fallo que el paso 7 ignora a proposito.
            Log.w(TAG, "startForeground rechazado; se reproduce sin foreground service", e)
        } catch (e: Throwable) {
            Log.e(TAG, "DIAG startForeground tiro algo NO capturado por el catch original: ${e.javaClass.name}", e)
            throw e
        }

        alcance.launch { controlador.sonar(mensaje) }
    }

    private fun apagarYParar() {
        Log.e(TAG, "DIAG apagarYParar() invocado")
        // El apagado corre en el scope de PROCESO (SerenoApp.scope), no en `alcance`: `alcance`
        // se cancela en onDestroy y la restauracion del volumen no puede quedar a medias.
        SerenoApp.de(this).scope.launch { controlador.apagar() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        Log.e(TAG, "DIAG onDestroy() del servicio invocado", RuntimeException("stack DIAG"))
        // spec §8: apagar() tambien desde onDestroy del servicio. Es idempotente, asi que
        // llamarlo de nuevo despues de apagarYParar() no hace nada.
        SerenoApp.de(this).scope.launch { controlador.apagar() }
        trabajo.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SerenoAlarma"

        const val ACCION_SONAR = "com.sereno.SONAR"
        const val ACCION_APAGAR = "com.sereno.APAGAR"
        const val EXTRA_JID = "jid"
        const val EXTRA_NOMBRE = "nombre"
        const val EXTRA_TEXTO = "texto"

        /** Intent de disparo. Lo usan el listener (Tarea 9) y el boton "Probar alarma" (Tarea 13). */
        fun intentSonar(context: Context, mensaje: MensajeWa): Intent =
            Intent(context, AlarmaService::class.java).apply {
                action = ACCION_SONAR
                putExtra(EXTRA_JID, mensaje.jid)
                putExtra(EXTRA_NOMBRE, mensaje.nombreVisible)
                putExtra(EXTRA_TEXTO, mensaje.texto)
            }

        fun intentApagar(context: Context): Intent =
            Intent(context, AlarmaService::class.java).apply { action = ACCION_APAGAR }
    }
}
