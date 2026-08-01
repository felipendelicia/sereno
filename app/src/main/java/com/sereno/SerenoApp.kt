package com.sereno

import android.app.Application
import android.content.Context
import android.util.Log
import com.sereno.data.SerenoStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * La clase Application de Sereno: dueña del unico [SerenoStore] del proceso y del unico scope que
 * vive lo mismo que el proceso.
 *
 * Se registra en el manifest con `android:name=".SerenoApp"`. Sin eso, Android instancia
 * `android.app.Application` a secas y [de] revienta con un mensaje claro en vez de un
 * ClassCastException opaco.
 */
class SerenoApp : Application() {

    /**
     * `SupervisorJob`: si una corrutina falla no se lleva puestas a las demas — el listener no
     * puede quedar sin escribir el registro porque la UI exploto.
     * `Dispatchers.IO`: todo lo que hace este scope es disco (DataStore).
     * Nunca se cancela: vive lo que vive el proceso, que es exactamente lo que DataStore exige del
     * scope que le pasamos.
     */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * `by lazy` es sincronizado por defecto: aunque dos hilos lo pidan a la vez se construye UNA
     * sola vez, que es justo lo que DataStore exige por archivo y por proceso (spec §5).
     */
    val store: SerenoStore by lazy { SerenoStore.crear(this, scope) }

    override fun onCreate() {
        super.onCreate()
        // Toca `store` ya, en vez de esperar al primer uso: crea el DataStore y arranca la lectura
        // del disco antes de que llegue el primer mensaje, para que el listener pueda leer
        // `store.estado.value` sin suspender (spec §13).
        scope.launch {
            val estado = store.esperarCargado()
            Log.i(
                TAG,
                "store cargado: contactos=${estado.contactos.size} registro=${estado.registro.size}",
            )
        }
    }

    companion object {
        private const val TAG = "SerenoApp"

        /**
         * Cast seguro del Context a SerenoApp. Va por `applicationContext` porque el Context de una
         * Activity, de un Service o de un BroadcastReceiver NO es la Application.
         */
        fun de(context: Context): SerenoApp =
            context.applicationContext as? SerenoApp
                ?: error(
                    "applicationContext no es SerenoApp: falta android:name=\".SerenoApp\" " +
                        "en el <application> de AndroidManifest.xml",
                )
    }
}
