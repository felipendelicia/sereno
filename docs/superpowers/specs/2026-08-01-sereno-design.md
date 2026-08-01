# Sereno — Diseño

**Fecha:** 2026-08-01
**Estado:** aprobado. Plan de implementación en
[`docs/superpowers/plans/2026-08-01-sereno-implementacion.md`](../plans/2026-08-01-sereno-implementacion.md),
que corrige siete puntos de este documento (ver su sección *Correcciones al spec aplicadas en este plan*).

Todos los detalles de plataforma de este documento fueron verificados contra AOSP
(ramas `android14/15/16-release`), la documentación oficial y el APK de WhatsApp 2.26.30.77
decompilado. Donde el comportamiento real contradice lo que dice la documentación pública,
manda la fuente y queda anotado.

## 1. Problema

Trabajando de home office el teléfono está en silencio para no interrumpir. El costo es
perderse los mensajes que sí importan, y la modorra de media tarde. Se necesita lo inverso
de una app de notificaciones: silencio total salvo cuando escribe alguien de una lista corta,
y en ese caso un despertador, no un "ping".

**Criterio de éxito:** si un contacto marcado como urgente manda un WhatsApp mientras el modo
trabajo está armado, el teléfono suena a volumen de alarma hasta que lo apago, aunque esté
en silencio, boca abajo y con la pantalla bloqueada. Si escribe cualquier otro, no pasa nada.

## 2. Restricciones fundacionales

WhatsApp no expone ninguna API para leer mensajes personales entrantes. La única vía es leer
las **notificaciones del sistema** con `NotificationListenerService`, que exige un permiso
especial concedido a mano. De ahí se derivan tres límites que ninguna decisión de diseño puede
eludir:

1. **Chat muteado, archivado o "bloqueado" en WhatsApp ⇒ Sereno es ciego.** Verificado en el
   bytecode: `UpdateMessageNotificationRunnable` sale por una rama que loguea
   `suppressReason=CHAT_MUTED | CHAT_ARCHIVED | LOCKED_CHAT | NOT_RELEVANT_MESSAGE |
   NOT_SUPPORTED_MESSAGE | BOT_MESSAGE_STREAMING` y retorna **sin llamar a `notify()`**. No hay
   notificación que leer. Mitigación posible: detección pasiva y aviso, nada más (§10).
2. **No Molestar en "silencio total", o en prioridad con la categoría *Alarmas* desactivada,
   impide sonar y vibrar.** No es un mute de stream: Zen aplica
   `setRestriction(OP_PLAY_AUDIO, USAGE_ALARM, MODE_IGNORED)` y lo mismo con `OP_VIBRATE`, o sea
   que mata también el `MediaPlayer` propio. `ACCESS_NOTIFICATION_POLICY` no exime, y desde
   targetSdk 35 la app tampoco puede cambiar el estado global de DND. Único camino: detectar y
   avisar (§9).
3. **En iOS no existe API equivalente.** El proyecto es Android exclusivamente.

## 3. Decisiones tomadas

| Tema | Decisión |
|---|---|
| Plataforma | Android nativo, Kotlin + Jetpack Compose. Sideload por `adb`, sin Play Store. |
| Dispositivo objetivo | Motorola, Android 14–16. `minSdk 33`, `compileSdk 36`, `targetSdk 36` explícito. |
| Activación | Switch manual + horario opcional que arma y desarma solo. |
| Alarma | Despertador completo: tono propio en loop por el stream de ALARMA a volumen máximo, vibración, pantalla completa sobre el bloqueo, no para hasta apagarla. Corte de seguridad a los 2 min. |
| Selección de contactos | Aprendizaje (la app lista los chats que vio) + alta manual. Sin acceso a la agenda. |
| Alcance de mensajes | Solo chats 1-a-1 de WhatsApp. Grupos, canales y estados ignorados siempre. |
| No Molestar | La app no toca el estado del teléfono. Detecta las configuraciones de DND que la anulan y avisa. |
| Salida de audio | Altavoz del teléfono forzado por defecto, con opción de seguir la salida activa (§8). |

## 4. Fuera de alcance

