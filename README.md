# Sereno

Alarma de WhatsApp para contactos urgentes, para Android.

Trabajando con el teléfono en silencio se pierden los mensajes que sí importan. Sereno es lo inverso
de una app de notificaciones: **silencio total salvo cuando escribe alguien de una lista corta**, y
en ese caso suena un despertador —tono en loop por el canal de alarma, a volumen máximo, con
vibración y una pantalla de apagado sobre el bloqueo— hasta que lo apagás. Si escribe cualquier
otro, no pasa nada.

Sereno funciona leyendo las notificaciones de WhatsApp con un `NotificationListenerService`. Es la
única vía que existe: WhatsApp no expone ninguna API para leer mensajes personales entrantes.

Diseño completo y decisiones, con todo verificado contra AOSP y el APK de WhatsApp decompilado:
[`docs/superpowers/specs/2026-08-01-sereno-design.md`](docs/superpowers/specs/2026-08-01-sereno-design.md).

## Estado

**En construcción.** El núcleo puro y la persistencia están hechos y con tests; la alarma, el
listener y la interfaz todavía no. La app compila e instala, pero **todavía no suena**.

| Capa | Estado |
|---|---|
| Andamiaje Gradle, APK que instala | ✅ |
| `core/` — modelos, serializadores, horarios | ✅ |
| `core/Clasificador.kt` — whitelist de notificaciones | ✅ |
| `core/TriggerPolicy.kt` — cuándo suena | ✅ |
| `core/Reducers.kt` — transiciones de estado puras | ✅ |
| `data/` — DataStore único, serializer, `SerenoApp` | ✅ |
| `alarm/` — tono, canales, `AlarmController`, FGS | 🚧 rama `wip/tarea-7-alarma` |
| `alarm/AlarmActivity` — pantalla de apagado | ⬜ |
| `service/` — `Traductor`, `SerenoListener`, watchdog, tile | ⬜ |
| `ui/` — diagnósticos, armado, contactos, registro | ⬜ |

El plan de implementación tarea por tarea está en
[`docs/superpowers/plans/2026-08-01-sereno-implementacion.md`](docs/superpowers/plans/2026-08-01-sereno-implementacion.md).

## Alcance

- Solo **Android**. En iOS no existe API equivalente y el proyecto no la va a tener nunca.
- Solo chats **de a dos** de WhatsApp. Grupos, canales y estados se ignoran siempre.
- Solo **sideload por `adb`**. No hay build de release firmado ni Play Store.
- Sin agenda, sin backup, sin historial, sin responder desde la alarma.

## Arquitectura

La regla que ordena todo: **el acoplamiento con Android se concentra en una capa fina de traducción,
y las decisiones viven en funciones puras.**

```
StatusBarNotification (Android)
        │
        ▼  Traductor.aRaw()          ← único punto que toca la API de Notification
   RawNotif (data class propia)
        │
        ▼  Clasificador.clasificar() ← puro
   MensajeWa? (null = no es un mensaje 1-a-1)
        │
        ▼  TriggerPolicy.decidir()   ← puro: Config + hora + estado observado
   Veredicto: Disparar | Ignorar(motivo)
        │
        ├─ Disparar → AlarmaService (FGS) → AlarmController
        └─ siempre  → registro + aprendizaje de contactos
```

`core/` no importa `android.*`, así que se prueba con JUnit puro: sin Robolectric, sin emulador.

## Requisitos

- Un teléfono con **Android 14 o superior** (`minSdk 34`), conectado por USB con depuración activada.
- JDK 21.
- El SDK de Android instalado sin Android Studio, con `ANDROID_HOME` definido:
  `cmdline-tools` 22.0, `platform-tools` 37.0.1, `platforms;android-36`, `build-tools;36.0.0`.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
```

Poné `$ANDROID_HOME/platform-tools` **antes** que `/usr/bin` en el `PATH`: si el sistema trae otro
`adb`, los dos se matan el servidor mutuamente y vas a ver
`adb server version doesn't match this client`.

`local.properties` no está versionado: crealo con `sdk.dir=$ANDROID_HOME`.

## Compilar

```bash
./gradlew :app:assembleDebug        # APK en app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # tests JVM
```

## Instalar

```bash
./gradlew :app:installDebug
# o, si ya tenés el APK:
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.sereno/com.sereno.ui.MainActivity
```

### El pozo de los "ajustes restringidos" (Android 13+)

**Síntoma:** en *Ajustes > Acceso a notificaciones* el interruptor de Sereno aparece **gris** y no se
deja activar, sin ningún mensaje que explique por qué.

