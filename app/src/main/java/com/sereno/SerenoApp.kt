package com.sereno

import android.app.Application
import android.util.Log

/**
 * Duena del DataStore unico y del scope de la app (spec §5). La Tarea 6 le agrega
 * `store`, `scope` y `companion object { fun de(context: Context): SerenoApp }`.
 *
 * Registrada en el manifest con android:name=".SerenoApp".
 */
class SerenoApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // Unica forma de comprobar por adb que el android:name del manifest surtio efecto.
        Log.i(TAG, "SerenoApp.onCreate — pid=${android.os.Process.myPid()}")
    }

    private companion object {
        const val TAG = "Sereno"
    }
}