Responder desde la alarma. Historial de mensajes. Backup o sincronización. Otras apps de
mensajería. Grupos. Llamadas de WhatsApp (ya suenan solas). Snooze. Múltiples perfiles de
horario. Leer el contenido de los mensajes para algo que no sea mostrarlo en la pantalla de
alarma.

## 5. Arquitectura

Un solo módulo. La regla que ordena todo: **el acoplamiento con Android se concentra en una
capa fina de traducción, y las decisiones viven en funciones puras.**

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
        └─ siempre  → RegistroStore.anotar() + ContactosStore.visto()
```

### Capas

**`core/`** — Kotlin puro, sin imports de `android.*`:

- `Modelos.kt`: `RawNotif`, `MensajeWa`, `Contacto`, `Config`, `Veredicto`.
- `Clasificador.kt`: `clasificar(RawNotif): MensajeWa?` (§7.1).
- `TriggerPolicy.kt`: `decidir(MensajeWa, Config, EstadoObservado, ahora): Veredicto` (§7.2).

**`data/`** — `ConfigStore`, `ContactosStore`, `RegistroStore` sobre un **único** `DataStore`
con `kotlinx.serialization`. Un solo `DataStore` por archivo por proceso — dos instancias tiran
`IllegalStateException`, y con un `NotificationListenerService` + Activities + `TileService`
es fácil equivocarse: va como singleton de `Application`. Prohibido `android:process` en el
manifest: el `DataStore` estándar no es multiproceso y se corrompe en silencio. `Serializer`
con `CorruptionException` + `ReplaceFileCorruptionHandler`, `Json { ignoreUnknownKeys = true }`.

**`service/`** — `SerenoListener : NotificationListenerService`, `WatchdogReceiver`
(`AlarmManager` encadenado), `SerenoTile : TileService`.

**`alarm/`** — `AlarmaService` (foreground service que sostiene el audio), `AlarmController`
(el efecto sonoro y su reversión) y `AlarmActivity` (la pantalla de apagado).

**`ui/`** — `MainActivity` y los bloques Compose.

### Foreground service: sí, pero solo mientras suena

**No** se usa un FGS para mantener vivo el listener: el sistema lo bindea con
`BIND_AUTO_CREATE | BIND_FOREGROUND_SERVICE`, o sea que el proceso ya corre en
`BOUND_FOREGROUND_SERVICE` y queda fuera de las reducciones de energía normales. Agregar un
FGS por ese motivo es cargo cult.

**Sí** se usa un FGS mientras la alarma suena, y por dos razones concretas: sostener la
reproducción con independencia de si la Activity llegó a lanzarse, y ofrecer el botón de apagado
en la notificación. Tipo `specialUse` — `dataSync` y `mediaProcessing` tienen tope de 6 h desde
Android 15, y la revisión del subtipo por parte de Play es irrelevante en sideload. Arrancarlo
desde `onNotificationPosted` es legal: el privilegio de arranque en background se propaga por el
binding de `system_server`. Si aun así `startForeground` tira
`ForegroundServiceStartNotAllowedException`, se captura y se reproduce igual desde el proceso del
listener.

### Por qué el horario no usa `AlarmManager`

La franja se evalúa **en el instante en que llega el mensaje**, dentro de `TriggerPolicy`. Cero
alarmas programadas, cero deriva. `AlarmManager` aparece una sola vez en el proyecto, y es para
el watchdog (§10).

## 6. Modelo de datos

```kotlin
data class Config(
    val armadoManual: Boolean = false,
    val horario: Horario? = null,
    val forzarAltavoz: Boolean = true,
    val volumenAlarmaPrevio: Int? = null,   // ≠ null ES el sentinela de restauración (§8)
    val salidaAudioPrevia: Int? = null,     // AudioDeviceInfo.type: el volumen se persiste POR salida
    val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b"),
    val pendientesPorNombre: Set<String> = emptySet(),   // altas manuales sin JID todavía
)

data class Horario(val dias: Set<DayOfWeek>, val desde: LocalTime, val hasta: LocalTime)

data class Contacto(
    val jid: String,                 // shortcutId crudo: "549...@s.whatsapp.net" o "...@lid"
    val nombreVisible: String,       // del Person del último Message, solo para mostrar
    val agendado: Boolean,           // derivado de android.people (§7.1)
    val urgente: Boolean,
    val vistoPorUltimaVez: Instant,
    val ultimoRowId: Long = -1,      // antirrebote (§7.2)
)

