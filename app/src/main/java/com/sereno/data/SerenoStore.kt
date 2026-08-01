package com.sereno.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import com.sereno.core.EstadoPersistido
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Dueño unico del DataStore de Sereno.
 *
 * Se construye UNA sola vez, en [com.sereno.SerenoApp], y solo a traves de [SerenoStore.crear]: el
 * constructor es `private` para que no haya otra via. DataStore permite una sola instancia por
 * archivo por proceso: la segunda tira
 * `IllegalStateException: There are multiple DataStores active for the same file: …`. Y como en
 * este proceso conviven el listener, el tile, el servicio de la alarma y las Activities, cualquiera
 * podria crear la suya — de ahi el singleton (spec §5). [crear] ademas guarda que no se llame dos
 * veces, con un mensaje que dice que hacer en vez de dejar que sea DataStore el que tire.
 *
 * Por el mismo motivo esta PROHIBIDO `android:process` en el manifest: dos procesos darian dos
 * DataStore sobre el mismo archivo sin que salte ninguna excepcion (cada proceso ve solo su propio
 * registro de instancias), y el DataStore estandar no es multiproceso: las escrituras se pisan y
 * el archivo se corrompe en silencio (spec §5).
 */
class SerenoStore private constructor(context: Context, private val scope: CoroutineScope) {

    private val dataStore: DataStore<EstadoPersistido> = DataStoreFactory.create(
        serializer = EstadoSerializer,
        // Si el archivo quedo ilegible, se reemplaza por el estado por defecto en vez de dejar
        // `data` tirando para siempre. Es la unica salida: no hay backup del que restaurar.
        corruptionHandler = ReplaceFileCorruptionHandler { EstadoPersistido() },
        scope = scope,
        // Queda en /data/data/com.sereno/files/datastore/sereno.json
        produceFile = { context.applicationContext.dataStoreFile(ARCHIVO) },
    )

    private val _estado = MutableStateFlow(EstadoPersistido())

    /**
     * Ultimo estado conocido, legible sin suspender. Lo necesita asi el listener: sus callbacks
     * son @UiThread y no pueden bloquearse esperando el disco (spec §13).
     */
    val estado: StateFlow<EstadoPersistido> = _estado.asStateFlow()

    private val _cargado = MutableStateFlow(false)

    /** false hasta que llego el primer valor del disco. Mientras sea false, [estado] son defaults. */
    val cargado: StateFlow<Boolean> = _cargado.asStateFlow()

    init {
        scope.launch {
            dataStore.data
                .retryWhen { causa, intento ->
                    // Falla de disco transitoria (la corrupcion ya la resolvio el handler de arriba):
                    // tres reintentos antes de rendirse.
                    val reintentar = causa is IOException && intento < 3
                    if (reintentar) delay(200)
                    reintentar
                }
                .catch { causa ->
                    // Si el disco sigue fallando, se emiten los defaults para que `cargado` no
                    // quede en false para siempre y la UI no se cuelgue. `actualizar()` sigue
                    // yendo directo al DataStore, asi que esto no puede pisar nada en disco.
                    if (causa is IOException) emit(EstadoPersistido()) else throw causa
                }
                .collect { nuevo ->
                    _estado.value = nuevo
                    _cargado.value = true
                }
        }
    }

    /** Suspende hasta que llego el primer valor del disco y devuelve el estado. */
    suspend fun esperarCargado(): EstadoPersistido {
        cargado.first { it }
        return estado.value
    }

    /**
     * Escritura atomica: vuelve recien cuando el disco ya tiene el valor nuevo. Es lo que usa
     * `AlarmController` para persistir el sentinela de volumen ANTES de tocar el volumen (spec §8).
     */
    suspend fun actualizar(bloque: (EstadoPersistido) -> EstadoPersistido): EstadoPersistido {
        val nuevo = dataStore.updateData { actual -> bloque(actual) }
        // `dataStore.data` tambien va a emitir esto, pero desde otra corrutina: adelantarlo aca
        // garantiza que `estado.value` ya este actualizado cuando `actualizar()` retorna.
        _estado.value = nuevo
        _cargado.value = true
        return nuevo
    }

    companion object {
        private const val ARCHIVO = "sereno.json"

        // La guarda vive en el companion, no en el constructor: asi el chequeo es previo a
        // construir nada (no llega a tocar DataStoreFactory.create si ya existe una instancia).
        @Volatile
        private var yaCreado = false

        /**
         * Unica forma de construir un [SerenoStore]. Si ya se creo uno en este proceso, tira
         * `IllegalStateException` en vez de dejar que la segunda instancia llegue a DataStore: el
         * mensaje de DataStore ("There are multiple DataStores active for the same file") no dice
         * que hacer, este si.
         */
        fun crear(context: Context, scope: CoroutineScope): SerenoStore {
            synchronized(this) {
                check(!yaCreado) {
                    "SerenoStore ya fue creado. Hay un solo DataStore por archivo y por proceso " +
                        "(spec §5): usá SerenoApp.de(context).store en vez de construir otro."
                }
                yaCreado = true
            }
            return SerenoStore(context, scope)
        }
    }
}
