package com.sereno.alarm

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity

/**
 * Pantalla de apagado sobre el bloqueo.
 *
 * ESQUELETO: la Tarea 8 reemplaza el contenido por la pantalla Compose (edge-to-edge con
 * WindowInsets, texto del mensaje, contador del corte de seguridad) Y TAMBIEN el bloque
 * <activity> del paso 11c (tema propio, launchMode y taskAffinity con nombre). Ya es definitivo:
 * - el FLAG_KEEP_SCREEN_ON,
 * - el `finish()` al apagar: no se reusa la instancia porque `setTurnScreenOn` es one-shot por
 *   resume (spec §8.1).
 *
 * A proposito NO hay un `onDestroy` que apague la alarma: cualquier cambio de configuracion
 * (rotacion, modo oscuro, idioma) destruye y recrea esta Activity, y con el FSI relanzando una
 * instancia nueva en cada disparo (`FLAG_ACTIVITY_CLEAR_TASK`) eso habria apagado el despertador
 * a los pocos segundos de sonar. El spec §8 no lista el ciclo de vida de la Activity como camino
 * de `apagar()`; los caminos reales son el boton APAGAR, el corte de seguridad y el `onDestroy`
 * del servicio, mas el watchdog, que entre los cuatro cubren el sentinela de volumen.
 */
class AlarmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val nombre = intent.getStringExtra(AlarmaService.EXTRA_NOMBRE) ?: "un contacto urgente"
        val texto = intent.getStringExtra(AlarmaService.EXTRA_TEXTO).orEmpty()

        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            setPadding(64, 64, 64, 64)
            // Con targetSdk 36 el edge-to-edge es obligatorio y no hay opt-out: sin esto el boton
            // APAGAR queda debajo de la barra de gestos. La Tarea 8 lo hace bien con WindowInsets.
            fitsSystemWindows = true
        }
        raiz.addView(
            TextView(this).apply {
                text = "Mensaje urgente de $nombre"
                textSize = 28f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            },
        )
        raiz.addView(
            TextView(this).apply {
                text = texto
                textSize = 18f
                setTextColor(Color.LTGRAY)
                gravity = Gravity.CENTER
            },
        )
        raiz.addView(
            Button(this).apply {
                text = "APAGAR"
                textSize = 26f
                setOnClickListener {
                    apagar()
                    finish()
                }
            },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 320),
        )

        setContentView(raiz)
    }

    /**
     * `runCatching` porque si el servicio ya se paro (por el boton de la notificacion o por el
     * corte de seguridad), `startService` desde background tira IllegalStateException.
     */
    private fun apagar() {
        runCatching { startService(AlarmaService.intentApagar(this)) }
    }
}