data class Entrada(                  // registro de diagnóstico, tope 20, circular
    val cuando: Instant,
    val remitente: String,
    val veredicto: String,           // "DISPARÓ" | "IGNORADO"
    val motivo: String,
)
```

**Identidad del chat: el `shortcutId`, siempre.** WhatsApp lo setea con el JID crudo
(`X.G0E`: `builder.mShortcutId = jid.getRawString()`, aplicado con `Notification.Builder.setShortcutId`
bajo `SDK_INT >= 26`). Se lee con `sbn.notification.shortcutId`. Es estable, no depende del idioma
ni del nombre guardado, y el sufijo dice qué tipo de chat es. **El nombre visible no es clave de
nada**: se guarda solo para la UI.

Consecuencia del `@lid`: los contactos con privacidad de número activada no exponen el teléfono,
y WhatsApp está migrando progresivamente a ese formato. El JID no se puede reconstruir desde un
número de la agenda — hay que guardar el que se observó.

Por eso **el alta manual es secundaria al aprendizaje**. Escribir un nombre a mano solo agrega una
entrada a `pendientesPorNombre`; cuando llega la primera notificación de un chat cuyo
`nombreVisible` coincide (normalizado: `trim`, minúsculas, sin diacríticos ni emoji, espacios
colapsados), se crea el `Contacto` con `urgente = true` y el nombre sale de la lista de
pendientes. La UI muestra los pendientes como tales — "esperando el primer mensaje" — para que
quede claro que todavía no protegen nada.

## 7. Reglas de disparo

### 7.1 Clasificador — whitelist, nunca blacklist

WhatsApp postea `MessagingStyle` para cosas que **no** son mensajes de chat: grupo suspendido
(`critical_app_alerts@1`), recordatorios (`other_notifications@1`), respuestas a estados (con el
`Person` prefijado `⤶`/`⤷`). Varias hasta con `shortcutId` de JID. Filtrar por lista negra es
perder. Se acepta **solo** si se cumple todo:

- `pkg ∈ Config.paquetes` **y** `pkg != nuestro propio paquete` — sin esto la notificación de
  alarma de Sereno se auto-alimenta.
- `shortcutId` termina en `@s.whatsapp.net` o `@lid`. Se descarta `@g.us`, `@newsletter` y
  `status@broadcast`. Fallback si no hay `shortcutId`:
  `extras.containsKey("android.isGroupConversation") && !extras.getBoolean(...)` — el
  `containsKey` importa, porque `MessagingStyle.isGroupConversation()` devuelve el default y
  miente si el extra falta.
- Tiene `MessagingStyle` reconstruible con
  `NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification()`.
- `category == "msg"` (`Notification.CATEGORY_MESSAGE`).
- **No** tiene `FLAG_GROUP_SUMMARY`.

El nombre a mostrar sale del `Person` del último `Message` de la `MessagingStyle`, **no** de
`android.title`. Motivo verificado: el framework sobrescribe `EXTRA_TITLE` en
`fixTitleAndTextExtras()` con el template `%1$s: %2$s` cuando hay `conversationTitle`, ese título
puede traer el plural **localizado** `(N mensajes)`, en RTL viene envuelto en marcas invisibles de
`BidiFormatter`, y `findLatestIncomingMessage()` puede devolver el `Person` propio porque WhatsApp
agrega también los mensajes `fromMe`. Se descarta la notificación si el remitente resuelto es
igual a `android.selfDisplayName`.

`android.subText` es **siempre null** en WhatsApp: R8 lo constant-foldeó a `setSubText(null)`.
No se lee.

`agendado` sale de la presencia de un URI `content://com.android.contacts/...` en
`android.people` — WhatsApp lo agrega solo si el contacto existe en la agenda. Es señal de UI,
no criterio de filtrado.

Nada de `default_filter_types` / `disabled_filter_types` en el manifest: las notificaciones hijas
de WhatsApp son `ONLY_ALERT_ONCE` y en algunas ramas `GROUP_ALERT_SUMMARY`, o sea que caen del
lado "silent" y se perdería la mitad de los mensajes.

