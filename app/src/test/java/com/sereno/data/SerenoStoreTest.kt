package com.sereno.data

import android.content.ContextWrapper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SerenoStoreTest {

    /**
     * Un `Context` real (no un mock inventado): `ContextWrapper` es una clase concreta de
     * `android.jar` cuyo constructor es una asignacion trivial, asi que construirla no tira
     * `RuntimeException: ... not mocked` en la JVM pura (verificado). Lo que si tira es llamar a
     * cualquier metodo real, como `applicationContext`: por eso el `scope` de abajo usa un
     * dispatcher que nunca se avanza, para que la corrutina de `SerenoStore.init` — la unica que
     * tocaria ese Context — nunca llegue a ejecutarse durante el test.
     */
    private fun contextoInerte() = ContextWrapper(null)

    /**
     * `StandardTestDispatcher` sin drenar (`advanceUntilIdle` / `runCurrent`): la corrutina que
     * `SerenoStore.init` lanza con `scope.launch { dataStore.data...collect {...} }` queda
     * encolada y nunca corre, asi que nunca llega a `context.applicationContext`. Esto prueba la
     * guarda de [SerenoStore.crear] de forma aislada, sin depender de disco ni de un Context real
     * con Robolectric.
     */
    private fun scopeQueNuncaCorre() = CoroutineScope(StandardTestDispatcher())

    @Test
    fun `segunda llamada a crear tira IllegalStateException que dice que hacer`() {
        val contexto = contextoInerte()

        // Primera llamada: tiene que andar. Si tirara aca, el test falla antes de llegar al
        // assert que importa, que es justamente lo que queremos: probar que la PRIMERA vez anda.
        SerenoStore.crear(contexto, scopeQueNuncaCorre())

        try {
            SerenoStore.crear(contexto, scopeQueNuncaCorre())
            fail("la segunda llamada a SerenoStore.crear tenia que tirar IllegalStateException")
        } catch (e: IllegalStateException) {
            val mensaje = e.message.orEmpty()
            assertTrue(
                "el mensaje tiene que decir que usar SerenoApp.de en vez de crear otro: $mensaje",
                mensaje.contains("SerenoApp.de"),
            )
        }
    }
}
