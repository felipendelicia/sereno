package com.sereno.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.sereno.core.EstadoPersistido
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * Traduce [EstadoPersistido] <-> los bytes del archivo `sereno.json`.
 *
 * Es un `object` y no una clase: no tiene estado propio y hay una sola instancia, igual que hay
 * un solo DataStore (spec §5).
 */
object EstadoSerializer : Serializer<EstadoPersistido> {

    /**
     * `ignoreUnknownKeys = true`: un archivo escrito por una version futura de la app no puede
     * hacer que se pierda la configuracion del usuario (spec §5).
     * `encodeDefaults = true`: el archivo se escribe completo, asi se puede leer de un vistazo con
     * `adb shell run-as com.sereno cat files/datastore/sereno.json` sin adivinar que falta.
     */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: EstadoPersistido = EstadoPersistido()

    override suspend fun readFrom(input: InputStream): EstadoPersistido {
        // Si readBytes() tira IOException, sale tal cual y NO se traduce a CorruptionException:
        // una falla de disco transitoria no es un archivo corrupto, y el
        // ReplaceFileCorruptionHandler (que solo atrapa CorruptionException) borraria la
        // configuracion del usuario por un error pasajero.
        val texto = input.readBytes().decodeToString()
        // Archivo de 0 bytes: DataStore igual llama a readFrom. Devolver los defaults evita
        // marcarlo como corrupto y reescribirlo por nada.
        if (texto.isBlank()) return defaultValue
        return try {
            json.decodeFromString(EstadoPersistido.serializer(), texto)
        } catch (e: RuntimeException) {
            // Todo lo que tire el decoder ES corrupcion del archivo: SerializationException hereda
            // de IllegalArgumentException, y los KSerializer de java.time de la Tarea 2 tiran
            // DateTimeException con valores fuera de rango, que no hereda de SerializationException.
            // Si no se traduce a CorruptionException, el handler no se entera, `dataStore.data`
            // queda tirando para siempre y la app nunca mas lee su estado.
            throw CorruptionException("sereno.json ilegible", e)
        }
    }

    override suspend fun writeTo(t: EstadoPersistido, output: OutputStream) {
        // Sin close() ni flush(): el stream es de DataStore, que lo cierra y hace fsync el mismo.
        output.write(json.encodeToString(EstadoPersistido.serializer(), t).encodeToByteArray())
    }
}