### 7.2 TriggerPolicy — cuándo suena

`Ignorar(motivo)`, con el motivo al registro, ante:

- **No armado**: `armadoManual == false` y no hay horario activo que lo arme.
- **Fuera de horario**.
- **Remitente desconocido o no urgente**: no está en la lista, o está sin marcar.
- **Alarma ya sonando**.
- **No es mensaje nuevo**: `extras.getLong("last_row_id", -1) <= contacto.ultimoRowId`.
  WhatsApp repostea la misma notificación por motivos que no son mensaje nuevo (refresh de Wear,
  cambio de contadores, marcado como leído en otro dispositivo), y expone ese row id de su propia
  base como contador monotónico. No se usa `sbn.postTime` (cambia en cada repost), ni `sbn.key`
  (no cambia nunca), ni `sbn.tag` (no se pudo confirmar qué contiene en la ruta de mensajes).
- **Mensaje viejo**: `System.currentTimeMillis() - notification.when >= 120_000`. El `when` de
  WhatsApp es el timestamp **del mensaje**, no del posteo, y puede venir del pasado cuando la app
  sincroniza al reconectar. Sin esta condición, volver de un corte de red dispara la alarma por un
  mensaje de hace tres horas.

En cualquier otro caso, `Disparar`. **Armado efectivo** = `armadoManual || (horario != null && ahora ∈ horario)`.

Todo mensaje clasificado se anota en el registro y actualiza `Contacto.vistoPorUltimaVez` y
`ultimoRowId`, haya sonado o no. El aprendizaje funciona esté armado o no.

### 7.3 Reconexión sin falsos disparos

No hay replay: las notificaciones emitidas mientras el listener estuvo caído se pierden como
eventos, y al reconectar el sistema solo llama `onListenerConnected()`. Ahí se hace
`getActiveNotifications()` para **sembrar** el mapa `jid → ultimoRowId` **sin disparar ninguna
alarma**. Sin esto, cada reconexión del servicio despierta al usuario con mensajes ya vistos.

## 8. La alarma

`AlarmaService` (FGS `specialUse`) arranca y llama a `AlarmController.sonar(mensaje)`:

1. Persiste con escritura **síncrona** el índice actual de `STREAM_ALARM` y la salida de audio
   activa, **antes** de tocar nada. `volumenAlarmaPrevio != null` es el sentinela: mientras no sea
   null, hay un volumen pendiente de restaurar.
2. `setStreamVolume(STREAM_ALARM, max, 0)`. **flags = 0 siempre**: `FLAG_ALLOW_RINGER_MODES` sí
   tira `SecurityException`, y `FLAG_SHOW_UI` abre un popup sobre el lockscreen. Con `flags = 0`
   la llamada **no lanza excepción bajo DND: es un no-op silencioso**, así que el resultado se
   verifica releyendo `getStreamVolume()`. Si devuelve 0 significa **muteado** (convención de
   `AudioService`; el mínimo real de alarma es 1), y se intenta
   `adjustStreamVolume(STREAM_ALARM, ADJUST_UNMUTE, 0)` antes de dar el volumen por perdido.
3. `MediaPlayer` con `AudioAttributes(USAGE_ALARM, CONTENT_TYPE_SONIFICATION)`, `setLooping(true)`
   y `setWakeMode(ctx, PARTIAL_WAKE_LOCK)`, guardando referencia fuerte. **No** `Ringtone`:
   `Ringtone.play()` chequea `getStreamVolume(...) != 0` y no suena — sin avisar — si el stream
   está muteado. Fuente del tono: `res/raw/sereno_alarma.ogg` propio por defecto; el tono del
   sistema es opcional y evita `READ_MEDIA_AUDIO`, permisos persistentes de URI y el `IOException`
   de `prepare()`.
4. Si `Config.forzarAltavoz`, `setPreferredDevice(TYPE_BUILTIN_SPEAKER)`. `STREAM_ALARM` se rutea
   a la salida activa: con auriculares Bluetooth conectados —escenario normal en home office— la
   alarma sonaría **solo** ahí, y si los auriculares están en el escritorio no despierta a nadie.