**Causa:** Android 13 y posteriores marcan como "restringidos" algunos ajustes de alto riesgo —el
acceso a notificaciones es uno— para las apps instaladas por un instalador que no usa sesiones.
`adb install` normalmente **no** cae en ese caso; si el APK se pasó por archivo y se abrió desde el
explorador, sí.

```bash
adb shell appops set com.sereno ACCESS_RESTRICTED_SETTINGS allow
adb shell appops get com.sereno ACCESS_RESTRICTED_SETTINGS   # esperado: allow
```

Por la interfaz: *Ajustes > Apps > Sereno > ⋮ > Permitir ajustes restringidos*.

## Permisos que hay que conceder a mano, en orden

1. **Notificaciones (`POST_NOTIFICATIONS`).** Permiso de runtime, con diálogo. **Bloqueante duro:**
   sin él Android descarta la notificación de la alarma antes de encolarla, y la alarma sonaría a
   ciegas, sin pantalla de apagado.
   `adb shell pm grant com.sereno android.permission.POST_NOTIFICATIONS`
2. **Acceso a notificaciones.** Permiso especial, sin diálogo: hay que activar el interruptor en una
   lista del sistema. Es lo que hace que Sereno vea los mensajes.
   `adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener`
3. **Sin restricciones de batería.** Sin esto Android duerme la app y el vigilante que la reengancha
   cada 15 minutos no corre.
   `adb shell dumpsys deviceidle whitelist +com.sereno`
4. **Motorola: *Ajustes > Apps > Sereno > Uso de batería > Sin restricciones*.** **No hay ningún
   intent ni comando que lleve a esa pantalla**: es a mano y punto. Es aparte del punto 3.
5. *(opcional)* **Acceso a No Molestar.** Habilita que el canal de alarma pida saltarse el DND. No es
   "para que suene" —eso no lo arregla nadie, ver limitaciones—. No hay deep link por app:
   *Ajustes > Sonido > No molestar > Acceso a No molestar*.
   `adb shell cmd notification allow_dnd com.sereno`

`USE_FULL_SCREEN_INTENT` (la pantalla de alarma sobre el bloqueo) **se concede solo al instalar en
sideload**, contra lo que dice la documentación de Play: quien lo revoca es Play Store, que acá no
interviene. La app igual lo verifica en cada arranque.

## Limitaciones conocidas

Las dos primeras **no tienen arreglo**, ni acá ni en ninguna otra app.

- **Si el chat está silenciado, archivado o bloqueado dentro de WhatsApp, Sereno es ciego.** WhatsApp
  directamente no postea la notificación, así que no hay nada que leer. La app avisa si un contacto
  urgente no aparece hace más de 3 días.
- **El No Molestar en "Silencio total" apaga la alarma.** No es un problema de volumen: el sistema le
  prohíbe reproducir audio y vibrar a todas las apps. Lo mismo con "Solo prioridad" si la categoría
  *Alarmas* está desactivada. Desde Android 15 ninguna app puede cambiar el DND: Sereno lo detecta y
  avisa, nada más.
- **Después de reiniciar el teléfono, Sereno no ve nada hasta el primer desbloqueo.** Es el sistema el
  que reconecta el lector de notificaciones, y lo hace recién al desbloquear.
- **"Forzar detención" deja Sereno muerto hasta que lo vuelvas a abrir.** Android cancela todo lo que
  la app tenía programado. La app lo avisa la próxima vez que la abras.
- **Motorola puede matar el proceso igual.** Además del ahorro de batería de Android, Motorola tiene
  el suyo (`com.motorola.batterycare`), con reportes de cerrar apps incluso con la opción
  desactivada. Por eso el paso 4 de la lista de arriba.
- **El formato de las notificaciones de WhatsApp no es una API y puede cambiar sin aviso.** Es el
  riesgo estructural del proyecto. El bloque *Registro* de la app muestra las últimas 20
  notificaciones clasificadas con veredicto y motivo, para que diagnosticar eso sea cuestión de
  minutos.
- **WhatsApp Business (`com.whatsapp.w4b`) no está verificado.** Está en la lista de paquetes por
  defecto, pero nunca se probó con uno real.
- **Un contacto se puede marcar como urgente recién después de que te escribió una vez.** Sereno no
  toca la agenda: la identidad del chat es un identificador interno de WhatsApp que no se puede
  reconstruir a partir de un número. El alta manual por nombre queda "pendiente" hasta el primer
  mensaje de ese chat.
- **La alarma se corta sola a los 2 minutos**, por si suena cuando no tenés el teléfono cerca.