5. Vibración en patrón repetido con `VibrationAttributes.USAGE_ALARM`.
6. Postea la notificación de alarma (§8.1).
7. Pide `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` **después** de todo lo anterior, y **reproduce igual
   si falla**. El listener de foco **ignora** `AUDIOFOCUS_LOSS`: es un despertador, no un
   reproductor. Se abandona el foco en todos los caminos de salida, incluido el de error, o el
   teléfono queda con los sonidos de otras apps suprimidos.
8. Corte de seguridad a los 2 minutos.

`apagar()` detiene audio y vibración, abandona el foco, restaura el volumen contra **la misma
salida** que se guardó, vuelve `volumenAlarmaPrevio` a null y para el FGS. Se invoca desde el
botón APAGAR, desde el corte de seguridad, desde `onDestroy` del servicio y de la Activity, y
desde el watchdog si encuentra el sentinela puesto sin alarma activa (§10).

**Volumen colgado.** `setStreamVolume` persiste en `Settings.System` y **sobrevive al reboot**;
nadie lo restaura por vos. De ahí que el valor previo se escriba en disco antes de modificar nada.

### 8.1 La notificación de alarma

Canal `sereno_alarma`: `IMPORTANCE_HIGH` (requisito duro del full-screen intent),
`setSound(null, null)` — el audio lo pone Sereno — y `AudioAttributes` con `USAGE_ALARM`, que es
lo que mira `ZenModeFiltering.isAlarm()`. Si el usuario baja la importancia del canal, la app **no
puede volver a subirla**: se detecta con `getNotificationChannel(id).importance` y se avisa.

Notificación: `setCategory(CATEGORY_ALARM)` (además de `USAGE_ALARM`, doble cobertura para el
filtro de Zen, y exime del *notification cooldown* de Android 15+), acción **Apagar** prominente,
`contentIntent` apuntando a la misma `AlarmActivity`. **Sin** `setSilent(true)` (en Android 16
bloquea el FSI), **sin** grupo, **sin** `BubbleMetadata`.

`setFullScreenIntent(pi, true)` con `PendingIntent.FLAG_IMMUTABLE`. El segundo parámetro es
prácticamente un no-op: solo setea `FLAG_HIGH_PRIORITY`, que está deprecado y solo aplica a
targetSdk < 26. **Lo único que decide que el FSI se lance es la importancia del canal.** No se
agrega `setPendingIntentCreatorBackgroundActivityStartMode`: quien envía el intent es SystemUI y
aporta sus propios privilegios.

**El FSI no dispara si la pantalla está encendida y desbloqueada** —
`FullScreenIntentDecisionProvider` devuelve `NO_FSI_EXPECTED_TO_HUN` y lo degrada a heads-up. Por
eso el audio lo reproduce el FGS **siempre**, con independencia del FSI, y la notificación está
diseñada para funcionar también como heads-up pegajoso: título claro, botón de apagado grande y
`contentIntent` que lleva a la pantalla de apagado. Ese diseño cubre gratis el caso en que el
permiso de FSI estuviera revocado, porque `makeStickyHun()` degrada a exactamente eso.

Repostear la misma notificación (mismo id/tag) **no** vuelve a disparar el FSI: la decisión se
toma solo en `HeadsUpCoordinator.onEntryAdded`. Si hiciera falta re-alertar, va `cancel()` +
re-post.

`AlarmActivity`: `android:showWhenLocked="true"`, `android:turnScreenOn="true"`,
`android:excludeFromRecents`, `FLAG_KEEP_SCREEN_ON`. **Se termina al apagar**, no se reusa la
instancia: `setTurnScreenOn` es one-shot por resume. No se usa `ACQUIRE_CAUSES_WAKEUP`, que exige
el permiso `TURN_SCREEN_ON` (`signature|privileged`) y está cerrado para una app normal; SystemUI
ya despierta el dispositivo con `wakeUpForFullScreenIntent()` antes de enviar el intent.

## 9. Interfaz y permisos

**`MainActivity`** — pantalla única, cuatro bloques:

1. **Estado.** Una línea por problema, cada una con el botón que abre exactamente ese ajuste:
   - Acceso a notificaciones (`Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`).
   - **`POST_NOTIFICATIONS`: bloqueante duro.** Si está denegado,
     `NotificationManagerService` descarta la notificación **antes de encolarla**, así que no hay
     FSI ni heads-up: queda el audio a ciegas, sin pantalla de apagado. Se chequea con
     `areNotificationsEnabled()` en cada arranque.
   - Full-screen intent: `canUseFullScreenIntent()` (API 34) en `onResume` — el usuario lo puede
     revocar después. Deep link a `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` **con el Uri
     `package:`**, que es obligatorio, envuelto en try/catch con fallback a
     `ACTION_APP_NOTIFICATION_SETTINGS`.
   - Importancia del canal por debajo de `IMPORTANCE_HIGH`.
   - **DND que anula la alarma**: `getCurrentInterruptionFilter()` y
     `getConsolidatedNotificationPolicy().priorityCategories and PRIORITY_CATEGORY_ALARMS`.
   - Optimización de batería (`isIgnoringBatteryOptimizations()`), más las instrucciones de
     Motorola (§10).
2. **Armado.** Switch grande arriba de todo, horario opcional plegado debajo, y un texto en
   lenguaje natural: *"Armado hasta las 18:00"* / *"Desarmado — se arma solo lun a vie 9:00"*.
3. **Contactos.** Chats vistos con su toggle, ordenados por más reciente, marcando cuáles están
   agendados. Alta manual (queda pendiente hasta verlo una vez). Botón **Probar alarma**.
4. **Registro.** Últimas 20 notificaciones clasificadas con veredicto y motivo.

**`SerenoTile`** — es el **indicador canónico de armado**, no la notificación: desde Android 14
una notificación `setOngoing(true)` sin FGS es descartable por el usuario en todas las apps.
Requiere `meta-data` `ACTIVE_TILE=true` y `TOGGLEABLE_TILE=true`, porque
`TileService.requestListeningState()` **no hace nada** sin `ACTIVE_TILE`. Un solo `updateTile()`
por ciclo de escucha, todo envuelto en try/catch (con targetSdk 33+ lanza excepciones si la
petición no es válida). Para abrir la app desde el tile va
`startActivityAndCollapse(PendingIntent)`: **el overload con `Intent` lanza excepción** con
targetSdk 34+. `StatusBarManager.requestAddTileService()` se ofrece una sola vez, al terminar el
onboarding, desde una Activity en foreground, persistiendo que ya se ofreció.

### Permisos

```
POST_NOTIFICATIONS                   runtime, API 33+   BLOQUEANTE
USE_FULL_SCREEN_INTENT               normal|appop       se auto-concede en sideload; verificar igual
USE_EXACT_ALARM                      normal, API 33     para el watchdog; NO SCHEDULE_EXACT_ALARM
FOREGROUND_SERVICE
FOREGROUND_SERVICE_SPECIAL_USE                          FGS de la alarma
WAKE_LOCK                            normal             MediaPlayer.setWakeMode
VIBRATE
MODIFY_AUDIO_SETTINGS                normal             inocuo, algunos OEM lo miran
REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
ACCESS_NOTIFICATION_POLICY           opcional           habilita setBypassDnd del canal
TURN_SCREEN_ON                       opcional           solo para aparecer en Acceso especial
BIND_NOTIFICATION_LISTENER_SERVICE   en el <service>
BIND_QUICK_SETTINGS_TILE             en el <service> del tile
```

`USE_FULL_SCREEN_INTENT` **se concede al instalar en sideload**, contra lo que sugiere la
documentación de Play: en AOSP es `normal|appop`, el app-op queda en `MODE_DEFAULT` y resuelve por
el permiso, y `checkUseFullScreenIntentPermission()` no mira categoría, rol ni manifest. Quien lo
revoca es Play Store vía `SessionParams.setPermissionState()`. Igual se verifica en runtime.

`ACCESS_NOTIFICATION_POLICY` es opcional y se pide por el motivo correcto — habilitar
`setBypassDnd(true)` en el canal — nunca presentado como "para que suene". No hay deep link
per-app, así que el usuario cae en una lista y hay que guiarlo por texto. Si se concede después de
creado el canal, el canal se recrea con id versionado (`sereno_alarma_v2`): `bypassDnd` queda
pisado en silencio si el canal se creó sin el permiso.

**Restricted settings.** Android 13+ deja inerte el toggle de acceso a notificaciones para apps
instaladas por un instalador que no usa sesiones. `adb install` no cae en ese caso, pero si el APK
se pasa por archivo hay que hacer *Ajustes > Apps > Sereno > ⋮ > Permitir ajustes restringidos*,
o `adb shell appops set <pkg> ACCESS_RESTRICTED_SETTINGS allow`. Va al README.

## 10. Fiabilidad y modos de falla

| Falla | Mitigación |
|---|---|
| Contacto urgente muteado, archivado o en chat bloqueado | **Sin solución.** Detección pasiva: si un contacto marcado como urgente no aparece hace más de 3 días, el bloque de estado lo señala ("¿lo tenés silenciado o archivado?"). Se explica en el onboarding. |
| DND en silencio total o sin categoría *Alarmas* | **Sin solución.** Detección y aviso en el bloque de estado, chequeado también justo antes de armar. |
| El binding muere de forma permanente (reemplazo del APK, fallo al recrear) | `onBindingDied` reintenta **una sola vez** a los 10 s; si falla, el listener queda muerto hasta un reboot. De ahí que el watchdog sea obligatorio. |
| El listener queda caído | Watchdog cada ~15 min: verifica `isNotificationListenerAccessGranted()` y un heartbeat persistido — el timestamp del último `onListenerConnected` o callback recibido. Si el acceso sigue concedido pero el heartbeat tiene más de 30 min, ejecuta `requestUnbind()` **seguido de** `requestRebind()`. `requestRebind()` solo no sirve: tiene un early-return y únicamente funciona si el componente está en `mSnoozing`. El toggle de componente con `setComponentEnabledSetting` queda como último recurso — puede **revocar el acceso a notificaciones** de forma persistente por una carrera en `trimApprovedListsForInvalidServices`, así que si se usa, se verifica el acceso después. |
| El watchdog no corre | Se usa `AlarmManager.setExactAndAllowWhileIdle()` encadenado (~15 min; el sistema permite uno cada ~9 min). **WorkManager no sirve**: Doze difiere `JobScheduler` indefinidamente y Android 16 agrega cuotas por bucket. |
| Reboot | El rebind lo hace `system_server` al recibir `ACTION_USER_UNLOCKED`. **Ventana ciega asumida:** entre el reinicio y el primer desbloqueo, Sereno no ve nada. |
| Motorola mata el proceso | **No es stock.** `com.motorola.batterycare` tiene reportes de matar apps *incluso con la opción desactivada*, más Adaptive Battery y una pantalla "Managing background apps" que no está en el árbol de Ajustes. El onboarding incluye: exclusión estándar de batería (por intent), e instrucciones textuales para *Ajustes > Apps > Sereno > Uso de batería > Sin restricciones* — no hay intent que lleve ahí. |
| Force-stop | Android 15 cancela **todos** los `PendingIntent` de la app y la deja en *stopped state* hasta que el usuario la abra. Detectable con `ApplicationStartInfo.wasForceStopped()`: se avisa al abrir. |
| Volumen colgado al máximo | Sentinela en disco (§8), restaurado en `finally`, en `onDestroy` del servicio y de la Activity, y por el watchdog si encuentra `restorePending` sin alarma activa. |
| Ráfaga de mensajes | `last_row_id` monotónico + guarda de alarma ya sonando (§7.2). |
| Alarma solo en auriculares BT | Altavoz forzado por defecto, configurable (§8). |
| Texto redactado (OTP, Android 15) | Irrelevante: se dispara por remitente, nunca por contenido. |

## 11. Testing

`core/` no importa `android.*`, así que se prueba con JUnit puro, sin Robolectric ni emulador.

**`Clasificador`** — un fixture de `RawNotif` por caso, construidos a partir de los bundles reales
documentados: mensaje 1-a-1, `@lid`, grupo `@g.us`, `@newsletter`, `status@broadcast`,
`FLAG_GROUP_SUMMARY`, canal `critical_app_alerts@1` con `MessagingStyle` (grupo suspendido), canal
`other_notifications@1` (recordatorio), respuesta a estado con `Person` prefijado `⤶`, mensaje
propio cuyo remitente resuelto es `selfDisplayName`, notificación del propio paquete, mensaje de
media cuyo texto es el placeholder localizado.

**`TriggerPolicy`** — matriz de: armado/desarmado × dentro/fuera de horario × urgente / no urgente
/ desconocido × alarma sonando o no × `last_row_id` mayor / igual / menor × `when` fresco / viejo.
Cada caso verifica el veredicto **y el motivo**, porque el motivo es lo que se muestra.

Lo demás se verifica a mano en el dispositivo, y solo en el dispositivo — el emulador no reproduce
ni la capa de Motorola ni el ruteo de audio:

```
adb shell cmd notification allow_listener <pkg>/<pkg>.service.SerenoListener
adb shell appops get <pkg> USE_FULL_SCREEN_INTENT        # esperado: default o allow
adb shell dumpsys notification --noredact                # listeners bound, snoozed, decisiones de FSI
adb shell cmd notification set_dnd priority|alarms|none|off
adb shell settings get global mute_alarm_stream_with_ringer_mode
adb shell dumpsys audio | grep -A5 ringer
```

Se prueba con el "No molestar" **y** el "Descanso" de Motorola, con auriculares BT conectados, con
Battery Saver activo, y se verifica que el listener siga bindeado después de 24–48 h reales.

## 12. Build

Sin Android Studio, sobre el JDK 21 ya instalado:

```
cmdline-tools rev 22.0 → $ANDROID_HOME/cmdline-tools/latest/
platform-tools 37.0.1 · platforms;android-36 · build-tools;36.0.0
compileSdk 36 · targetSdk 36 (explícito) · minSdk 33
AGP 8.13 + Gradle 8.14.x
Kotlin 2.4.10 + org.jetbrains.kotlin.plugin.compose (misma versión que Kotlin)
Compose BOM 2026.06.01 · datastore 1.2.1 · kotlinx-serialization-json 1.11.0
ANDROID_HOME (ANDROID_SDK_ROOT está deprecado)
```

**AGP 8.13, no AGP 9.** AGP 9 activa `builtInKotlin` y `newDsl` por defecto: `kotlin-android` pasa
a ser incompatible, `kotlinOptions {}` desaparece y `targetSdk` hereda de `compileSdk` si no se
declara. Es una migración de DSL sin ningún beneficio para este proyecto.

**`minSdk 33`, no 29.** El teléfono es Android 14+ y la app es para un solo dispositivo. Con 33,
`POST_NOTIFICATIONS`, `USE_EXACT_ALARM` y `requestAddTileService` existen siempre, y el único
guard de versión que queda en todo el proyecto es `canUseFullScreenIntent()` (API 34).

Licencias headless: `yes | sdkmanager --licenses > /dev/null || true` — el `yes |` provoca SIGPIPE
y puede romper un `set -e`.

Ciclo: `./gradlew installDebug` con el teléfono por USB.

## 13. Riesgos conocidos

- **El formato de las notificaciones de WhatsApp no es una API y puede cambiar sin aviso.** Es el
  riesgo estructural del proyecto. El bloque de registro y los fixtures del clasificador existen
  para que diagnosticar un cambio sea cuestión de minutos. Los ids de canal ya se renuevan con
  sufijo incremental (`other_notifications@1`, `individual_chat_defaults`…), por eso toda
  comparación de `channelId` es `startsWith`, nunca `equals`.
- **WhatsApp Business (`com.whatsapp.w4b`) no está verificado.** El paquete está en la lista por
  defecto y se loguea el bundle crudo la primera vez que aparezca uno nuevo.
- **`Ranking.isConversation()` y `getConversationShortcutInfo()` no se usan.** Dependen de que
  WhatsApp publique un shortcut long-lived cuyo id coincida con el JID, cosa que no se pudo
  confirmar y que históricamente no hacía. `notification.shortcutId` existe igual, porque es lo que
  la app pasó a `setShortcutId()`.
- **Los callbacks del listener son `@UiThread` desde API 24.** Todo el trabajo pesado —
  `DataStore`, clasificación, arranque del FGS — sale del hilo del binder.
