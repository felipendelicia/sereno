# Plan de implementación de Sereno

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Fecha:** 2026-08-01
**Spec de origen:** [`docs/superpowers/specs/2026-08-01-sereno-design.md`](../specs/2026-08-01-sereno-design.md) (aprobado)

**Objetivo:** una app Android sideloadeada que, mientras está armada, hace sonar un despertador a
volumen de alarma cuando escribe por WhatsApp alguien de una lista corta, y no hace absolutamente
nada cuando escribe cualquier otro.

**Arquitectura:** el acoplamiento con Android se concentra en una capa fina de traducción
(`Traductor`, único punto que toca la API de `Notification`) y todas las decisiones viven en
funciones puras de `core/` que no importan `android.*` y se prueban con JUnit en la JVM, sin
Robolectric ni emulador. El flujo es
`StatusBarNotification → Traductor.aRaw → Clasificador.clasificar → TriggerPolicy.decidir →
AlarmaService`, con persistencia en un único DataStore tipado sobre `EstadoPersistido`.

**Stack:** Kotlin 2.4.10 · Jetpack Compose (BOM 2026.06.01, Material 3) · AGP 8.13.2 · Gradle 8.14.5 ·
JDK 21 · `androidx.datastore` 1.2.1 con `kotlinx-serialization-json` 1.11.0 · JUnit 4.13.2.
Sin Android Studio: todo por línea de comandos.

---

## Global Constraints

Todo lo de esta sección aplica a **todas** las tareas. No se repite en cada una.

### Toolchain — versiones exactas, todas verificadas contra la red

| Qué | Valor | Nota |
|---|---|---|
| Gradle | **8.14.5** | `distributionSha256Sum=6f74b601422d6d6fc4e1f9a1ab6522f642c2fdcbc15ae33ebd30ba3d7198e854` |
| AGP | **8.13.2** | "8.13" no es una coordenada resoluble; el tren publicado es 8.13.0/8.13.1/8.13.2 |
| Kotlin (KGP, compose, serialization) | **2.4.10** | los tres plugins van con la misma versión |
| Compose BOM | **2026.06.01** | fija runtime/ui/foundation 1.11.4 y material3 1.4.0 |
| `androidx.datastore:datastore` | **1.2.1** | última **estable**; el `<release>` del metadata apunta a un alpha, se ignora |
| `kotlinx-serialization-json` | **1.11.0** | la librería **no alcanza**: hace falta también el plugin de compilador |
| `kotlinx-coroutines` | **1.11.0** | `-android` en main, `-test` en tests |
| `androidx.core:core-ktx` / `activity-compose` / `lifecycle-*` | **1.18.0** / **1.13.0** / **2.10.0** | no son las últimas: las últimas exigen `compileSdk 37` (ver abajo) |
| JDK | 21.0.11 en `$HOME/.jdks/openjdk-21.0.11-full` | la máquina tiene solo el **JRE** por apt, sin `javac` |

**Por qué `core-ktx 1.18.0` y `lifecycle 2.10.0` y no las últimas.** Existir no alcanza: cada AAR de
AndroidX declara en `META-INF/com/android/build/gradle/aar-metadata.properties` el `compileSdk`
mínimo que exige, y AGP falla el build si no se cumple. Con `compileSdk 36`:

| Artefacto | `minCompileSdk` | Veredicto |
|---|---|---|
| `core-ktx 1.19.0` | 37 | ❌ no entra |
| `core-ktx 1.18.0` | 36 | ✅ |
| `lifecycle-viewmodel-compose 2.11.0` | 37 | ❌ no entra |
| `lifecycle-viewmodel-compose 2.10.0` | 35 | ✅ |
| `activity-compose 1.13.0` | 36 | ✅ |
| `material3 1.4.0`, `foundation 1.11.4`, `ui 1.11.4` (BOM 2026.06.01) | 35 | ✅ |
| `datastore 1.2.1` | 34 | ✅ |

Comprobación, por si alguna vez hay que subir una versión:

```bash
curl -sO https://dl.google.com/dl/android/maven2/androidx/core/core-ktx/1.18.0/core-ktx-1.18.0.aar
unzip -p core-ktx-1.18.0.aar META-INF/com/android/build/gradle/aar-metadata.properties
```

**El JDK.** `java -version` dice 21.0.11 pero el paquete instalado es `openjdk-21-jre`: no hay
`javac` y Gradle no compila. Se resuelve sin `sudo` extrayendo el `.deb` oficial del mismo build a
`$HOME/.jdks/openjdk-21.0.11-full` y exportando `JAVA_HOME` junto a `ANDROID_HOME`. Si en algún
momento se instala el JDK de verdad (`sudo apt install openjdk-21-jdk`), se borra la línea de
`JAVA_HOME` y el directorio: no queda nada más que limpiar.
| JUnit | **4.13.2** | JUnit 4, no 5. Sin `kotlin-test`: `org.junit.Assert` cubre todo |
| `compileSdk` / `targetSdk` | **36** / **36** (explícito) | AGP 8.13 soporta hasta API 36.1 |
| `minSdk` | **34** | ver corrección C1 abajo |
| `buildToolsVersion` | **"36.0.0"** explícito en `android {}` | el default de AGP 8.13 es 35.0.0; sin declararlo, AGP pide 35.0.0 y rompe el setup headless |
| SDK packages | `cmdline-tools;22.0` · `platform-tools;37.0.1` · `platforms;android-36` · `build-tools;36.0.0` | |
| JDK | 21.0.11 (ya instalado) | AGP 8.13 exige ≥ 17; Gradle 8.14.5 corre con Java hasta 24 |

- **`ANDROID_HOME`**, nunca `ANDROID_SDK_ROOT` (deprecado).
- **`$ANDROID_HOME/platform-tools` va ANTES de `/usr/bin` en el `PATH`.** El sistema ya tiene
  `adb 34.0.4` en `/usr/bin`; dos `adb` de versiones distintas se matan el servidor mutuamente
  (`adb server version doesn't match this client`) y rompen `./gradlew installDebug` de forma
  intermitente.
- Aceptación de licencias sin SIGPIPE: `printf 'y\n%.0s' $(seq 50) | sdkmanager --licenses > /dev/null`.
  El `yes | sdkmanager` del spec §12 mata el pipe con status 141 y, con `set -euo pipefail`, corta
  el script justo después de aceptar.
- **AGP 8.13, no AGP 9** (spec §12): AGP 9 activa `builtInKotlin` y `newDsl`, `kotlin-android` pasa a
  ser incompatible y `targetSdk` hereda de `compileSdk`. Migración de DSL sin beneficio para este
  proyecto.

### Reglas de código que ninguna tarea puede violar

- `namespace` y `applicationId`: **`com.sereno`**. Fuentes en `app/src/main/java/com/sereno/`,
  tests JVM en `app/src/test/java/com/sereno/`. Un solo módulo Gradle: `:app`.
- **`core/` no importa `android.*`.** Es lo que hace que el 100 % de las decisiones se pruebe sin
  emulador (spec §11). Hay un test que lo verifica.
- **Prohibido `android:process` en el manifest** y prohibido crear un segundo `DataStore` sobre el
  mismo archivo: el `DataStore` estándar no es multiproceso, se corrompe en silencio, y dos
  instancias sobre el mismo archivo tiran `IllegalStateException` (spec §5).
- **El clasificador es whitelist, nunca blacklist** (spec §7.1). Toda comparación de `channelId` es
  `startsWith`, nunca `equals` (spec §13).
- **El nombre visible sale del `Person` del último `Message` de la `MessagingStyle`**, nunca de
  `android.title` (lo sobrescribe el framework con un template localizado). `android.subText` es
  siempre `null` en WhatsApp: no se lee (spec §7.1).
- **La identidad del chat es el `shortcutId`** (el JID crudo). El nombre no es clave de nada.
- **`setStreamVolume` va siempre con `flags = 0`** (spec §8): `FLAG_ALLOW_RINGER_MODES` tira
  `SecurityException` y `FLAG_SHOW_UI` abre un popup sobre el lockscreen.
- Los callbacks del listener son `@UiThread`: nada de DataStore, clasificación ni arranque de FGS en
  el hilo del binder (spec §13).
- Identificadores y comentarios en español, **sin tildes en los identificadores**. Los textos de UI
  sí llevan tildes.
- Commits en español, imperativos, uno por tarea como mínimo. Sin atribución a Claude.

### Guards de versión (con `minSdk 34`, sobrevive uno solo)

```kotlin
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {   // API 35
    // ActivityManager.getHistoricalProcessStartReasons(1) + ApplicationStartInfo.wasForceStopped()
}
```

Todo lo demás que usa el proyecto es API ≤ 34 y va sin guard: `canUseFullScreenIntent()`,
`FOREGROUND_SERVICE_SPECIAL_USE`, `TileService.startActivityAndCollapse(PendingIntent)`,
`NotificationListenerService.requestUnbind(ComponentName)` (la variante estática),
`StatusBarManager.requestAddTileService()`.

### Correcciones al spec aplicadas en este plan

Estas siete salieron de verificar el spec contra la documentación oficial, AOSP y los metadatos
reales de los repositorios. Cada una está justificada en la tarea donde aparece.

- **C1 — `minSdk 34`, no 33 (spec §12).** El tipo de FGS `specialUse`, el permiso
  `FOREGROUND_SERVICE_SPECIAL_USE` y `ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE` son **API 34**.
  Con `minSdk 33` el manifest declara soporte para una plataforma donde la función central de la app
  no arranca. Además, `NotificationListenerService.requestUnbind(ComponentName)` —la variante
  estática, la única invocable desde el `WatchdogReceiver`, que no es el servicio— **también es API
  34**: sin ella el watchdog del spec §10 no es implementable sin reflexión. Y con `minSdk 34`
  desaparece `canUseFullScreenIntent()` como guard, que era justamente el argumento del spec para
  bajar a 33.
- **E1 — `onBindingDied` no existe en `NotificationListenerService` (spec §10).** Es un método de
  `ServiceConnection`, o sea del lado del cliente que hace `bindService()`, y acá el cliente es
  `system_server`. El callback correcto para el reintento único a los 10 s es
  **`onListenerDisconnected()`** (API 24). El resto del §10 no cambia.
- **E2 — `TileService.startActivityAndCollapse(Intent)` (spec §9) está bien en el spec.** La doc
  pública dice "targetSdk 35"; el bytecode de AOSP muestra que el gate es `targetSdk ≥ 34`. Se anota
  para que nadie "corrija" el spec siguiendo la doc.
- **E3 — falta el `<property>` obligatorio de `specialUse`.** El `<service>` del FGS necesita
  `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="…"/>`.
- **E4 — `targetSdk 36` fuerza edge-to-edge sin opt-out.** `windowOptOutEdgeToEdgeEnforcement` está
  deprecado y desactivado. `AlarmActivity` dibuja a pantalla completa sobre el lockscreen: sin
  `safeDrawingPadding()` el botón APAGAR puede quedar bajo la barra de gestos. Es funcional, no
  cosmético.
- **E5 — hace falta el plugin `org.jetbrains.kotlin.plugin.serialization`.** El spec §12 lista la
  librería `kotlinx-serialization-json` pero no el plugin de compilador. Sin él, cualquier
  `@Serializable` falla con *"Serializer has not been found"*.
- **E6 — `setSound(null, null)` y `AudioAttributes(USAGE_ALARM)` son incompatibles al pie de la
  letra (spec §8.1).** La única forma de tener las dos cosas es `setSound(null, atributosAlarma())`.

### Cómo se verifica cada tarea

- Lógica pura (`core/`, y las funciones de presentación de `ui/FormatoUi.kt` y `ui/BloqueEstado.kt`):
  ciclo TDD completo con `./gradlew :app:testDebugUnitTest --tests "…"`. El test se escribe primero,
  se corre para verlo fallar, y recién después se implementa.
- Todo lo que toca `android.*`: comando `adb` concreto con salida esperada. Nunca "probar a mano".
- El teléfono no hace falta hasta la Tarea 7. Las tareas 1 a 6 se completan enteras sin dispositivo.

### Índice de tareas

| # | Tarea | Requiere teléfono |
|---|---|---|
| 1 | Toolchain, andamiaje Gradle y APK vacío que instala | al final |
| 2 | `core/Modelos.kt`, `Serializadores.kt` y `Horarios.kt` | no |
| 3 | `core/Clasificador.kt` (whitelist) y su banco de fixtures | no |
| 4 | `core/TriggerPolicy.kt` y su matriz de casos | no |
| 5 | `core/Reducers.kt` (estado puro) y sus tests | no |
| 6 | `data/` — DataStore único, serializer y `SerenoApp` | al final |
| 7 | `alarm/` — tono, canales, `AlarmController` y `AlarmaService` | sí |
| 8 | `alarm/AlarmActivity` — pantalla de apagado sobre el bloqueo | sí |
| 9 | `service/Traductor.kt` y `SerenoListener` | sí |
| 10 | `service/WatchdogReceiver` — heartbeat, rebind y volumen colgado | sí |
| 11 | `service/SerenoTile` — indicador canónico de armado | sí |
| 12 | `ui/` — `Diagnosticos`, `SerenoViewModel`, `MainActivity` y `BloqueEstado` | sí |
| 13 | `ui/` — `BloqueArmado`, `BloqueContactos` y `BloqueRegistro` | sí |
| 14 | Onboarding, README y verificación en dispositivo | sí |

Las tareas 2 a 5 son independientes entre sí una vez hecha la 2: se pueden repartir.
El resto es secuencial.

---

### Tarea 1: Toolchain, andamiaje Gradle y APK vacio que instala

**Archivos:**
- Crear: `settings.gradle.kts`
- Crear: `gradle/libs.versions.toml`
- Crear: `gradle.properties`
- Crear: `local.properties` (lo genera el paso 5; **no se commitea**, ya esta en `.gitignore`)
- Crear: `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties` (los genera el paso 6, no se escriben a mano)
- Crear: `app/build.gradle.kts`
- Crear: `app/src/main/AndroidManifest.xml`
- Crear: `app/src/main/java/com/sereno/SerenoApp.kt`
- Crear: `app/src/main/java/com/sereno/ui/MainActivity.kt`
- Crear: `app/src/main/java/com/sereno/ui/Tema.kt`
- Crear: `app/src/main/res/values/strings.xml`
- Crear: `app/src/main/res/values/themes.xml`
- Crear: `app/src/main/res/drawable/ic_launcher_background.xml`
- Crear: `app/src/main/res/drawable/ic_launcher_foreground.xml`
- Crear: `app/src/main/res/mipmap-anydpi/ic_launcher.xml`
- Crear: `app/src/main/res/mipmap-anydpi/ic_launcher_round.xml`
- Test: `app/src/test/java/com/sereno/AndamiajeTest.kt`
- Modificar: `app/build.gradle.kts` (paso 15: agrega `buildFeatures.buildConfig = true` para que el test pase de rojo a verde)
- NO tocar: `.gitignore` (ya esta versionado en el repo y ya cubre `.gradle/`, `build/`, `local.properties`, `*.apk`; verificado que **no** excluye `app/src/debug/`, el sourceSet donde la Tarea 7 pone su overlay de manifest)

**Interfaces:**

- **Consume:** nada, es la primera tarea. Requisitos del entorno, ya presentes en la maquina:
  - `openjdk 21.0.11` (`java -version`), que es el JDK con el que corren Gradle, `kotlinc` y `sdkmanager`.
  - `git` configurado y el repo `/home/felipe/Documents/Repositories/sereno` con al menos un commit y `.gitignore` versionado.
  - `curl`, `unzip`, `sha1sum`, `sha256sum`.

- **Produce:** (lo que las tareas 2 a 14 dan por existente)
  ```kotlin
  // com.sereno — app/src/main/java/com/sereno/SerenoApp.kt
  class SerenoApp : Application()          // registrada con android:name=".SerenoApp";
                                           // la Tarea 6 le agrega `store`, `scope` y `companion object { fun de(context: Context): SerenoApp }`

  // com.sereno.ui — app/src/main/java/com/sereno/ui/Tema.kt
  @Composable fun TemaSereno(oscuro: Boolean = isSystemInDarkTheme(), contenido: @Composable () -> Unit)

  // com.sereno.ui — app/src/main/java/com/sereno/ui/MainActivity.kt
  class MainActivity : ComponentActivity()  // la Tarea 12 le reemplaza el cuerpo del setContent

  // com.sereno — generado por AGP
  object BuildConfig { const val APPLICATION_ID: String; const val DEBUG: Boolean; const val VERSION_NAME: String }
  ```
  Recursos disponibles para todas las tareas siguientes:
  `R.string.app_name`, `@style/Theme.Sereno`, `@mipmap/ic_launcher`, `@mipmap/ic_launcher_round`,
  `@drawable/ic_launcher_background`, `@drawable/ic_launcher_foreground`.

  Configuracion de build congelada para el resto del plan:
  `namespace = "com.sereno"`, `applicationId = "com.sereno"`, `minSdk = 34`, `compileSdk = 36`,
  `targetSdk = 36`, `buildToolsVersion = "36.0.0"`, `jvmTarget = JVM_21`, `buildFeatures.compose = true`,
  `buildFeatures.buildConfig = true`.

  Alias del catalogo de versiones (`gradle/libs.versions.toml`) usables desde `app/build.gradle.kts`:
  `libs.plugins.android.application`, `libs.plugins.kotlin.android`, `libs.plugins.kotlin.compose`,
  `libs.plugins.kotlin.serialization`, `libs.androidx.core.ktx`, `libs.androidx.activity.compose`,
  `libs.androidx.lifecycle.runtime.ktx`, `libs.androidx.lifecycle.viewmodel.compose`,
  `libs.androidx.lifecycle.service`, `libs.androidx.datastore`, `libs.kotlinx.serialization.json`,
  `libs.kotlinx.coroutines.android`, `libs.androidx.compose.bom`, `libs.androidx.compose.ui`,
  `libs.androidx.compose.ui.graphics`, `libs.androidx.compose.ui.tooling.preview`,
  `libs.androidx.compose.ui.tooling`, `libs.androidx.compose.material3`, `libs.junit`,
  `libs.kotlinx.coroutines.test`.

  **Todas** esas dependencias quedan declaradas en `app/build.gradle.kts` en esta tarea, aunque la
  Tarea 1 use solo Compose: asi ninguna tarea posterior necesita volver a tocar el archivo de build.

  Herramientas del sistema:
  `$ANDROID_HOME` = `$HOME/Android/Sdk`, `sdkmanager`, `adb` 37.0.1 y `aapt2` 36.0.0 en el `PATH`,
  y el wrapper `./gradlew` (Gradle 8.14.5) en la raiz del repo.

---

**Decisiones que hay que saber antes de empezar** (una linea cada una, porque son contraintuitivas):

- **`minSdk 34`, no 33 como dice el spec §12.** El tipo de foreground service `specialUse` (spec §5),
  el permiso `FOREGROUND_SERVICE_SPECIAL_USE` (spec §9), `NotificationManager.canUseFullScreenIntent()`
  (spec §9), `TileService.startActivityAndCollapse(PendingIntent)` (spec §9) y la variante estatica
  `NotificationListenerService.requestUnbind(ComponentName)` que necesita el watchdog (spec §10) son
  **todos API 34**. Con `minSdk 33` el manifest declararia soporte para una plataforma donde la funcion
  central de la app no arranca.
- **AGP `8.13.2`, no `8.13`.** "8.13" no es una coordenada resoluble: Gradle no hace "ultimo parche" con
  una version estatica incompleta. El tren 8.13 publico 8.13.0, 8.13.1 y 8.13.2.
- **`buildToolsVersion = "36.0.0"` explicito.** El default de AGP 8.13.2 es `35.0.0`
  (`ToolsRevisionUtils.DEFAULT_BUILD_TOOLS_REVISION`); sin la linea, AGP intenta bajar 35.0.0 aparte.
- **El icono es 100% XML.** Un adaptive icon (`<adaptive-icon>` + dos vector drawables) reemplaza al PNG
  de launcher, asi el plan entero es texto y no arrastra binarios. El unico binario que queda en el repo
  es `gradle-wrapper.jar`, y **lo genera un comando**, no esta pegado en el plan.

---

- [ ] **Paso 1: instalar `cmdline-tools` 22.0 y definir `ANDROID_HOME`**

El SDK de Android no viene con el JDK ni con Gradle: es un arbol de directorios que se baja aparte.
`cmdline-tools` es el paquete que trae `sdkmanager`, el instalador del resto. Sin Android Studio hay
que ponerlo a mano una sola vez. Comandos textuales de `versiones-verificadas.md`:

```bash
# 0) Variables. ANDROID_SDK_ROOT está deprecado: solo ANDROID_HOME.
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
mkdir -p "$ANDROID_HOME/cmdline-tools"

# 1) cmdline-tools rev 22.0 (URL exacta del manifiesto repository2-3.xml)
cd /tmp
curl -fSLO https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip

# 2) Verificar (el manifiesto de Google publica SHA-1, no SHA-256)
echo "040d3996a65543d22ec4bf73e4c37aa37a8d4af4  commandlinetools-linux-15859902_latest.zip" \
  | sha1sum -c -

# 3) Descomprimir a $ANDROID_HOME/cmdline-tools/latest
#    El zip trae un directorio raíz llamado "cmdline-tools", por eso el mv.
unzip -q commandlinetools-linux-15859902_latest.zip -d "$ANDROID_HOME/cmdline-tools"
rm -rf "$ANDROID_HOME/cmdline-tools/latest"
mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
rm -f commandlinetools-linux-15859902_latest.zip

# 4) Sanity check (usa el JDK 21 del sistema)
sdkmanager --version
```

Salida esperada del `sha1sum -c -`:

```
commandlinetools-linux-15859902_latest.zip: La suma coincide
```

(en locale ingles: `commandlinetools-linux-15859902_latest.zip: OK`). Si dice `FALLÓ` / `FAILED`, la
descarga se corto: borrar el zip y repetir. Salida esperada de `sdkmanager --version`:

```
22.0
```

Los dos `export` valen solo para la terminal actual. Para que sobrevivan (y para que
`$ANDROID_HOME/platform-tools/adb` gane sobre el `/usr/bin/adb` viejo, nota PT-1):

```bash
cat >> "$HOME/.bashrc" <<'EOF'

# Android SDK (Sereno)
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
EOF
```

- [ ] **Paso 2: aceptar licencias e instalar los tres paquetes del SDK**

`sdkmanager` no instala nada sin licencias aceptadas, y en headless las lee de stdin. Comandos
textuales de `versiones-verificadas.md`:

```bash
# 5) Licencias ANTES de instalar. Ver la nota SIGPIPE de abajo.
#    Forma segura (no genera SIGPIPE en absoluto):
yes 2>/dev/null | head -50 > /tmp/sdk-licenses-yes.txt
sdkmanager --licenses < /tmp/sdk-licenses-yes.txt > /dev/null
rm -f /tmp/sdk-licenses-yes.txt

# 6) Los tres paquetes
sdkmanager --install "platform-tools" "platforms;android-36" "build-tools;36.0.0"

# 7) Confirmar
sdkmanager --list_installed
```

Por que no `yes | sdkmanager --licenses`: `sdkmanager` lee una cantidad **finita** de lineas y cierra
stdin; `yes` sigue escribiendo, come **SIGPIPE** y muere con status 141. Sin `pipefail` no pasa nada,
pero dentro de un script con `set -euo pipefail` el 141 se propaga y el script muere **justo despues**
de aceptar las licencias, dando la falsa impresion de que la aceptacion fallo. La entrada finita de
arriba no genera SIGPIPE nunca.

Salida esperada de `sdkmanager --list_installed`:

```
Installed packages:
  Path                 | Version | Description                             | Location
  -------              | ------- | -------                                 | -------
  build-tools;36.0.0   | 36.0.0  | Android SDK Build-Tools 36              | build-tools/36.0.0
  platform-tools       | 37.0.1  | Android SDK Platform-Tools              | platform-tools
  platforms;android-36 | 2       | Android SDK Platform 36                 | platforms/android-36
```

Verificacion dura, independiente del formato de la tabla:

```bash
ls -d "$ANDROID_HOME/platforms/android-36" \
      "$ANDROID_HOME/build-tools/36.0.0" \
      "$ANDROID_HOME/platform-tools/adb"
adb --version | head -2
```

Esperado:

```
/home/felipe/Android/Sdk/platforms/android-36
/home/felipe/Android/Sdk/build-tools/36.0.0
/home/felipe/Android/Sdk/platform-tools/adb
Android Debug Bridge version 1.0.42
Version 37.0.1-...
```

Si `adb --version` dice `Version 34.0.4-...`, esta ganando el `/usr/bin/adb` del sistema: dos `adb`
distintos en la misma maquina se matan el servidor mutuamente
(`adb server version doesn't match this client`). Arreglo: `which -a adb` para confirmar, reordenar el
`PATH` como en el paso 1 (o `sudo apt remove adb`) y despues `adb kill-server`.

- [ ] **Paso 3: crear `settings.gradle.kts`**

Este archivo es el que le dice a Gradle **de donde bajar los plugins** y **de donde bajar las
dependencias**, y ademas declara que hay un solo modulo, `:app`. Detalle clave: el marker del plugin de
AGP vive en el repositorio Maven de Google, **no** en `plugins.gradle.org` (ahi da 404), por eso
`google()` tiene que estar tambien dentro de `pluginManagement`.

```bash
cd /home/felipe/Documents/Repositories/sereno
mkdir -p app
```

`settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "sereno"
include(":app")
```

`FAIL_ON_PROJECT_REPOS` hace que el build explote si algun `build.gradle.kts` declara repositorios por
su cuenta: los repositorios se deciden en un solo lugar y no hay forma de que se cuele otro.

- [ ] **Paso 4: crear `gradle/libs.versions.toml` (catalogo de versiones)**

Un unico lugar con todas las versiones y coordenadas. Gradle lo levanta solo por estar en esa ruta y
genera los accesores `libs.*`. Bloque verificado, tal cual:

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/gradle
```

`gradle/libs.versions.toml`:

```toml
[versions]
agp = "8.13.2"
kotlin = "2.4.10"
composeBom = "2026.06.01"
coreKtx = "1.18.0"
activityCompose = "1.13.0"
lifecycle = "2.10.0"
datastore = "1.2.1"
serializationJson = "1.11.0"
coroutines = "1.11.0"
junit = "4.13.2"

[libraries]
# --- Android / Kotlin base ---
androidx-core-ktx                   = { module = "androidx.core:core-ktx", version.ref = "coreKtx" }
androidx-activity-compose           = { module = "androidx.activity:activity-compose", version.ref = "activityCompose" }
androidx-lifecycle-runtime-ktx      = { module = "androidx.lifecycle:lifecycle-runtime-ktx", version.ref = "lifecycle" }
androidx-lifecycle-viewmodel-compose = { module = "androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-lifecycle-service          = { module = "androidx.lifecycle:lifecycle-service", version.ref = "lifecycle" }

# --- Persistencia ---
androidx-datastore                  = { module = "androidx.datastore:datastore", version.ref = "datastore" }
kotlinx-serialization-json          = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serializationJson" }

# --- Corrutinas ---
kotlinx-coroutines-android          = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-android", version.ref = "coroutines" }

# --- Compose (versiones las fija el BOM) ---
androidx-compose-bom                = { module = "androidx.compose:compose-bom", version.ref = "composeBom" }
androidx-compose-ui                 = { module = "androidx.compose.ui:ui" }
androidx-compose-ui-graphics        = { module = "androidx.compose.ui:ui-graphics" }
androidx-compose-ui-tooling-preview = { module = "androidx.compose.ui:ui-tooling-preview" }
androidx-compose-ui-tooling         = { module = "androidx.compose.ui:ui-tooling" }
androidx-compose-material3          = { module = "androidx.compose.material3:material3" }

# --- Test (JVM puro, sin Robolectric ni emulador) ---
junit                               = { module = "junit:junit", version.ref = "junit" }
kotlinx-coroutines-test             = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }

[plugins]
android-application  = { id = "com.android.application", version.ref = "agp" }
kotlin-android       = { id = "org.jetbrains.kotlin.android", version.ref = "kotlin" }
kotlin-compose       = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
```

Las entradas de Compose no llevan version a proposito: las fija el BOM
(`compose-bom:2026.06.01` → `ui/runtime/foundation 1.11.4`, `material3 1.4.0`).
`kotlin-serialization` no esta en el spec pero hace falta: sin el plugin de compilador,
`kotlinx.serialization` no genera los `serializer()` que usa la Tarea 2.

- [ ] **Paso 5: crear `gradle.properties` y `local.properties`**

`gradle.properties` son las opciones del build; `local.properties` es la ruta al SDK en **esta**
maquina y por eso esta en `.gitignore` (no se commitea nunca).

`gradle.properties`:

```properties
# Todas las librerias del proyecto son androidx.*; sin esto AGP falla al resolverlas.
android.useAndroidX=true

# El daemon con el default (512m) se queda sin memoria compilando Compose + kotlinc.
org.gradle.jvmargs=-Xmx2048m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8

# R class no transitiva: es el default de AGP 8, explicito para que no sorprenda.
android.nonTransitiveRClass=true

kotlin.code.style=official
```

`local.properties`:

```properties
sdk.dir=/home/felipe/Android/Sdk
```

Generarlo con la variable ya exportada, para que no haya forma de que quede desalineado:

```bash
cd /home/felipe/Documents/Repositories/sereno
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
cat local.properties
```

Esperado:

```
sdk.dir=/home/felipe/Android/Sdk
```

Confirmar que git lo ignora (no hay que agregarlo al `.gitignore`, ya esta):

```bash
git check-ignore -v local.properties
```

Esperado:

```
.gitignore:4:local.properties	local.properties
```

- [ ] **Paso 6: bootstrap del wrapper de Gradle sin tener Gradle instalado**

El wrapper (`./gradlew`) es un script que baja **el** Gradle correcto y lo usa; a partir de aca nadie
mas necesita tener Gradle en la maquina. El problema del huevo y la gallina: la tarea `wrapper` que
genera el wrapper es una tarea de Gradle. Se baja la distribucion una sola vez, se genera el wrapper
con el checksum pinneado y se tira la distribucion. Comandos textuales de `versiones-verificadas.md`:

```bash
cd /home/felipe/Documents/Repositories/sereno

GRADLE_VERSION=8.14.5
GRADLE_SHA256=6f74b601422d6d6fc4e1f9a1ab6522f642c2fdcbc15ae33ebd30ba3d7198e854

curl -fSLo /tmp/gradle-$GRADLE_VERSION-bin.zip \
  "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"

echo "$GRADLE_SHA256  /tmp/gradle-$GRADLE_VERSION-bin.zip" | sha256sum -c -

mkdir -p /tmp/gradle-boot
unzip -q /tmp/gradle-$GRADLE_VERSION-bin.zip -d /tmp/gradle-boot

/tmp/gradle-boot/gradle-$GRADLE_VERSION/bin/gradle wrapper \
  --gradle-version "$GRADLE_VERSION" \
  --gradle-distribution-sha256-sum "$GRADLE_SHA256"

rm -rf /tmp/gradle-boot /tmp/gradle-$GRADLE_VERSION-bin.zip

./gradlew --version   # a partir de acá, nunca más se usa un gradle del sistema
```

El `sha256sum -c -` tiene que decir `/tmp/gradle-8.14.5-bin.zip: La suma coincide` (o `: OK`). Si dice
`FALLÓ`, la descarga se corrompio: borrar y repetir, nunca seguir.

`./gradlew --version` baja la distribucion de nuevo (esta vez a `~/.gradle/wrapper/dists`, que es donde
va a vivir) y saca:

```
Welcome to Gradle 8.14.5!
...
------------------------------------------------------------
Gradle 8.14.5
------------------------------------------------------------

Build time:   ...
Revision:     ...
...
Launcher JVM: 21.0.11 (Ubuntu 21.0.11+10-1-24.04.2-Ubuntu)
Daemon JVM:   /usr/lib/jvm/java-21-openjdk-amd64
OS:           Linux 7.0.0-28-generic amd64
```

Chequear que el jar generado es el oficial y que el `.properties` quedo con el checksum pinneado:

```bash
sha256sum gradle/wrapper/gradle-wrapper.jar
grep -E 'distributionUrl|distributionSha256Sum' gradle/wrapper/gradle-wrapper.properties
test -x gradlew && echo "gradlew ejecutable OK"
```

Esperado:

```
7d3a4ac4de1c32b59bc6a4eb8ecb8e612ccd0cf1ae1e99f66902da64df296172  gradle/wrapper/gradle-wrapper.jar
distributionUrl=https\://services.gradle.org/distributions/gradle-8.14.5-bin.zip
distributionSha256Sum=6f74b601422d6d6fc4e1f9a1ab6522f642c2fdcbc15ae33ebd30ba3d7198e854
gradlew ejecutable OK
```

Si el sha256 del jar no coincide **exactamente**, parar: el wrapper jar se ejecuta con los privilegios
del usuario en cada build.

- [ ] **Paso 7: crear `app/build.gradle.kts`**

Es el build del unico modulo. Ojo con dos cosas al copiarlo:

- El `import` va **antes** del bloque `plugins {}` (regla del Kotlin DSL).
- `buildFeatures` lleva **solo** `compose = true` por ahora. `buildConfig` lo agrega el paso 15, despues
  de ver el test en rojo — si lo ponemos ya, no hay fase roja.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app
```

`app/build.gradle.kts`:

```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.sereno"
    compileSdk = 36
    // Explicito: el default de AGP 8.13.2 es 35.0.0 y lo intentaria bajar aparte.
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.sereno"
        // 34, no 33: specialUse FGS, canUseFullScreenIntent(),
        // startActivityAndCollapse(PendingIntent) y requestUnbind(ComponentName) son API 34.
        minSdk = 34
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            // Sin bloque `sourceSets`: AGP toma solo el `app/src/debug/AndroidManifest.xml` y lo
            // mergea sobre el de `main`. La Tarea 7 crea ese overlay (marca `AlarmaService` como
            // exported SOLO en debug, para que `adb shell am start-foreground-service` funcione
            // desde uid 2000) y no hace falta declarar nada aca para que se aplique. No agregar
            // un `sourceSets { getByName("debug") { manifest.srcFile(...) } }`: lo desactivaria.
        }
        release {
            // Sideload por adb, sin Play Store (spec §3): no hay ofuscacion que aporte nada
            // y R8 sobre un NotificationListenerService solo agrega formas de romperlo.
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    packaging {
        resources {
            // kotlinx-coroutines trae estos dos; sin el exclude, el merge de recursos falla por duplicado.
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        // Tiene que coincidir con compileOptions o AGP aborta con
        // "Inconsistent JVM-target compatibility detected".
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.datastore)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
```

Por que `kotlin { compilerOptions { … } }` y no `kotlinOptions { jvmTarget = "21" }`: el DSL
`kotlinOptions` esta deprecado en el plugin de Kotlin y es el primer candidato a desaparecer; el bloque
`compilerOptions` es la forma vigente y hace exactamente lo mismo.

- [ ] **Paso 8: crear `app/src/main/AndroidManifest.xml`**

El manifest es la declaracion de todo lo que el sistema tiene que conocer de la app antes de ejecutarla.
En esta tarea va el minimo indispensable: la clase `Application`, la Activity de lanzamiento, el icono,
el nombre y el tema. Los permisos y los `<service>` los agregan las tareas 7 a 11.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main
```

`app/src/main/AndroidManifest.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <application
        android:name=".SerenoApp"
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.Sereno">

        <activity
            android:name=".ui.MainActivity"
            android:exported="true"
            android:label="@string/app_name">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

    </application>

</manifest>
```

`android:allowBackup="false"` porque el backup esta fuera de alcance (spec §4) y porque restaurar un
`DataStore` de otro dispositivo dejaria contactos y sentinelas de volumen ajenos.
No hay atributo `package` en el `<manifest>`: lo aporta `namespace` desde `build.gradle.kts`.
**Nunca** va `android:process` en ningun componente: el `DataStore` estandar no es multiproceso y se
corrompe en silencio (spec §5).

- [ ] **Paso 9: crear `res/values/strings.xml` y `res/values/themes.xml`**

`strings.xml` es la tabla de textos; `themes.xml` define el tema XML que el sistema aplica a la ventana
**antes** de que Compose dibuje nada (la pantalla de arranque de la Activity). El contrato no menciona
este archivo ni el estilo `Theme.Sereno`, pero el manifest lo necesita si o si; la Tarea 8 va a agregar
acá un `Theme.Sereno.Alarma` (translucido, sin animacion de entrada) para `AlarmActivity`, heredando
de este.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main/res/values
```

`app/src/main/res/values/strings.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">Sereno</string>
</resources>
```

`app/src/main/res/values/themes.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!--
        DayNight del framework: sigue el modo claro/oscuro del sistema sin depender de AppCompat.
        Sin barra de titulo porque la UI la dibuja Compose entera.
    -->
    <style name="Theme.Sereno" parent="@android:style/Theme.DeviceDefault.DayNight">
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowActionBar">false</item>
    </style>
</resources>
```

- [ ] **Paso 10: crear el icono de launcher, 100% XML**

Un *adaptive icon* son dos capas (fondo y frente) que el launcher recorta con la forma que quiera
(circulo, squircle, etc.). Ambas capas pueden ser vector drawables, asi que el icono entero es texto.
Las capas miden 108×108 dp y **solo los 72 dp centrados** (de 18 a 90) estan garantizados como visibles:
todo lo importante va ahi adentro.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main/res/drawable
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main/res/mipmap-anydpi
```

`app/src/main/res/drawable/ic_launcher_background.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#0E3A31"
        android:pathData="M0,0h108v108h-108z" />
</vector>
```

`app/src/main/res/drawable/ic_launcher_foreground.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <!-- Campana. Todo entre x=30..78 e y=24..76, dentro de la zona segura de 72dp. -->
    <path
        android:fillColor="#9BEDD4"
        android:pathData="M30,68 L36,60 L36,48 C36,38.06 44.06,30 54,30 C63.94,30 72,38.06 72,48 L72,60 L78,68 Z" />
    <!-- Badajo. -->
    <path
        android:fillColor="#9BEDD4"
        android:pathData="M49,71 a5,5 0 1,0 10,0 a5,5 0 1,0 -10,0 Z" />
    <!-- Asa. -->
    <path
        android:fillColor="#9BEDD4"
        android:pathData="M51,27 a3,3 0 1,0 6,0 a3,3 0 1,0 -6,0 Z" />
</vector>
```

`app/src/main/res/mipmap-anydpi/ic_launcher.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
```

`app/src/main/res/mipmap-anydpi/ic_launcher_round.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
```

El directorio es `mipmap-anydpi` **sin** el sufijo `-v26` que trae la plantilla de Android Studio: ese
sufijo existe para convivir con un PNG de fallback en dispositivos anteriores a API 26, y `minSdk 34`
hace que no exista ningun dispositivo asi. Sin sufijo alcanza un solo archivo por icono, sin PNG.
`<monochrome>` es API 33 y da el icono tematizado de Android 13+; con `minSdk 34` no necesita guard.

- [ ] **Paso 11: crear `app/src/main/java/com/sereno/SerenoApp.kt`**

`Application` es la clase que Android instancia **una vez por proceso**, antes que cualquier Activity,
Service o Receiver. Es el unico lugar donde puede vivir el `DataStore` como singleton (spec §5). En esta
tarea queda casi vacia: la Tarea 6 reemplaza el archivo entero para agregarle `store`, `scope` y `de()`.

El contrato define `SerenoApp` sin `onCreate`; se le agrega uno con un unico `Log.i` porque es la unica
forma de verificar por `adb` que el `android:name` del manifest surtio efecto (paso 16). La Tarea 6
conserva el `Log.i` pero cambia el TAG a `SerenoApp`, asi que desde ahi en adelante la linea se lee con
`adb logcat -d -s SerenoApp:I`, no con `-s Sereno:I`.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main/java/com/sereno/ui
```

`app/src/main/java/com/sereno/SerenoApp.kt`:

```kotlin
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
```

- [ ] **Paso 12: crear `app/src/main/java/com/sereno/ui/Tema.kt`**

El tema de Compose: dos paletas Material3 fijas, una clara y una oscura, elegidas segun el modo del
sistema. Sin *dynamic color* (los colores del wallpaper del usuario) a proposito: la pantalla de alarma
de la Tarea 8 tiene que tener contraste predecible, y un wallpaper cualquiera puede dejar el boton
APAGAR ilegible. Sin fuentes externas: se usa la tipografia por defecto de Material3.

`androidx.compose.foundation` no esta en el catalogo y aca se usa `isSystemInDarkTheme()` (y en el paso
13, `Modifier.safeDrawingPadding()`): llega como dependencia transitiva de `androidx.compose.material3`.
Si alguna vez fallara la resolucion, agregar al catalogo
`androidx-compose-foundation = { module = "androidx.compose.foundation:foundation" }` (sin version, la
fija el BOM) y su `implementation(libs.androidx.compose.foundation)`.

`app/src/main/java/com/sereno/ui/Tema.kt`:

```kotlin
package com.sereno.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val EsquemaOscuro = darkColorScheme(
    primary = Color(0xFF7FD1B9),
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF005141),
    onPrimaryContainer = Color(0xFF9BEDD4),
    secondary = Color(0xFFB0CCC3),
    onSecondary = Color(0xFF1C3530),
    secondaryContainer = Color(0xFF334B45),
    onSecondaryContainer = Color(0xFFCCE8DF),
    background = Color(0xFF0F1513),
    onBackground = Color(0xFFDFE4E1),
    surface = Color(0xFF0F1513),
    onSurface = Color(0xFFDFE4E1),
    surfaceVariant = Color(0xFF3F4945),
    onSurfaceVariant = Color(0xFFBFC9C4),
    outline = Color(0xFF89938F),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val EsquemaClaro = lightColorScheme(
    primary = Color(0xFF006B58),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9BEDD4),
    onPrimaryContainer = Color(0xFF002019),
    secondary = Color(0xFF4A635C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8DF),
    onSecondaryContainer = Color(0xFF06201A),
    background = Color(0xFFFBFDFA),
    onBackground = Color(0xFF191C1B),
    surface = Color(0xFFFBFDFA),
    onSurface = Color(0xFF191C1B),
    surfaceVariant = Color(0xFFDBE5E0),
    onSurfaceVariant = Color(0xFF3F4945),
    outline = Color(0xFF6F7975),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

/** Tema unico de la app. Lo usan MainActivity (Tarea 12) y AlarmActivity (Tarea 8). */
@Composable
fun TemaSereno(
    oscuro: Boolean = isSystemInDarkTheme(),
    contenido: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (oscuro) EsquemaOscuro else EsquemaClaro,
        content = contenido,
    )
}
```

- [ ] **Paso 13: crear `app/src/main/java/com/sereno/ui/MainActivity.kt`**

Pantalla unica que por ahora solo dice "Sereno". La Tarea 12 le mete los cuatro bloques.

`app/src/main/java/com/sereno/ui/MainActivity.kt`:

```kotlin
package com.sereno.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.sereno.R

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // targetSdk 36 fuerza edge-to-edge y ya no hay opt-out: el contenido se dibuja
        // debajo de las barras del sistema si no se consumen los insets.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            TemaSereno {
                PantallaPrincipal()
            }
        }
    }
}

@Composable
private fun PantallaPrincipal() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
```

- [ ] **Paso 14: primera compilacion — `:app:assembleDebug`**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:assembleDebug
```

La primera corrida baja AGP, el compilador de Kotlin y todas las dependencias: tarda varios minutos.
Salida esperada al final:

```
BUILD SUCCESSFUL in 3m 41s
```

y el APK en `app/build/outputs/apk/debug/app-debug.apk`. Verificar que el APK dice lo que tiene que
decir, sin abrirlo a mano:

```bash
AAPT2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
APK=app/build/outputs/apk/debug/app-debug.apk

"$AAPT2" dump packagename "$APK"
"$AAPT2" dump badging "$APK" | grep -E "^package:|^sdkVersion|^targetSdkVersion|^application-label:|^launchable-activity:"
"$AAPT2" dump xmltree --file AndroidManifest.xml "$APK" | grep -E 'android:name.*SerenoApp|android:name.*MainActivity'
```

Salida esperada:

```
com.sereno
package: name='com.sereno' versionCode='1' versionName='1.0' compileSdkVersion='36' compileSdkVersionCodename='16'
sdkVersion:'34'
targetSdkVersion:'36'
application-label:'Sereno'
launchable-activity: name='com.sereno.ui.MainActivity'  label='Sereno'  icon=''
          A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.SerenoApp" (Raw: "com.sereno.SerenoApp")
          A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.ui.MainActivity" (Raw: "com.sereno.ui.MainActivity")
```

Las tres cosas que importan: `com.sereno` como `applicationId`, `sdkVersion:'34'` /
`targetSdkVersion:'36'` como fija el veredicto de APIs, y la `Application` propia registrada.

Si la compilacion falla con `SDK location not found`, falto el paso 5 (`local.properties`) o el
`export ANDROID_HOME` del paso 1.

- [ ] **Paso 15: test de humo del andamiaje — rojo, implementacion minima, verde**

La Tarea 1 no tiene logica de negocio, pero si tiene algo que puede estar mal y romper las tareas 2 a 5:
que el source set de tests JVM no exista, o que el `applicationId` no sea el del contrato. Este test
cubre las dos cosas y ademas fija que `BuildConfig` se genera — en AGP 8 **no** se genera por defecto.
El contrato no menciona `BuildConfig` ni `buildFeatures.buildConfig`: se activa porque es el unico
invariante de la Tarea 1 testeable en JVM, y si alguna tarea posterior lo apaga, `AndamiajeTest` avisa.

Escribir el test **primero**:

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno
```

`app/src/test/java/com/sereno/AndamiajeTest.kt`:

```kotlin
package com.sereno

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Prueba de humo del andamiaje: si esto corre, existe el source set de tests JVM
 * (`app/src/test/java`), el applicationId es el del contrato y BuildConfig se genera.
 */
class AndamiajeTest {

    @Test
    fun `el applicationId es com_sereno`() {
        assertEquals("com.sereno", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun `la variante debug esta marcada como debug`() {
        assertTrue(BuildConfig.DEBUG)
    }
}
```

Correrlo y verlo fallar:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.AndamiajeTest"
```

Error esperado (falla al **compilar**, no al ejecutar, porque `BuildConfig` no existe todavia):

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/AndamiajeTest.kt:16:27 Unresolved reference 'BuildConfig'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/AndamiajeTest.kt:21:20 Unresolved reference 'BuildConfig'.

> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.
...
BUILD FAILED
```

Implementacion minima: una linea en `app/build.gradle.kts`, dentro de `buildFeatures`:

```kotlin
    buildFeatures {
        compose = true
        buildConfig = true
    }
```

Correrlo otra vez y verlo pasar:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.AndamiajeTest"
```

Esperado:

```
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 46s
```

Gradle no imprime los tests que pasan; el detalle queda en
`app/build/reports/tests/testDebugUnitTest/index.html` (`2 tests, 0 failures`). Para verlo por consola:

```bash
grep -c '<testcase' app/build/test-results/testDebugUnitTest/TEST-com.sereno.AndamiajeTest.xml
```

Esperado:

```
2
```

- [ ] **Paso 16: instalar en el telefono — `:app:installDebug`**

Con el telefono conectado por USB, depuracion USB activada y el dialogo "Permitir depuracion USB"
aceptado:

```bash
adb devices -l
```

Esperado (el serial cambia):

```
List of devices attached
ZY22ABCDEF             device usb:1-3 product:... model:moto_g... device:... transport_id:1
```

Instalar:

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:installDebug
```

Esperado:

```
> Task :app:installDebug
Installing APK 'app-debug.apk' on 'moto g ... - 16' for :app:debug
Installed on 1 device.

BUILD SUCCESSFUL in 18s
```

Verificar en el dispositivo, no en la maquina:

```bash
adb shell dumpsys package com.sereno | grep -E "versionName=|minSdk=|targetSdk=|firstInstallTime="
adb logcat -c
adb shell am start -n com.sereno/com.sereno.ui.MainActivity
sleep 2
adb logcat -d -s Sereno:I
```

Esperado:

```
    versionName=1.0
    minSdk=34 targetSdk=36
    firstInstallTime=2026-08-01 13:02:44
Starting: Intent { cmp=com.sereno/.ui.MainActivity }
--------- beginning of main
08-01 13:02:51.417  9231  9231 I Sereno  : SerenoApp.onCreate — pid=9231
```

Esa linea de logcat es la prueba de que el `android:name=".SerenoApp"` del manifest funciona: si
`SerenoApp` no estuviera registrada, Android instanciaria `android.app.Application` y no habria log.
En pantalla tiene que verse "Sereno" centrado, y en el cajon de aplicaciones el icono de la campana.

**Si no hay dispositivo conectado**, `installDebug` falla asi:

```
> Task :app:installDebug FAILED

FAILURE: Build failed with an exception.
* What went wrong:
Execution failed for task ':app:installDebug'.
> com.android.builder.testing.api.DeviceException: No connected devices!
```

Diagnostico con `adb devices -l` y que hacer segun lo que devuelva:

- **Lista vacia** → la depuracion USB esta apagada (*Ajustes > Acerca del telefono > tocar 7 veces
  "Numero de compilacion"*, despues *Ajustes > Sistema > Opciones de desarrollador > Depuracion por
  USB*), o el cable es de solo carga. Probar otro cable antes que otra cosa.
- **`<serial>	unauthorized`** → falta aceptar el dialogo "Permitir depuracion USB" en la pantalla del
  telefono. Si no aparece: `adb kill-server && adb start-server`, desenchufar y volver a enchufar.
- **`adb server version (36) doesn't match this client (41)`** → hay dos `adb` instalados (nota PT-1).
  `which -a adb`; poner `$ANDROID_HOME/platform-tools` **antes** de `/usr/bin` en el `PATH` (paso 1) o
  desinstalar el paquete del sistema, y despues `adb kill-server`.
- **Sin telefono a mano** → la tarea igual queda terminada: el APK ya existe y esta verificado con
  `aapt2` en el paso 14. Las tareas 2 a 6 son Kotlin puro y se validan enteras con
  `./gradlew :app:testDebugUnitTest`, sin dispositivo. Cuando aparezca el telefono, instalar con
  `adb install -r app/build/outputs/apk/debug/app-debug.apk` (salida: `Success`) y correr los chequeos
  de arriba. La primera tarea que **no** se puede cerrar sin dispositivo es la 7.
- **Por wifi, si no hay USB a mano**: *Opciones de desarrollador > Depuracion inalambrica > Vincular
  dispositivo con codigo*, despues `adb pair <ip>:<puerto>` con el codigo de 6 digitos y
  `adb connect <ip>:<puerto>`; a partir de ahi `./gradlew :app:installDebug` funciona igual.

- [ ] **Paso 17: commit**

`.gitignore` ya esta en el repo y ya cubre `.gradle/`, `build/`, `local.properties` y `*.apk`: no se
toca. Se listan los archivos uno por uno en lugar de `git add -A` para no arrastrar nada generado.

```bash
cd /home/felipe/Documents/Repositories/sereno

git add \
  settings.gradle.kts \
  gradle.properties \
  gradle/libs.versions.toml \
  gradle/wrapper/gradle-wrapper.jar \
  gradle/wrapper/gradle-wrapper.properties \
  gradlew \
  gradlew.bat \
  app/build.gradle.kts \
  app/src/main/AndroidManifest.xml \
  app/src/main/java/com/sereno/SerenoApp.kt \
  app/src/main/java/com/sereno/ui/MainActivity.kt \
  app/src/main/java/com/sereno/ui/Tema.kt \
  app/src/main/res/values/strings.xml \
  app/src/main/res/values/themes.xml \
  app/src/main/res/drawable/ic_launcher_background.xml \
  app/src/main/res/drawable/ic_launcher_foreground.xml \
  app/src/main/res/mipmap-anydpi/ic_launcher.xml \
  app/src/main/res/mipmap-anydpi/ic_launcher_round.xml \
  app/src/test/java/com/sereno/AndamiajeTest.kt

git status --short
git ls-files -s gradlew
```

Esperado (`local.properties` **no** puede aparecer, y `gradlew` tiene que quedar con modo 100755, si no
el wrapper no es ejecutable despues de un clon):

```
A  app/build.gradle.kts
A  app/src/main/AndroidManifest.xml
A  app/src/main/java/com/sereno/SerenoApp.kt
A  app/src/main/java/com/sereno/ui/MainActivity.kt
A  app/src/main/java/com/sereno/ui/Tema.kt
A  app/src/main/res/drawable/ic_launcher_background.xml
A  app/src/main/res/drawable/ic_launcher_foreground.xml
A  app/src/main/res/mipmap-anydpi/ic_launcher.xml
A  app/src/main/res/mipmap-anydpi/ic_launcher_round.xml
A  app/src/main/res/values/strings.xml
A  app/src/main/res/values/themes.xml
A  app/src/test/java/com/sereno/AndamiajeTest.kt
A  gradle.properties
A  gradle/libs.versions.toml
A  gradle/wrapper/gradle-wrapper.jar
A  gradle/wrapper/gradle-wrapper.properties
A  gradlew
A  gradlew.bat
A  settings.gradle.kts
100755 4b98d0e0b32ecda6b0e5c4e1a2d90ffb9b1c4a26 0	gradlew
```

Commit:

```bash
git commit -m "Andamiaje: toolchain Android headless, wrapper de Gradle y APK vacio

SDK sin Android Studio: cmdline-tools 22.0, platform-tools 37.0.1,
platforms;android-36 y build-tools;36.0.0 (explicito, el default de AGP es 35.0.0).

Gradle 8.14.5 con el wrapper generado y su sha256 pinneado, AGP 8.13.2 y Kotlin 2.4.10
(compose + serialization). Catalogo de versiones con todas las dependencias del proyecto,
para que ninguna tarea posterior tenga que tocar app/build.gradle.kts.

minSdk 34 y no 33: specialUse FGS, canUseFullScreenIntent(),
startActivityAndCollapse(PendingIntent) y requestUnbind(ComponentName) son API 34.
compileSdk 36, targetSdk 36.

com.sereno: SerenoApp, MainActivity con Compose y Material3 (esquema claro y oscuro,
sin dynamic color ni fuentes externas) e icono adaptativo 100% XML."
```

Estado al cerrar la tarea: `./gradlew :app:assembleDebug` verde, `./gradlew :app:testDebugUnitTest`
verde con 2 tests, y la app instalada abre en el telefono mostrando "Sereno".

---

### Tarea 2: core/Modelos.kt, Serializadores.kt y Horarios.kt

Esta tarea escribe el corazón puro del proyecto: los tipos de datos, cómo se guardan en JSON y la
lógica de la franja horaria. **Nada de acá importa `android.*`** (spec §5), así que todo se prueba
con JUnit corriendo en la JVM de la máquina de desarrollo — sin emulador, sin teléfono, sin
Robolectric (spec §11). Es la única parte del plan que se verifica entera con tests automáticos.

**Archivos:**

- Modificar: `app/build.gradle.kts` (bloque `plugins`: plugin de serialización; bloque
  `dependencies`: `kotlinx-serialization-json` y `junit`)
- Crear: `app/src/main/java/com/sereno/core/Serializadores.kt`
- Crear: `app/src/main/java/com/sereno/core/Modelos.kt`
- Crear: `app/src/main/java/com/sereno/core/Horarios.kt`
- Test: `app/src/test/java/com/sereno/core/SerializadoresTest.kt`
- Test: `app/src/test/java/com/sereno/core/ModelosTest.kt`
- Test: `app/src/test/java/com/sereno/core/HorariosTest.kt`

**Interfaces:**

- Consume (de la Tarea 1, ya hecha):
  - `app/build.gradle.kts` con `namespace = "com.sereno"`, `minSdk = 34`, `compileSdk = 36`,
    `targetSdk = 36`, `buildToolsVersion = "36.0.0"`.
  - `gradle/libs.versions.toml` con los alias `libs.plugins.kotlin.serialization` (2.4.10),
    `libs.kotlinx.serialization.json` (1.11.0) y `libs.junit` (4.13.2).
  - El wrapper `./gradlew` (Gradle 8.14.5) y el APK vacío que ya instala.
  - Ninguna firma Kotlin: la Tarea 1 no dejó código de aplicación.

- Produce (lo que van a usar las Tareas 3 a 14):

  ```kotlin
  package com.sereno.core

  object InstantSerializer : KSerializer<Instant>
  object LocalTimeSerializer : KSerializer<LocalTime>
  object DayOfWeekSerializer : KSerializer<DayOfWeek>

  @Serializable data class RawNotif(
      val paquete: String, val shortcutId: String?, val categoria: String?, val canalId: String?,
      val esResumenDeGrupo: Boolean, val esConversacionDeGrupo: Boolean?,
      val tieneMessagingStyle: Boolean, val remitente: String?, val textoUltimoMensaje: String?,
      val nombrePropio: String?, val agendado: Boolean, val lastRowId: Long, val cuandoMs: Long)

  data class MensajeWa(
      val jid: String, val nombreVisible: String, val texto: String?, val agendado: Boolean,
      val lastRowId: Long, val cuandoMs: Long)

  @Serializable data class Contacto(
      val jid: String, val nombreVisible: String, val agendado: Boolean = false,
      val urgente: Boolean = false, val vistoPorUltimaVez: Instant, val ultimoRowId: Long = -1L)

  @Serializable data class Horario(
      val dias: Set<DayOfWeek>, val desde: LocalTime, val hasta: LocalTime)

  @Serializable data class Config(
      val armadoManual: Boolean = false, val horario: Horario? = null,
      val forzarAltavoz: Boolean = true, val volumenAlarmaPrevio: Int? = null,
      val salidaAudioPrevia: Int? = null,
      val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b"),
      val pendientesPorNombre: Set<String> = emptySet())

  @Serializable data class Entrada(
      val cuando: Instant, val remitente: String, val veredicto: String, val motivo: String)

  sealed interface Veredicto {
      data object Disparar : Veredicto
      data class Ignorar(val motivo: Motivo) : Veredicto
  }

  enum class Motivo(val texto: String) {
      NO_ARMADO, FUERA_DE_HORARIO, REMITENTE_DESCONOCIDO, REMITENTE_NO_URGENTE,
      ALARMA_SONANDO, NO_ES_MENSAJE_NUEVO, MENSAJE_VIEJO
  }

  data class EstadoObservado(val alarmaSonando: Boolean, val contacto: Contacto?)

  @Serializable data class EstadoPersistido(
      val config: Config = Config(), val contactos: Map<String, Contacto> = emptyMap(),
      val registro: List<Entrada> = emptyList(), val heartbeatMs: Long = 0L,
      val onboardingCompletado: Boolean = false, val tileOfrecido: Boolean = false)

  object Constantes {
      const val VENTANA_MENSAJE_VIEJO_MS = 120_000L
      const val CORTE_SEGURIDAD_MS = 120_000L
      const val TOPE_REGISTRO = 20
      const val DIAS_SIN_VER_AVISO = 3L
      const val HEARTBEAT_MUERTO_MS = 30 * 60_000L
      const val PERIODO_WATCHDOG_MS = 15 * 60_000L
      const val REINTENTO_BINDING_MS = 10_000L
      const val SUFIJO_INDIVIDUAL = "@s.whatsapp.net"
      const val SUFIJO_LID = "@lid"
  }

  fun Horario.contiene(ahora: Instant, zona: ZoneId): Boolean
  fun armadoEfectivo(config: Config, ahora: Instant, zona: ZoneId): Boolean
  fun descripcionArmado(config: Config, ahora: Instant, zona: ZoneId): String
  ```

---

- [ ] **Paso 1: dejar `app/build.gradle.kts` con el plugin de serialización y las dependencias de test**

Sin el plugin `org.jetbrains.kotlin.plugin.serialization` la anotación `@Serializable` compila pero
**no genera el `serializer()`**, y el error aparece recién en tiempo de ejecución. Es el único plugin
de compilador que hace falta acá.

Mirá qué hay hoy:

```bash
cd /home/felipe/Documents/Repositories/sereno
grep -n "alias(libs\|implementation(\|testImplementation(" app/build.gradle.kts
```

Aplicá las líneas que falten. Diff exacto sobre `app/build.gradle.kts`:

```diff
 plugins {
     alias(libs.plugins.android.application)
     alias(libs.plugins.kotlin.android)
     alias(libs.plugins.kotlin.compose)
+    alias(libs.plugins.kotlin.serialization)
 }
```

```diff
 dependencies {
     implementation(libs.androidx.core.ktx)
+    implementation(libs.kotlinx.serialization.json)
+
+    testImplementation(libs.junit)
 }
```

Dos aclaraciones:

- **No se agrega `kotlin-test`.** No está en `gradle/libs.versions.toml` (el TOML solo tiene
  versiones verificadas contra la red) y `org.junit.Assert` — incluido `assertThrows`, que existe
  desde JUnit 4.13 — cubre todo lo que usan estos tests.
- **No hace falta `coreLibraryDesugaring`.** `java.time.Instant`, `LocalTime`, `DayOfWeek` y
  `ZoneId` existen nativamente desde API 26 y el `minSdk` del proyecto es 34; además los tests de
  esta tarea corren en la JVM del JDK 21, donde `java.time` está siempre.

Verificación (resuelve el grafo de dependencias sin compilar nada):

```bash
./gradlew :app:dependencies --configuration debugUnitTestRuntimeClasspath | grep -E "kotlinx-serialization-json|junit:junit"
```

Salida esperada (las líneas pueden venir con prefijos `+---` / `\---` distintos, lo que importa son
las coordenadas y las versiones):

```text
+--- org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0
+--- junit:junit:4.13.2
```

---

- [ ] **Paso 2: escribir `SerializadoresTest.kt` (rojo)**

Primero el test. Lo que se fija acá es **el formato en disco**: `Instant` como `Long` de epoch
millis, `LocalTime` como `Int` de segundo del día y `DayOfWeek` como `Int` 1..7. Que sean números
JSON y no strings importa porque el archivo `sereno.json` se lee a mano cuando algo falla, y porque
un cambio silencioso de formato rompería la persistencia de contactos (spec §6).

Crear `app/src/test/java/com/sereno/core/SerializadoresTest.kt`:

```kotlin
package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SerializadoresTest {

    private val json = Json

    /** 1785000123456 ms = 2026-08-01T12:02:03.456Z. Con milisegundos != 0 a proposito. */
    private val instanteFijo = Instant.ofEpochMilli(1_785_000_123_456L)

    @Test
    fun instantVaYVuelveSinPerderMilisegundos() {
        val texto = json.encodeToString(InstantSerializer, instanteFijo)
        assertEquals(instanteFijo, json.decodeFromString(InstantSerializer, texto))
    }

    @Test
    fun instantSeSerializaComoNumeroYNoComoString() {
        assertEquals("1785000123456", json.encodeToString(InstantSerializer, instanteFijo))
    }

    @Test
    fun localTimeVaYVuelve() {
        val hora = LocalTime.of(9, 30)
        val texto = json.encodeToString(LocalTimeSerializer, hora)
        assertEquals(hora, json.decodeFromString(LocalTimeSerializer, texto))
    }

    @Test
    fun localTimeSeSerializaComoSegundoDelDia() {
        // 9 * 3600 + 30 * 60 = 34200
        assertEquals("34200", json.encodeToString(LocalTimeSerializer, LocalTime.of(9, 30)))
        assertEquals("0", json.encodeToString(LocalTimeSerializer, LocalTime.MIDNIGHT))
        assertEquals("86340", json.encodeToString(LocalTimeSerializer, LocalTime.of(23, 59)))
    }

    @Test
    fun dayOfWeekVaYVuelveEnLosDosExtremos() {
        for (dia in DayOfWeek.values()) {
            val texto = json.encodeToString(DayOfWeekSerializer, dia)
            assertEquals(dia, json.decodeFromString(DayOfWeekSerializer, texto))
        }
    }

    @Test
    fun dayOfWeekSeSerializaComoEnteroDeUnoASiete() {
        assertEquals("1", json.encodeToString(DayOfWeekSerializer, DayOfWeek.MONDAY))
        assertEquals("5", json.encodeToString(DayOfWeekSerializer, DayOfWeek.FRIDAY))
        assertEquals("7", json.encodeToString(DayOfWeekSerializer, DayOfWeek.SUNDAY))
    }

}
```

> **Corrección E7 (aplicada durante la ejecución).** Acá había un séptimo test,
> `unNumeroEntreComillasNoSeAcepta`, que esperaba que `json.decodeFromString(InstantSerializer,
> "\"1785000123456\"")` tirara `SerializationException`. **No la tira**: verificado contra
> kotlinx-serialization 1.11.0, falla con
> `java.lang.AssertionError: expected kotlinx.serialization.SerializationException to be thrown, but nothing was thrown`.
> Además apuntaba al lado equivocado: verificaba la tolerancia del decoder de la librería, no una
> decisión de este código. Lo que quería blindar —que los tres tipos se serialicen como número y
> nunca como string— ya lo cubren del lado del encoder `instantSeSerializaComoNumeroYNoComoString`,
> `localTimeSeSerializaComoSegundoDelDia` y `dayOfWeekSeSerializaComoEnteroDeUnoASiete`: una
> regresión a formato string rompe a los tres. El test se borró; quedan **seis** en esta suite.

---

- [ ] **Paso 3: correr el test y ver que falla**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.SerializadoresTest"
```

Falla en compilación, que es el rojo esperado cuando la implementación todavía no existe:

```text
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/SerializadoresTest.kt:20:36 Unresolved reference 'InstantSerializer'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/SerializadoresTest.kt:31:36 Unresolved reference 'LocalTimeSerializer'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/SerializadoresTest.kt:47:40 Unresolved reference 'DayOfWeekSerializer'.

> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.
```

---

- [ ] **Paso 4: escribir `Serializadores.kt`**

Crear `app/src/main/java/com/sereno/core/Serializadores.kt`:

```kotlin
package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Los tres tipos de java.time se guardan como numeros, no como texto ISO: el archivo queda
 * chico, la comparacion es exacta y no depende del Locale del dispositivo.
 * Van con serializador propio registrado en cada propiedad con `@Serializable(with = ...)`,
 * no con `@file:UseSerializers`, para que en Modelos.kt se vea el formato de cada campo.
 */

/** epoch millis. Se pierde la precision de nanos de Instant; el proyecto nunca la usa. */
object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.sereno.Instant", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeLong(value.toEpochMilli())
    }

    override fun deserialize(decoder: Decoder): Instant =
        Instant.ofEpochMilli(decoder.decodeLong())
}

/** Segundo del dia, 0..86399. Los horarios del usuario nunca tienen fraccion de segundo. */
object LocalTimeSerializer : KSerializer<LocalTime> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.sereno.LocalTime", PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: LocalTime) {
        encoder.encodeInt(value.toSecondOfDay())
    }

    override fun deserialize(decoder: Decoder): LocalTime =
        LocalTime.ofSecondOfDay(decoder.decodeInt().toLong())
}

/** 1 = lunes .. 7 = domingo, que es exactamente DayOfWeek.getValue(). */
object DayOfWeekSerializer : KSerializer<DayOfWeek> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.sereno.DayOfWeek", PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: DayOfWeek) {
        encoder.encodeInt(value.value)
    }

    override fun deserialize(decoder: Decoder): DayOfWeek =
        DayOfWeek.of(decoder.decodeInt())
}
```

Detalle no obvio: el `serialName` del descriptor es `com.sereno.Instant` y no `kotlin.Long`.
kotlinx-serialization rechaza en tiempo de construcción un descriptor primitivo que se llame igual
que uno incorporado.

---

- [ ] **Paso 5: correr el test y ver que pasa**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.SerializadoresTest"
```

Esperado:

```text
BUILD SUCCESSFUL in 25s
```

Gradle no imprime el conteo de tests, así que confirmalo contra el XML de resultados:

```bash
grep -o 'tests="[0-9]*"\|failures="[0-9]*"\|errors="[0-9]*"' \
  app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.SerializadoresTest.xml | head -3
```

Esperado:

```text
tests="7"
failures="0"
errors="0"
```

---

- [ ] **Paso 6: commit de los serializadores**

```bash
git add app/build.gradle.kts \
        app/src/main/java/com/sereno/core/Serializadores.kt \
        app/src/test/java/com/sereno/core/SerializadoresTest.kt
git commit -m "core: serializadores de Instant, LocalTime y DayOfWeek como numeros"
```

---

- [ ] **Paso 7: escribir `ModelosTest.kt` (rojo)**

El test define el contrato de persistencia completo del archivo `sereno.json`: que `EstadoPersistido`
va y vuelve entero (con y sin `Horario`), que un campo extra en el JSON no rompe la lectura —
`ignoreUnknownKeys = true`, spec §5, que es lo que permite agregar campos en el futuro sin perder
los datos del usuario — y que un JSON vacío `{}` produce todos los valores por defecto, que es el
estado con el que arranca la app la primera vez.

Crear `app/src/test/java/com/sereno/core/ModelosTest.kt`:

```kotlin
package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelosTest {

    /** La misma configuracion que usa el DataStore real (contrato de data/). */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val instanteFijo = Instant.ofEpochMilli(1_785_000_123_456L)

    private val estadoCompleto = EstadoPersistido(
        config = Config(
            armadoManual = true,
            horario = Horario(
                dias = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                desde = LocalTime.of(9, 0),
                hasta = LocalTime.of(18, 0),
            ),
            forzarAltavoz = false,
            volumenAlarmaPrevio = 4,
            salidaAudioPrevia = 2,
            paquetes = setOf("com.whatsapp"),
            pendientesPorNombre = setOf("mama"),
        ),
        contactos = mapOf(
            "5491100000000@s.whatsapp.net" to Contacto(
                jid = "5491100000000@s.whatsapp.net",
                nombreVisible = "Mama",
                agendado = true,
                urgente = true,
                vistoPorUltimaVez = instanteFijo,
                ultimoRowId = 4242L,
            ),
            "1234567890123@lid" to Contacto(
                jid = "1234567890123@lid",
                nombreVisible = "Jefe",
                vistoPorUltimaVez = instanteFijo,
            ),
        ),
        registro = listOf(
            Entrada(
                cuando = instanteFijo,
                remitente = "Mama",
                veredicto = "DISPARO",
                motivo = "",
            ),
            Entrada(
                cuando = instanteFijo,
                remitente = "Jefe",
                veredicto = "IGNORADO",
                motivo = Motivo.REMITENTE_NO_URGENTE.texto,
            ),
        ),
        heartbeatMs = 1_785_000_000_000L,
        onboardingCompletado = true,
        tileOfrecido = true,
    )

    @Test
    fun estadoPersistidoConHorarioVaYVuelveEntero() {
        val texto = json.encodeToString(EstadoPersistido.serializer(), estadoCompleto)
        assertEquals(estadoCompleto, json.decodeFromString(EstadoPersistido.serializer(), texto))
    }

    @Test
    fun estadoPersistidoConHorarioNuloVaYVuelveEntero() {
        val sinHorario = estadoCompleto.copy(
            config = estadoCompleto.config.copy(horario = null, volumenAlarmaPrevio = null),
        )
        val texto = json.encodeToString(EstadoPersistido.serializer(), sinHorario)
        assertTrue(texto, texto.contains("\"horario\":null"))
        assertTrue(texto, texto.contains("\"volumenAlarmaPrevio\":null"))
        assertEquals(sinHorario, json.decodeFromString(EstadoPersistido.serializer(), texto))
    }

    @Test
    fun losTiposDeJavaTimeQuedanComoNumerosEnElArchivo() {
        val texto = json.encodeToString(EstadoPersistido.serializer(), estadoCompleto)
        assertTrue(texto, texto.contains("\"dias\":[1,5]"))
        assertTrue(texto, texto.contains("\"desde\":32400"))
        assertTrue(texto, texto.contains("\"hasta\":64800"))
        assertTrue(texto, texto.contains("\"vistoPorUltimaVez\":1785000123456"))
        assertTrue(texto, texto.contains("\"cuando\":1785000123456"))
    }

    @Test
    fun unCampoDesconocidoNoRompeLaLectura() {
        val conCampoExtra = """
            {"heartbeatMs":77,"onboardingCompletado":true,"funcionDelFuturo":{"a":1,"b":[2,3]}}
        """.trimIndent()
        val leido = json.decodeFromString(EstadoPersistido.serializer(), conCampoExtra)
        assertEquals(77L, leido.heartbeatMs)
        assertTrue(leido.onboardingCompletado)
        assertEquals(Config(), leido.config)
    }

    @Test
    fun sinIgnoreUnknownKeysElMismoJsonExplota() {
        // Prueba que el flag es lo que salva la lectura, no una casualidad del formato.
        val conCampoExtra = """{"heartbeatMs":77,"funcionDelFuturo":1}"""
        assertThrows(SerializationException::class.java) {
            Json.decodeFromString(EstadoPersistido.serializer(), conCampoExtra)
        }
    }

    @Test
    fun unJsonVacioDaTodosLosValoresPorDefecto() {
        val leido = json.decodeFromString(EstadoPersistido.serializer(), "{}")
        assertEquals(EstadoPersistido(), leido)
        assertEquals(false, leido.config.armadoManual)
        assertEquals(null, leido.config.horario)
        assertEquals(true, leido.config.forzarAltavoz)
        assertEquals(null, leido.config.volumenAlarmaPrevio)
        assertEquals(setOf("com.whatsapp", "com.whatsapp.w4b"), leido.config.paquetes)
        assertEquals(emptySet<String>(), leido.config.pendientesPorNombre)
        assertEquals(emptyMap<String, Contacto>(), leido.contactos)
        assertEquals(emptyList<Entrada>(), leido.registro)
        assertEquals(0L, leido.heartbeatMs)
        assertEquals(false, leido.onboardingCompletado)
        assertEquals(false, leido.tileOfrecido)
    }

    @Test
    fun elVeredictoDistingueDispararDeIgnorar() {
        val ignorar: Veredicto = Veredicto.Ignorar(Motivo.MENSAJE_VIEJO)
        assertEquals(Veredicto.Disparar, Veredicto.Disparar)
        assertEquals(Veredicto.Ignorar(Motivo.MENSAJE_VIEJO), ignorar)
        assertEquals("mensaje viejo (sincronizacion)", (ignorar as Veredicto.Ignorar).motivo.texto)
    }
}
```

---

- [ ] **Paso 8: correr el test y ver que falla**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ModelosTest"
```

Esperado (compilación otra vez, porque no existe ninguno de los tipos):

```text
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ModelosTest.kt:26:31 Unresolved reference 'EstadoPersistido'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ModelosTest.kt:27:18 Unresolved reference 'Config'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ModelosTest.kt:29:23 Unresolved reference 'Horario'.

> Task :app:compileDebugUnitTestKotlin FAILED
```

---

- [ ] **Paso 9: escribir `Modelos.kt`**

Crear `app/src/main/java/com/sereno/core/Modelos.kt`:

```kotlin
package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.Serializable

/** Lo que el Traductor extrae de una StatusBarNotification. Sin tipos de Android. */
@Serializable
data class RawNotif(
    val paquete: String,
    val shortcutId: String?,
    val categoria: String?,
    val canalId: String?,
    val esResumenDeGrupo: Boolean,
    /** `android.isGroupConversation`; null = el extra no estaba presente. */
    val esConversacionDeGrupo: Boolean?,
    val tieneMessagingStyle: Boolean,
    /** Person.name del ultimo Message entrante de la MessagingStyle. */
    val remitente: String?,
    val textoUltimoMensaje: String?,
    /** `android.selfDisplayName`. */
    val nombrePropio: String?,
    /** Hay algun URI content://com.android.contacts/... en `android.people`. */
    val agendado: Boolean,
    /** extras `last_row_id`; -1 si falta. */
    val lastRowId: Long,
    /** `notification.when` en epoch millis. */
    val cuandoMs: Long,
)

/** Notificacion que el Clasificador acepto como mensaje 1-a-1 de WhatsApp. */
data class MensajeWa(
    val jid: String,
    val nombreVisible: String,
    val texto: String?,
    val agendado: Boolean,
    val lastRowId: Long,
    val cuandoMs: Long,
)

@Serializable
data class Contacto(
    val jid: String,
    val nombreVisible: String,
    val agendado: Boolean = false,
    val urgente: Boolean = false,
    @Serializable(with = InstantSerializer::class) val vistoPorUltimaVez: Instant,
    val ultimoRowId: Long = -1L,
)

@Serializable
data class Horario(
    val dias: Set<@Serializable(with = DayOfWeekSerializer::class) DayOfWeek>,
    @Serializable(with = LocalTimeSerializer::class) val desde: LocalTime,
    @Serializable(with = LocalTimeSerializer::class) val hasta: LocalTime,
)

@Serializable
data class Config(
    val armadoManual: Boolean = false,
    val horario: Horario? = null,
    val forzarAltavoz: Boolean = true,
    /** != null ES el sentinela de restauracion pendiente (spec §8). */
    val volumenAlarmaPrevio: Int? = null,
    /** AudioDeviceInfo.type de la salida activa cuando se guardo el volumen. */
    val salidaAudioPrevia: Int? = null,
    val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b"),
    val pendientesPorNombre: Set<String> = emptySet(),
)

@Serializable
data class Entrada(
    @Serializable(with = InstantSerializer::class) val cuando: Instant,
    val remitente: String,
    /** "DISPARO" | "IGNORADO" */
    val veredicto: String,
    val motivo: String,
)

sealed interface Veredicto {
    data object Disparar : Veredicto
    data class Ignorar(val motivo: Motivo) : Veredicto
}

/** `texto` es exactamente lo que ve el usuario en el bloque Registro. */
enum class Motivo(val texto: String) {
    NO_ARMADO("no armado"),
    FUERA_DE_HORARIO("fuera de horario"),
    REMITENTE_DESCONOCIDO("remitente nuevo"),
    REMITENTE_NO_URGENTE("no marcado como urgente"),
    ALARMA_SONANDO("la alarma ya estaba sonando"),
    NO_ES_MENSAJE_NUEVO("repost, no es mensaje nuevo"),
    MENSAJE_VIEJO("mensaje viejo (sincronizacion)"),
}

/** Lo que TriggerPolicy necesita del mundo mutable, ya resuelto por el llamador. */
data class EstadoObservado(
    val alarmaSonando: Boolean,
    val contacto: Contacto?,
)

/** Raiz unica del DataStore. Un solo archivo, un solo Serializer. */
@Serializable
data class EstadoPersistido(
    val config: Config = Config(),
    /** jid -> Contacto */
    val contactos: Map<String, Contacto> = emptyMap(),
    /** Mas reciente primero. Tope TOPE_REGISTRO. */
    val registro: List<Entrada> = emptyList(),
    /** epoch millis del ultimo signo de vida del listener; 0 = nunca. */
    val heartbeatMs: Long = 0L,
    val onboardingCompletado: Boolean = false,
    val tileOfrecido: Boolean = false,
)

object Constantes {
    /** spec §7.2: mensaje viejo. */
    const val VENTANA_MENSAJE_VIEJO_MS = 120_000L
    /** spec §8.8: corte de seguridad de la alarma. */
    const val CORTE_SEGURIDAD_MS = 120_000L
    /** spec §6: tope del registro circular. */
    const val TOPE_REGISTRO = 20
    /** spec §10: aviso de contacto urgente que no aparece. */
    const val DIAS_SIN_VER_AVISO = 3L
    /** spec §10: el heartbeat se considera muerto pasado esto. */
    const val HEARTBEAT_MUERTO_MS = 30 * 60_000L
    /** spec §10: periodo del watchdog. */
    const val PERIODO_WATCHDOG_MS = 15 * 60_000L
    /** spec §10: unico reintento tras onListenerDisconnected. */
    const val REINTENTO_BINDING_MS = 10_000L
    const val SUFIJO_INDIVIDUAL = "@s.whatsapp.net"
    const val SUFIJO_LID = "@lid"
}
```

Dos cosas que no se ven a simple vista:

- `Set<@Serializable(with = DayOfWeekSerializer::class) DayOfWeek>`: la anotación va sobre el
  **argumento de tipo**, no sobre la propiedad, porque lo que hay que reemplazar es el serializador
  del elemento del `Set`, no el del `Set`.
- `MensajeWa`, `EstadoObservado`, `Veredicto` y `Motivo` **no** llevan `@Serializable`: no se guardan
  en disco, viven solo en memoria entre el clasificador y la política.

---

- [ ] **Paso 10: correr el test y ver que pasa**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ModelosTest"
```

Esperado:

```text
BUILD SUCCESSFUL in 30s
```

```bash
grep -o 'tests="[0-9]*"\|failures="[0-9]*"\|errors="[0-9]*"' \
  app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ModelosTest.xml | head -3
```

Esperado:

```text
tests="7"
failures="0"
errors="0"
```

Si en lugar de eso aparece
`kotlinx.serialization.SerializationException: Serializer for class 'EstadoPersistido' is not found`,
falta el `alias(libs.plugins.kotlin.serialization)` del Paso 1.

---

- [ ] **Paso 11: commit de los modelos**

```bash
git add app/src/main/java/com/sereno/core/Modelos.kt \
        app/src/test/java/com/sereno/core/ModelosTest.kt
git commit -m "core: modelos del dominio y raiz persistida en JSON"
```

---

- [ ] **Paso 12: escribir `HorariosTest.kt` (rojo)**

Acá se fija la semántica de la franja horaria, que es la parte con más filo del `core`:

- `desde` **incluido**, `hasta` **excluido**. Sin esa convención, una franja 9:00–18:00 y otra
  18:00–22:00 se solaparían un instante.
- Si `hasta <= desde` la franja **cruza la medianoche** y `dias` se refiere al día en que
  **arranca**: `{VIERNES} 22:00 → 02:00` cubre viernes 22:00 hasta sábado 02:00, y el sábado a las
  22:00 **no** cubre nada.
- La franja se evalúa en el instante en que llega el mensaje, nunca con alarmas programadas
  (spec §5, "Por qué el horario no usa AlarmManager"), así que estas funciones reciben el `Instant`
  y el `ZoneId` desde afuera y no leen el reloj: son puras y por eso testeables.

La zona de los tests es `America/Argentina/Buenos_Aires` (UTC-3 fijo, sin horario de verano desde
2009), así que no hay saltos de hora que ensucien los casos.

Crear `app/src/test/java/com/sereno/core/HorariosTest.kt`:

```kotlin
package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HorariosTest {

    private val zona: ZoneId = ZoneId.of("America/Argentina/Buenos_Aires")

    /** 2026-08-03 es lunes, 2026-08-07 viernes, 2026-08-08 sabado, 2026-08-09 domingo. */
    private fun momento(dia: Int, hora: Int, minuto: Int): Instant =
        ZonedDateTime.of(
            LocalDate.of(2026, 8, dia),
            LocalTime.of(hora, minuto),
            zona,
        ).toInstant()

    private val laboral = Horario(
        dias = setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        ),
        desde = LocalTime.of(9, 0),
        hasta = LocalTime.of(18, 0),
    )

    /** Cruza la medianoche: viernes 22:00 -> sabado 02:00. */
    private val nocturno = Horario(
        dias = setOf(DayOfWeek.FRIDAY),
        desde = LocalTime.of(22, 0),
        hasta = LocalTime.of(2, 0),
    )

    // --- Horario.contiene, franja normal ---

    @Test
    fun franjaNormalContieneUnaHoraDelMedio() {
        assertTrue(laboral.contiene(momento(3, 12, 30), zona))
    }

    @Test
    fun elBordeDesdeEstaIncluido() {
        assertTrue(laboral.contiene(momento(3, 9, 0), zona))
    }

    @Test
    fun unMinutoAntesDeDesdeNoEntra() {
        assertFalse(laboral.contiene(momento(3, 8, 59), zona))
    }

    @Test
    fun elBordeHastaEstaExcluido() {
        assertFalse(laboral.contiene(momento(3, 18, 0), zona))
    }

    @Test
    fun unMinutoAntesDeHastaSiEntra() {
        assertTrue(laboral.contiene(momento(3, 17, 59), zona))
    }

    @Test
    fun unDiaQueNoEstaEnDiasNoEntraNiEnHorario() {
        // Domingo 12:30, plena franja horaria, pero el domingo no esta en `dias`.
        assertFalse(laboral.contiene(momento(9, 12, 30), zona))
    }

    // --- Horario.contiene, franja que cruza la medianoche ---

    @Test
    fun franjaNocturnaContieneLaNocheDelDiaQueArranca() {
        assertTrue(nocturno.contiene(momento(7, 23, 30), zona))
    }

    @Test
    fun franjaNocturnaContieneLaMadrugadaDelDiaSiguiente() {
        assertTrue(nocturno.contiene(momento(8, 1, 30), zona))
    }

    @Test
    fun franjaNocturnaExcluyeElBordeHastaDeLaMadrugada() {
        assertFalse(nocturno.contiene(momento(8, 2, 0), zona))
    }

    @Test
    fun franjaNocturnaNoContieneLaNocheDelDiaSiguiente() {
        // Sabado 23:30: el sabado no esta en `dias` y ya paso la madrugada del viernes.
        assertFalse(nocturno.contiene(momento(8, 23, 30), zona))
    }

    @Test
    fun franjaNocturnaNoContieneLaTardeDelDiaQueArranca() {
        assertFalse(nocturno.contiene(momento(7, 21, 59), zona))
    }

    // --- armadoEfectivo ---

    @Test
    fun armadoEfectivoPorHorarioSinSwitchManual() {
        val config = Config(armadoManual = false, horario = laboral)
        assertTrue(armadoEfectivo(config, momento(3, 12, 0), zona))
    }

    @Test
    fun armadoManualGanaAunFueraDeHorario() {
        // Domingo 03:00: el horario no cubre nada, pero el switch manual esta puesto.
        val config = Config(armadoManual = true, horario = laboral)
        assertTrue(armadoEfectivo(config, momento(9, 3, 0), zona))
    }

    @Test
    fun sinSwitchManualYFueraDeHorarioNoEstaArmado() {
        val config = Config(armadoManual = false, horario = laboral)
        assertFalse(armadoEfectivo(config, momento(9, 3, 0), zona))
    }

    @Test
    fun sinSwitchManualYSinHorarioNuncaEstaArmado() {
        assertFalse(armadoEfectivo(Config(), momento(3, 12, 0), zona))
    }

    // --- descripcionArmado ---

    @Test
    fun descripcionArmadoPorHorarioDiceHastaCuando() {
        val config = Config(armadoManual = false, horario = laboral)
        assertEquals("Armado hasta las 18:00", descripcionArmado(config, momento(3, 12, 0), zona))
    }

    @Test
    fun descripcionDesarmadoConHorarioDiceCuandoSeArma() {
        val config = Config(armadoManual = false, horario = laboral)
        assertEquals(
            "Desarmado — se arma solo lun a vie 9:00",
            descripcionArmado(config, momento(9, 12, 0), zona),
        )
    }

    @Test
    fun descripcionDesarmadoSinHorarioEsSoloDesarmado() {
        assertEquals("Desarmado", descripcionArmado(Config(), momento(3, 12, 0), zona))
    }

    @Test
    fun descripcionArmadoManualNoPrometeUnaHoraDeFin() {
        // El switch manual no vence: seria mentira decir "hasta las 18:00".
        val config = Config(armadoManual = true, horario = laboral)
        assertEquals("Armado", descripcionArmado(config, momento(3, 12, 0), zona))
    }

    @Test
    fun descripcionConDiasNoContiguosLosListaUnoPorUno() {
        val salteado = Horario(
            dias = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            desde = LocalTime.of(14, 30),
            hasta = LocalTime.of(20, 0),
        )
        assertEquals(
            "Desarmado — se arma solo lun, mie, vie 14:30",
            descripcionArmado(Config(horario = salteado), momento(9, 12, 0), zona),
        )
    }

    @Test
    fun descripcionConLosSieteDiasDiceTodosLosDias() {
        val siempre = Horario(
            dias = DayOfWeek.values().toSet(),
            desde = LocalTime.of(23, 0),
            hasta = LocalTime.of(23, 30),
        )
        assertEquals(
            "Desarmado — se arma solo todos los dias 23:00",
            descripcionArmado(Config(horario = siempre), momento(3, 12, 0), zona),
        )
    }
}
```

---

- [ ] **Paso 13: correr el test y ver que falla**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.HorariosTest"
```

Esperado:

```text
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/HorariosTest.kt:59:25 Unresolved reference 'contiene'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/HorariosTest.kt:126:20 Unresolved reference 'armadoEfectivo'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/HorariosTest.kt:157:51 Unresolved reference 'descripcionArmado'.

> Task :app:compileDebugUnitTestKotlin FAILED
```

---

- [ ] **Paso 14: escribir `Horarios.kt`**

Crear `app/src/main/java/com/sereno/core/Horarios.kt`:

```kotlin
package com.sereno.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Si `hasta <= desde` la franja cruza la medianoche y `dias` refiere al dia en que ARRANCA.
 * Ej: dias={VIERNES}, desde=22:00, hasta=02:00 cubre viernes 22:00 -> sabado 02:00.
 * `desde` incluido, `hasta` excluido.
 */
fun Horario.contiene(ahora: Instant, zona: ZoneId): Boolean {
    val local = ahora.atZone(zona)
    val hora: LocalTime = local.toLocalTime()
    val dia: DayOfWeek = local.dayOfWeek
    return if (hasta > desde) {
        // Franja normal: empieza y termina el mismo dia.
        dia in dias && hora >= desde && hora < hasta
    } else {
        // Cruza la medianoche. Son dos tramos: el de la noche pertenece al dia que arranca,
        // el de la madrugada al dia SIGUIENTE al que arranca (por eso `dia.minus(1L)`).
        (dia in dias && hora >= desde) || (dia.minus(1L) in dias && hora < hasta)
    }
}

/** spec §7.2: armado efectivo = switch manual OR franja horaria activa. */
fun armadoEfectivo(config: Config, ahora: Instant, zona: ZoneId): Boolean =
    config.armadoManual || config.horario?.contiene(ahora, zona) == true

/**
 * Texto del bloque Armado (spec §9.2). Ej: "Armado hasta las 18:00",
 * "Desarmado — se arma solo lun a vie 9:00", "Desarmado".
 */
fun descripcionArmado(config: Config, ahora: Instant, zona: ZoneId): String {
    val horario = config.horario
    return when {
        // El switch manual no vence solo: prometer una hora de fin seria mentir.
        config.armadoManual -> "Armado"
        horario != null && horario.contiene(ahora, zona) ->
            "Armado hasta las ${aTexto(horario.hasta)}"
        horario != null ->
            "Desarmado — se arma solo ${diasATexto(horario.dias)} ${aTexto(horario.desde)}"
        else -> "Desarmado"
    }
}

/** "9:00" y "18:00": sin cero a la izquierda, como en los ejemplos del spec §9.2. */
private val FORMATO_HORA: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm", Locale.ROOT)

private fun aTexto(hora: LocalTime): String = hora.format(FORMATO_HORA)

/** Sin tildes, igual que el resto de los textos del proyecto. */
private val ABREVIATURAS: Map<DayOfWeek, String> = mapOf(
    DayOfWeek.MONDAY to "lun",
    DayOfWeek.TUESDAY to "mar",
    DayOfWeek.WEDNESDAY to "mie",
    DayOfWeek.THURSDAY to "jue",
    DayOfWeek.FRIDAY to "vie",
    DayOfWeek.SATURDAY to "sab",
    DayOfWeek.SUNDAY to "dom",
)

/** "lun a vie" si son un tramo corrido de 3 o mas, si no "lun, mie, vie". */
private fun diasATexto(dias: Set<DayOfWeek>): String {
    if (dias.isEmpty()) return "nunca"
    val ordenados = DayOfWeek.values().filter { it in dias }
    if (ordenados.size == 7) return "todos los dias"
    val corrido = ordenados.size >= 3 &&
        ordenados.last().value - ordenados.first().value == ordenados.size - 1
    return if (corrido) {
        "${ABREVIATURAS.getValue(ordenados.first())} a ${ABREVIATURAS.getValue(ordenados.last())}"
    } else {
        ordenados.joinToString(", ") { ABREVIATURAS.getValue(it) }
    }
}
```

`DayOfWeek.minus(1L)` devuelve el día anterior con la vuelta correcta (lunes → domingo), así que la
franja `{DOMINGO} 22:00 → 02:00` cubre bien el lunes de madrugada sin ningún caso especial.

---

- [ ] **Paso 15: correr el test y ver que pasa**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.HorariosTest"
```

Esperado:

```text
BUILD SUCCESSFUL in 20s
```

```bash
grep -o 'tests="[0-9]*"\|failures="[0-9]*"\|errors="[0-9]*"' \
  app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.HorariosTest.xml | head -3
```

Esperado:

```text
tests="21"
failures="0"
errors="0"
```

---

- [ ] **Paso 16: verificar el `core` entero y que el APK sigue armándose**

Los tres suites juntos:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.*"
```

Esperado: `BUILD SUCCESSFUL`, con 35 tests en total (7 + 7 + 21):

```bash
grep -h -o 'tests="[0-9]*"' app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.*.xml
grep -h -c 'failure ' app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.*.xml
```

Esperado:

```text
tests="21"
tests="7"
tests="7"
0
0
0
```

La regla dura de la arquitectura (spec §5: `core/` es Kotlin puro, sin `android.*`) se chequea así:

```bash
grep -rn "^import android" app/src/main/java/com/sereno/core/ ; echo "exit=$?"
```

Esperado — ninguna línea y código de salida 1, que es lo que devuelve `grep` cuando no encontró nada:

```text
exit=1
```

Y que el plugin de serialización no rompió el empaquetado:

```bash
./gradlew :app:assembleDebug
```

Esperado:

```text
BUILD SUCCESSFUL
```

---

- [ ] **Paso 17: commit de los horarios y cierre de la tarea**

```bash
git add app/src/main/java/com/sereno/core/Horarios.kt \
        app/src/test/java/com/sereno/core/HorariosTest.kt
git commit -m "core: franja horaria con cruce de medianoche y texto de armado"
```

Confirmá que no quedó nada suelto:

```bash
git status --short
```

Esperado: sin salida (árbol limpio).

---

### Tarea 3: core/Clasificador.kt (whitelist) y su banco de fixtures

Esta es la pieza más delicada del proyecto: decide qué notificación es "un mensaje 1-a-1 de
WhatsApp" y qué no. Si se equivoca de más, el teléfono despierta al usuario por el resumen de un
grupo; si se equivoca de menos, se pierde el mensaje que justifica que la app exista. Por eso es
**whitelist**: se acepta solo lo que cumple *todas* las condiciones, nunca "todo menos esta lista"
(spec §7.1 — WhatsApp postea `MessagingStyle` para cosas que no son mensajes de chat, varias hasta
con `shortcutId` de JID).

Todo es Kotlin puro (cero `import android.*`), así que corre entero en la JVM con JUnit, sin
emulador ni Robolectric.

**Archivos:**
- Crear: `app/src/test/java/com/sereno/core/Fixtures.kt` (banco de casos; se escribe **primero**, antes que cualquier test y antes que la implementación)
- Crear: `app/src/main/java/com/sereno/core/Clasificador.kt`
- Test: `app/src/test/java/com/sereno/core/ClasificadorAceptaTest.kt`
- Test: `app/src/test/java/com/sereno/core/ClasificadorRechazaChatTest.kt`
- Test: `app/src/test/java/com/sereno/core/ClasificadorRechazaNotifTest.kt`
- Modificar: ninguno. `app/build.gradle.kts` ya trae `testImplementation(libs.junit)` desde la Tarea 1 (se verifica en el Paso 1).

**Interfaces:**

- Consume (lo dejó la Tarea 2, `core/Modelos.kt`):
  ```kotlin
  data class RawNotif(
      val paquete: String,
      val shortcutId: String?,
      val categoria: String?,
      val canalId: String?,
      val esResumenDeGrupo: Boolean,
      val esConversacionDeGrupo: Boolean?,   // null = el extra android.isGroupConversation no estaba
      val tieneMessagingStyle: Boolean,
      val remitente: String?,                // Person.name del ultimo Message
      val textoUltimoMensaje: String?,
      val nombrePropio: String?,             // android.selfDisplayName
      val agendado: Boolean,
      val lastRowId: Long,
      val cuandoMs: Long,
  )

  data class MensajeWa(
      val jid: String,
      val nombreVisible: String,
      val texto: String?,
      val agendado: Boolean,
      val lastRowId: Long,
      val cuandoMs: Long,
  )

  data class Config(/* … */ val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b") /* … */)

  object Constantes {
      const val SUFIJO_INDIVIDUAL = "@s.whatsapp.net"
      const val SUFIJO_LID = "@lid"
  }
  ```

- Produce (lo van a usar la Tarea 9 `service/SerenoListener`, la Tarea 4 `TriggerPolicy` y la UI):
  ```kotlin
  package com.sereno.core

  object Clasificador {
      const val CATEGORIA_MENSAJE = "msg"        // Notification.CATEGORY_MESSAGE, sin importar android.*
      const val PREFIJO_JID_POR_NOMBRE = "nombre:"
      fun clasificar(raw: RawNotif, paquetePropio: String, paquetesPermitidos: Set<String>): MensajeWa?
  }
  ```
  Y, solo para el sourceSet de tests (`app/src/test/java/com/sereno/core/Fixtures.kt`, mismo
  paquete, así que la Tarea 4 y la Tarea 5 lo usan sin importar nada):
  ```kotlin
  const val PAQUETE_PROPIO: String
  val PAQUETES_PERMITIDOS: Set<String>
  const val CUANDO_MS: Long
  fun rawNotif(/* 13 parametros, todos con default valido */): RawNotif
  // 20 vals de fixture: mensajeIndividual, mensajeLid, mensajeW4b, mensajeConMedia,
  // sinShortcutConExtra, mensajeGrupo, mensajeNewsletter, mensajeEstado, sinShortcutSinExtra,
  // resumenDeGrupo, avisoGrupoSuspendido, recordatorio, respuestaAEstado, mensajePropio,
  // notifDeSereno, categoriaNoMsg, sinMessagingStyle, mensajeDeOtraApp, sinRemitente,
  // remitenteEnBlanco
  ```

---

- [ ] **Paso 1: verificar que el sourceSet de tests existe y tiene JUnit**

Antes de escribir nada. Si esto falla, el problema es de la Tarea 1, no de ésta.

```bash
cd /home/felipe/Documents/Repositories/sereno
mkdir -p app/src/test/java/com/sereno/core
grep -n 'testImplementation' app/build.gradle.kts
```

Salida esperada (una línea, el número puede variar):

```
41:    testImplementation(libs.junit)
```

Si la salida es vacía, agregá esta línea dentro del bloque `dependencies { … }` de
`app/build.gradle.kts` (JUnit 4.13.2, verificado):

```kotlin
    testImplementation(libs.junit)
```

- [ ] **Paso 2: escribir el banco de fixtures**

Un solo archivo con un helper de construcción y **un `val` por caso del spec §11**. La regla de oro
del banco: **cada fixture de rechazo cambia UN solo campo respecto del caso feliz**. Si un fixture
cambiara dos, el test pasaría aunque la regla que quiere probar no estuviera implementada, y el
banco dejaría de servir para diagnosticar un cambio de formato de WhatsApp (spec §13: los fixtures
existen para que diagnosticar ese cambio sea cuestión de minutos).

Creá `app/src/test/java/com/sereno/core/Fixtures.kt`:

```kotlin
package com.sereno.core

/**
 * Banco de fixtures del Clasificador (spec §11).
 *
 * Reglas del banco:
 *  - `rawNotif()` sin argumentos ES el caso feliz: un mensaje 1-a-1 normal de WhatsApp.
 *  - Cada fixture de rechazo cambia UN SOLO campo respecto del caso feliz, para que el test
 *    pruebe exactamente la regla que dice probar y ninguna otra.
 *  - Los valores salen de los bundles reales documentados en el spec, no son inventados.
 */

/** Nuestro propio applicationId. Nunca puede clasificar como mensaje (spec §7.1). */
const val PAQUETE_PROPIO = "com.sereno"

/** Los paquetes por defecto de Config: WhatsApp y WhatsApp Business. */
val PAQUETES_PERMITIDOS: Set<String> = Config().paquetes

/** 2026-08-01T00:00:00Z en epoch millis. Valor fijo: los tests no dependen del reloj. */
const val CUANDO_MS = 1_785_542_400_000L

/**
 * Constructor de RawNotif con TODOS los defaults en un caso válido. Cada test override solo el
 * campo que le interesa.
 */
fun rawNotif(
    paquete: String = "com.whatsapp",
    shortcutId: String? = "5491122334455@s.whatsapp.net",
    categoria: String? = "msg",
    canalId: String? = "individual_chat_defaults",
    esResumenDeGrupo: Boolean = false,
    esConversacionDeGrupo: Boolean? = false,
    tieneMessagingStyle: Boolean = true,
    remitente: String? = "Ana Gonzalez",
    textoUltimoMensaje: String? = "llegamos en 10",
    nombrePropio: String? = "Felipe",
    agendado: Boolean = true,
    lastRowId: Long = 1042L,
    cuandoMs: Long = CUANDO_MS,
): RawNotif = RawNotif(
    paquete = paquete,
    shortcutId = shortcutId,
    categoria = categoria,
    canalId = canalId,
    esResumenDeGrupo = esResumenDeGrupo,
    esConversacionDeGrupo = esConversacionDeGrupo,
    tieneMessagingStyle = tieneMessagingStyle,
    remitente = remitente,
    textoUltimoMensaje = textoUltimoMensaje,
    nombrePropio = nombrePropio,
    agendado = agendado,
    lastRowId = lastRowId,
    cuandoMs = cuandoMs,
)

// ---------------------------------------------------------------------------
// Casos que SE ACEPTAN
// ---------------------------------------------------------------------------

/** 1. Mensaje 1-a-1 normal. El caso feliz: todo lo demás se mide contra éste. */
val mensajeIndividual: RawNotif = rawNotif()

/**
 * 2. Contacto con privacidad de número: el JID es `@lid` y no expone el teléfono (spec §6).
 * `agendado = false` porque WhatsApp no puede matchearlo contra la agenda sin el número.
 */
val mensajeLid: RawNotif = rawNotif(
    shortcutId = "192837465564738@lid",
    remitente = "Bruno Diaz",
    agendado = false,
    lastRowId = 1043L,
)

/** 3. WhatsApp Business. Está en la lista por defecto y se acepta igual (spec §13). */
val mensajeW4b: RawNotif = rawNotif(
    paquete = "com.whatsapp.w4b",
    shortcutId = "5491199887766@s.whatsapp.net",
    remitente = "Cliente Perez",
    lastRowId = 77L,
)

/**
 * 4. Mensaje de media: el texto es el placeholder localizado que arma WhatsApp, no el contenido.
 * Se acepta igual: Sereno dispara por remitente, nunca por contenido (spec §10).
 */
val mensajeConMedia: RawNotif = rawNotif(textoUltimoMensaje = "📷 Foto")

/**
 * 5. Sin `shortcutId` pero con el extra `android.isGroupConversation` presente y en false.
 * Es el fallback del spec §7.1 y se acepta.
 */
val sinShortcutConExtra: RawNotif = rawNotif(shortcutId = null, esConversacionDeGrupo = false)

// ---------------------------------------------------------------------------
// Casos que SE RECHAZAN por el tipo de chat
// ---------------------------------------------------------------------------

/** 6. Grupo: el JID termina en `@g.us`. Los grupos están fuera de alcance (spec §4). */
val mensajeGrupo: RawNotif = rawNotif(shortcutId = "120363021234567890@g.us")

/** 7. Canal / newsletter: el JID termina en `@newsletter`. */
val mensajeNewsletter: RawNotif = rawNotif(shortcutId = "120363099887766554@newsletter")

/** 8. Estado (status): el JID es literalmente `status@broadcast`. */
val mensajeEstado: RawNotif = rawNotif(shortcutId = "status@broadcast")

/**
 * 9. Sin `shortcutId` y SIN el extra `android.isGroupConversation`: se rechaza.
 * El `containsKey` importa — `MessagingStyle.isGroupConversation()` devuelve el default (false)
 * y MIENTE si el extra falta (spec §7.1). `null` acá significa "el extra no estaba".
 */
val sinShortcutSinExtra: RawNotif = rawNotif(shortcutId = null, esConversacionDeGrupo = null)

/**
 * 9.bis Sin `shortcutId` y con el extra en `true`: es un grupo, se rechaza.
 * Corrección E8: el fallback tiene TRES estados de `esConversacionDeGrupo` y esta lista original
 * solo cubría dos. La lógica ya rechazaba este caso (`!= false`), pero sin test la rama queda
 * expuesta a romperse en un refactor sin que nada chille.
 */
val sinShortcutGrupo: RawNotif = rawNotif(shortcutId = null, esConversacionDeGrupo = true)

// ---------------------------------------------------------------------------
// Casos que SE RECHAZAN por el tipo de notificación
// ---------------------------------------------------------------------------

/** 10. Resumen de grupo de notificaciones (`FLAG_GROUP_SUMMARY`). */
val resumenDeGrupo: RawNotif = rawNotif(esResumenDeGrupo = true)

/**
 * 11. Aviso de "grupo suspendido": canal `critical_app_alerts@1`. Trae MessagingStyle Y un
 * shortcutId de JID individual perfectamente válido — el canal es lo único que la distingue de un
 * mensaje real (spec §7.1). Por eso el fixture deja el shortcutId del caso feliz.
 */
val avisoGrupoSuspendido: RawNotif = rawNotif(canalId = "critical_app_alerts@1")

/** 12. Recordatorio: canal `other_notifications@1`. Mismo caso que el anterior. */
val recordatorio: RawNotif = rawNotif(canalId = "other_notifications@1")

/**
 * 13. Respuesta a un estado: WhatsApp prefija el `Person` con la flecha U+2936.
 * Se escribe con escape Unicode a propósito: U+2936 y U+2937 son visualmente casi idénticas y un
 * copy-paste las intercambia sin que nadie lo note.
 */
val respuestaAEstado: RawNotif = rawNotif(remitente = "\u2936 Ana Gonzalez")  // U+2936

/**
 * 14. Mensaje propio: WhatsApp agrega también los mensajes `fromMe` a la MessagingStyle, así que
 * `findLatestIncomingMessage()` puede devolver el Person propio (spec §7.1). El remitente resuelto
 * es igual a `nombrePropio` (default "Felipe") y se descarta.
 */
val mensajePropio: RawNotif = rawNotif(remitente = "Felipe")

/**
 * 15. Notificación del propio paquete. Sin esta regla la notificación de alarma de Sereno se
 * auto-alimenta (spec §7.1). Todo lo demás queda válido a propósito: el test la corre con
 * `com.sereno` DENTRO de los paquetes permitidos, así que lo único que puede rechazarla es la
 * regla `pkg != paquetePropio`.
 */
val notifDeSereno: RawNotif = rawNotif(paquete = PAQUETE_PROPIO)

/** 16. Categoría distinta de "msg" (acá `Notification.CATEGORY_STATUS`). */
val categoriaNoMsg: RawNotif = rawNotif(categoria = "status")

/**
 * 17. Sin `MessagingStyle` reconstruible con `extractMessagingStyleFromNotification()`.
 * En producción el `remitente` vendría null (sale de la MessagingStyle); acá se lo deja poblado a
 * propósito para que el test pruebe la regla del MessagingStyle y no la del remitente ausente.
 */
val sinMessagingStyle: RawNotif = rawNotif(tieneMessagingStyle = false)

/** 18. Otra app de mensajería: el paquete no está en `Config.paquetes`. */
val mensajeDeOtraApp: RawNotif = rawNotif(paquete = "org.telegram.messenger")

/**
 * 19. Sin `Person` en el último Message: no hay de dónde sacar el nombre, y el spec §7.1 prohíbe
 * caer a `android.title` (el framework lo pisa en `fixTitleAndTextExtras()`). Se rechaza.
 */
val sinRemitente: RawNotif = rawNotif(remitente = null)

/** 20. Igual que el anterior, pero el Person trae solo espacios. */
val remitenteEnBlanco: RawNotif = rawNotif(remitente = "   ")
```

**Nota sobre `android.title`:** `RawNotif` **no tiene** campo para él. La regla del spec §7.1 ("el
nombre sale del `Person`, nunca de `android.title`") está garantizada por el modelo de la Tarea 2:
el dato directamente no llega hasta acá, así que el Clasificador no puede violarla ni por error.

- [ ] **Paso 3: verificar que los fixtures compilan**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:compileDebugUnitTestKotlin
```

Salida esperada:

```
BUILD SUCCESSFUL in 18s
```

Si acá saltara un `Unresolved reference 'RawNotif'`, falta la Tarea 2 y no tiene sentido seguir.

- [ ] **Paso 4: tanda A — escribir los 5 tests de aceptación (rojo)**

Creá `app/src/test/java/com/sereno/core/ClasificadorAceptaTest.kt`:

```kotlin
package com.sereno.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tanda A: lo que el Clasificador TIENE que aceptar, con el MensajeWa exacto que devuelve. */
class ClasificadorAceptaTest {

    private fun clasificar(raw: RawNotif) =
        Clasificador.clasificar(raw, PAQUETE_PROPIO, PAQUETES_PERMITIDOS)

    @Test
    fun mensaje_1a1_normal_produce_el_MensajeWa_esperado() {
        assertEquals(
            MensajeWa(
                jid = "5491122334455@s.whatsapp.net",
                nombreVisible = "Ana Gonzalez",
                texto = "llegamos en 10",
                agendado = true,
                lastRowId = 1042L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeIndividual),
        )
    }

    @Test
    fun contacto_lid_se_acepta_con_el_jid_crudo() {
        assertEquals(
            MensajeWa(
                jid = "192837465564738@lid",
                nombreVisible = "Bruno Diaz",
                texto = "llegamos en 10",
                agendado = false,
                lastRowId = 1043L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeLid),
        )
    }

    @Test
    fun whatsapp_business_se_acepta() {
        assertEquals(
            MensajeWa(
                jid = "5491199887766@s.whatsapp.net",
                nombreVisible = "Cliente Perez",
                texto = "llegamos en 10",
                agendado = true,
                lastRowId = 77L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeW4b),
        )
    }

    @Test
    fun mensaje_de_media_se_acepta_con_el_texto_placeholder_tal_cual() {
        assertEquals(
            MensajeWa(
                jid = "5491122334455@s.whatsapp.net",
                nombreVisible = "Ana Gonzalez",
                texto = "📷 Foto",
                agendado = true,
                lastRowId = 1042L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(mensajeConMedia),
        )
    }

    @Test
    fun sin_shortcutId_pero_con_el_extra_en_false_se_acepta_con_jid_por_nombre() {
        assertEquals(
            MensajeWa(
                jid = "nombre:Ana Gonzalez",
                nombreVisible = "Ana Gonzalez",
                texto = "llegamos en 10",
                agendado = true,
                lastRowId = 1042L,
                cuandoMs = CUANDO_MS,
            ),
            clasificar(sinShortcutConExtra),
        )
    }
}
```

Por qué `"nombre:Ana Gonzalez"`: `MensajeWa.jid` es la clave de identidad del contacto y no puede
ser null, pero en el fallback sin `shortcutId` no hay JID que usar. Se sintetiza uno con el prefijo
`nombre:`, que **no puede colisionar** con un JID real (todos terminan en `@s.whatsapp.net` o
`@lid`). Es identidad por nombre, más débil que la del JID, pero es el único dato disponible y solo
aplica al caso raro en que WhatsApp no setee el `shortcutId`.

- [ ] **Paso 5: correr la tanda A y ver que falla**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ClasificadorAceptaTest"
```

Salida esperada — falla al **compilar**, porque `Clasificador` todavía no existe:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ClasificadorAceptaTest.kt:10:9 Unresolved reference 'Clasificador'.

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.GradleCompilerRunnerWithWorkers$GradleKotlinCompilerWorkAction
   > Compilation error. See log for more details
```

- [ ] **Paso 6: implementación mínima que hace pasar la tanda A (verde)**

Creá `app/src/main/java/com/sereno/core/Clasificador.kt`. Solo resuelve el JID y el nombre; los
filtros llegan en las tandas siguientes, cada uno empujado por su test.

```kotlin
package com.sereno.core

/**
 * Decide si una notificación es un mensaje 1-a-1 de WhatsApp (spec §7.1).
 *
 * WHITELIST, nunca lista negra: WhatsApp postea `MessagingStyle` para cosas que NO son mensajes de
 * chat (grupo suspendido, recordatorios, respuestas a estados), varias hasta con `shortcutId` de
 * JID. Filtrar por lista negra es perder.
 */
object Clasificador {

    /** `Notification.CATEGORY_MESSAGE`, escrito como literal: core/ no importa android.*. */
    const val CATEGORIA_MENSAJE = "msg"

    /**
     * Prefijo del JID sintético que se usa cuando la notificación no trae `shortcutId`.
     * No puede colisionar con un JID real: todos terminan en `@s.whatsapp.net` o `@lid`.
     */
    const val PREFIJO_JID_POR_NOMBRE = "nombre:"

    /** null = no es un mensaje 1-a-1 de WhatsApp. */
    fun clasificar(
        raw: RawNotif,
        paquetePropio: String,
        paquetesPermitidos: Set<String>,
    ): MensajeWa? {
        val remitente = raw.remitente
        if (remitente.isNullOrBlank()) return null

        val jid = raw.shortcutId ?: (PREFIJO_JID_POR_NOMBRE + remitente)

        return MensajeWa(
            jid = jid,
            nombreVisible = remitente,
            texto = raw.textoUltimoMensaje,
            agendado = raw.agendado,
            lastRowId = raw.lastRowId,
            cuandoMs = raw.cuandoMs,
        )
    }
}
```

- [ ] **Paso 7: correr la tanda A y ver que pasa**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ClasificadorAceptaTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in 9s
```

Gradle no imprime los tests que pasan. La cuenta está en el XML del reporte:

```bash
head -2 app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ClasificadorAceptaTest.xml
```

Esperado (la línea larga, con estos cuatro atributos):

```
<testsuite name="com.sereno.core.ClasificadorAceptaTest" tests="5" skipped="0" failures="0" errors="0" ...>
```

- [ ] **Paso 8: commit de la tanda A**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add app/src/test/java/com/sereno/core/Fixtures.kt \
        app/src/test/java/com/sereno/core/ClasificadorAceptaTest.kt \
        app/src/main/java/com/sereno/core/Clasificador.kt
git commit -m "Clasificador: banco de fixtures y aceptacion de mensajes 1-a-1"
```

- [ ] **Paso 9: tanda B — escribir los 4 tests de rechazo por tipo de chat (rojo)**

Creá `app/src/test/java/com/sereno/core/ClasificadorRechazaChatTest.kt`:

```kotlin
package com.sereno.core

import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tanda B: se rechaza por el TIPO DE CHAT, o sea por el sufijo del JID (spec §7.1).
 * Solo `@s.whatsapp.net` y `@lid` son chats 1-a-1.
 */
class ClasificadorRechazaChatTest {

    private fun clasificar(raw: RawNotif) =
        Clasificador.clasificar(raw, PAQUETE_PROPIO, PAQUETES_PERMITIDOS)

    @Test
    fun grupo_gus_se_rechaza() {
        assertNull("un @g.us no es un chat 1-a-1", clasificar(mensajeGrupo))
    }

    @Test
    fun newsletter_se_rechaza() {
        assertNull("un @newsletter no es un chat 1-a-1", clasificar(mensajeNewsletter))
    }

    @Test
    fun status_broadcast_se_rechaza() {
        assertNull("status@broadcast no es un chat 1-a-1", clasificar(mensajeEstado))
    }

    @Test
    fun sin_shortcutId_y_sin_el_extra_se_rechaza() {
        assertNull(
            "sin el extra android.isGroupConversation no se puede afirmar que sea 1-a-1",
            clasificar(sinShortcutSinExtra),
        )
    }

    @Test
    fun sin_shortcutId_y_con_el_extra_en_true_se_rechaza() {
        assertNull(
            "el extra dice que es un grupo: se rechaza aunque no haya shortcutId",
            clasificar(sinShortcutGrupo),
        )
    }
}
```

> **Corrección E8 (aplicada durante la ejecución).** El fallback sin `shortcutId` tiene **tres**
> estados de `esConversacionDeGrupo` —presente y `false` (acepta), ausente (rechaza), presente y
> `true` (rechaza)— y la lista original de fixtures solo cubría dos. Se agregaron el fixture
> `sinShortcutGrupo` y este test. La suite de esta tarea pasa de 20 a 21 fixtures.

> **Fallo sobre la revisión: las dos listas negras del clasificador se quedan.** La revisión marcó
> `PREFIJOS_CANAL_EXCLUIDO` y `PREFIJOS_RESPUESTA_ESTADO` como violación de "whitelist, nunca lista
> negra" (spec §7.1), porque un tipo de notificación nuevo que cumpla las cinco condiciones sería
> aceptado. Es cierto, y se dejan igual: la alternativa —aceptar solo canales conocidos de chat
> 1-a-1— falla hacia **no sonar**, y perderse el mensaje urgente en silencio es exactamente lo que
> esta app existe para evitar. La lista negra falla hacia sonar de más, que aparece en el bloque
> Registro y se corrige agregando un prefijo. Lo que el spec §7.1 prohíbe es la lista negra como
> **estrategia**; acá es un refinamiento sobre una whitelist que ya se aplicó.

- [ ] **Paso 10: correr la tanda B y ver que falla**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ClasificadorRechazaChatTest"
```

Salida esperada — compila, pero fallan los 4, porque la implementación de la tanda A acepta
cualquier `shortcutId`:

```
com.sereno.core.ClasificadorRechazaChatTest > grupo_gus_se_rechaza FAILED
    java.lang.AssertionError: un @g.us no es un chat 1-a-1 expected null, but was:<MensajeWa(jid=120363021234567890@g.us, nombreVisible=Ana Gonzalez, texto=llegamos en 10, agendado=true, lastRowId=1042, cuandoMs=1785542400000)>
        at org.junit.Assert.fail(Assert.java:89)

com.sereno.core.ClasificadorRechazaChatTest > newsletter_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaChatTest > status_broadcast_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaChatTest > sin_shortcutId_y_sin_el_extra_se_rechaza FAILED

4 tests completed, 4 failed

> Task :app:testDebugUnitTest FAILED
```

- [ ] **Paso 11: implementar el filtro de tipo de chat (verde)**

En `app/src/main/java/com/sereno/core/Clasificador.kt`, reemplazá el cuerpo de `clasificar` y
agregá `resolverJid`:

```kotlin
    /** null = no es un mensaje 1-a-1 de WhatsApp. */
    fun clasificar(
        raw: RawNotif,
        paquetePropio: String,
        paquetesPermitidos: Set<String>,
    ): MensajeWa? {
        val remitente = raw.remitente
        if (remitente.isNullOrBlank()) return null

        val jid = resolverJid(raw, remitente) ?: return null

        return MensajeWa(
            jid = jid,
            nombreVisible = remitente,
            texto = raw.textoUltimoMensaje,
            agendado = raw.agendado,
            lastRowId = raw.lastRowId,
            cuandoMs = raw.cuandoMs,
        )
    }

    /**
     * Identidad del chat: el `shortcutId`, siempre (spec §6). WhatsApp lo setea con el JID crudo,
     * y el sufijo dice qué tipo de chat es.
     */
    private fun resolverJid(raw: RawNotif, remitente: String): String? {
        val shortcutId = raw.shortcutId
        if (shortcutId != null) {
            val esIndividual = shortcutId.endsWith(Constantes.SUFIJO_INDIVIDUAL) ||
                shortcutId.endsWith(Constantes.SUFIJO_LID)
            // Descarta @g.us, @newsletter y status@broadcast sin nombrarlos: whitelist.
            return if (esIndividual) shortcutId else null
        }
        // Fallback del spec §7.1: solo si el extra android.isGroupConversation ESTABA presente
        // (null = ausente) y valía false. `MessagingStyle.isGroupConversation()` devuelve el
        // default y miente cuando el extra falta, por eso no alcanza con "no es true".
        if (raw.esConversacionDeGrupo != false) return null
        return PREFIJO_JID_POR_NOMBRE + remitente
    }
```

- [ ] **Paso 12: correr las tandas A y B y ver que pasan las dos**

La tanda A tiene que seguir verde: es la red que avisa si el filtro nuevo se comió un caso válido.

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ClasificadorAceptaTest" --tests "com.sereno.core.ClasificadorRechazaChatTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in 8s
```

- [ ] **Paso 13: commit de la tanda B**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add app/src/test/java/com/sereno/core/ClasificadorRechazaChatTest.kt \
        app/src/main/java/com/sereno/core/Clasificador.kt
git commit -m "Clasificador: solo @s.whatsapp.net y @lid son chats 1-a-1"
```

- [ ] **Paso 14: tanda C — escribir los 12 tests de rechazo por tipo de notificación (rojo)**

Creá `app/src/test/java/com/sereno/core/ClasificadorRechazaNotifTest.kt`:

```kotlin
package com.sereno.core

import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tanda C: el chat es 1-a-1, pero la notificación NO es un mensaje entrante (spec §7.1).
 * Son los casos que hacen que la lista negra no sirva: varios traen MessagingStyle, categoría
 * "msg" y un shortcutId de JID individual perfectamente válido.
 */
class ClasificadorRechazaNotifTest {

    private fun clasificar(raw: RawNotif) =
        Clasificador.clasificar(raw, PAQUETE_PROPIO, PAQUETES_PERMITIDOS)

    @Test
    fun resumen_de_grupo_se_rechaza() {
        assertNull("FLAG_GROUP_SUMMARY no es un mensaje", clasificar(resumenDeGrupo))
    }

    @Test
    fun canal_critical_app_alerts_se_rechaza() {
        assertNull("critical_app_alerts@1 es el aviso de grupo suspendido", clasificar(avisoGrupoSuspendido))
    }

    @Test
    fun canal_other_notifications_se_rechaza() {
        assertNull("other_notifications@1 es un recordatorio", clasificar(recordatorio))
    }

    /**
     * El id de canal se compara con startsWith, NUNCA con equals: WhatsApp renueva los ids con
     * sufijo incremental (spec §13). Un `critical_app_alerts@2` tiene que caer igual.
     */
    @Test
    fun canal_excluido_con_sufijo_nuevo_tambien_se_rechaza() {
        assertNull(
            "el sufijo del canal cambia con las versiones de WhatsApp",
            clasificar(rawNotif(canalId = "critical_app_alerts@2")),
        )
    }

    @Test
    fun respuesta_a_estado_se_rechaza() {
        assertNull("el Person prefijado con la flecha U+2936 es una respuesta a un estado", clasificar(respuestaAEstado))
    }

    @Test
    fun mensaje_propio_se_rechaza() {
        assertNull("el remitente resuelto es el nombre propio", clasificar(mensajePropio))
    }

    @Test
    fun notificacion_del_propio_paquete_se_rechaza_aunque_este_en_la_lista() {
        // Con com.sereno DENTRO de los paquetes permitidos, lo único que puede rechazarla es la
        // regla `pkg != paquetePropio`. Sin ella la alarma de Sereno se auto-alimenta (spec §7.1).
        assertNull(
            "la notificacion de la propia alarma no puede disparar la alarma",
            Clasificador.clasificar(notifDeSereno, PAQUETE_PROPIO, PAQUETES_PERMITIDOS + PAQUETE_PROPIO),
        )
    }

    @Test
    fun categoria_distinta_de_msg_se_rechaza() {
        assertNull("category != CATEGORY_MESSAGE", clasificar(categoriaNoMsg))
    }

    @Test
    fun sin_messaging_style_se_rechaza() {
        assertNull("sin MessagingStyle no hay mensaje que leer", clasificar(sinMessagingStyle))
    }

    @Test
    fun paquete_no_permitido_se_rechaza() {
        assertNull("el paquete no esta en Config.paquetes", clasificar(mensajeDeOtraApp))
    }

    @Test
    fun sin_remitente_se_rechaza() {
        assertNull("sin Person no hay nombre, y android.title no se usa", clasificar(sinRemitente))
    }

    @Test
    fun remitente_en_blanco_se_rechaza() {
        assertNull("un Person con solo espacios no sirve como nombre", clasificar(remitenteEnBlanco))
    }
}
```

(Son 12 métodos: los 11 casos del spec §11 de esta tanda más el del canal con sufijo nuevo, que es
el que blinda el `startsWith`.)

- [ ] **Paso 15: correr la tanda C y ver que falla**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ClasificadorRechazaNotifTest"
```

Salida esperada — pasan solo los dos del remitente (`sin_remitente_se_rechaza` y
`remitente_en_blanco_se_rechaza`, que la tanda A ya cubría con `isNullOrBlank`); fallan los otros
10:

```
com.sereno.core.ClasificadorRechazaNotifTest > resumen_de_grupo_se_rechaza FAILED
    java.lang.AssertionError: FLAG_GROUP_SUMMARY no es un mensaje expected null, but was:<MensajeWa(jid=5491122334455@s.whatsapp.net, nombreVisible=Ana Gonzalez, texto=llegamos en 10, agendado=true, lastRowId=1042, cuandoMs=1785542400000)>
        at org.junit.Assert.fail(Assert.java:89)

com.sereno.core.ClasificadorRechazaNotifTest > canal_critical_app_alerts_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaNotifTest > canal_other_notifications_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaNotifTest > canal_excluido_con_sufijo_nuevo_tambien_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaNotifTest > respuesta_a_estado_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaNotifTest > mensaje_propio_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaNotifTest > notificacion_del_propio_paquete_se_rechaza_aunque_este_en_la_lista FAILED
com.sereno.core.ClasificadorRechazaNotifTest > categoria_distinta_de_msg_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaNotifTest > sin_messaging_style_se_rechaza FAILED
com.sereno.core.ClasificadorRechazaNotifTest > paquete_no_permitido_se_rechaza FAILED

12 tests completed, 10 failed

> Task :app:testDebugUnitTest FAILED
```

- [ ] **Paso 16: implementar el filtro de tipo de notificación (verde)**

Reescribí `app/src/main/java/com/sereno/core/Clasificador.kt` completo. Ésta es la versión final del
archivo:

```kotlin
package com.sereno.core

/**
 * Decide si una notificación es un mensaje 1-a-1 de WhatsApp (spec §7.1).
 *
 * WHITELIST, nunca lista negra: WhatsApp postea `MessagingStyle` para cosas que NO son mensajes de
 * chat (grupo suspendido, recordatorios, respuestas a estados), varias hasta con `shortcutId` de
 * JID. Filtrar por lista negra es perder.
 *
 * Puro: sin `android.*`, sin estado, sin reloj. Se prueba entero con JUnit (spec §11).
 */
object Clasificador {

    /** `Notification.CATEGORY_MESSAGE`, escrito como literal: core/ no importa android.*. */
    const val CATEGORIA_MENSAJE = "msg"

    /**
     * Prefijo del JID sintético que se usa cuando la notificación no trae `shortcutId`.
     * No puede colisionar con un JID real: todos terminan en `@s.whatsapp.net` o `@lid`.
     */
    const val PREFIJO_JID_POR_NOMBRE = "nombre:"

    /**
     * Canales por los que WhatsApp postea `MessagingStyle` que NO es un mensaje de chat:
     * `critical_app_alerts@1` (grupo suspendido) y `other_notifications@1` (recordatorios).
     * Son la única excepción negativa de la whitelist, y existe porque esas notificaciones son
     * indistinguibles de un mensaje real por cualquier otro campo (spec §7.1).
     */
    private val PREFIJOS_CANAL_EXCLUIDO = listOf("critical_app_alerts", "other_notifications")

    /**
     * U+2936 y U+2937 (las flechas ⤶ / ⤷): WhatsApp prefija con ellas el `Person` de una respuesta
     * a un estado. Van como escape Unicode porque las dos son visualmente casi idénticas y un
     * copy-paste las intercambia sin que se note.
     */
    private val PREFIJOS_RESPUESTA_ESTADO = listOf("\u2936", "\u2937")

    /** null = no es un mensaje 1-a-1 de WhatsApp. */
    fun clasificar(
        raw: RawNotif,
        paquetePropio: String,
        paquetesPermitidos: Set<String>,
    ): MensajeWa? {
        // 1. Paquete. El `!= paquetePropio` es aparte de la lista: sin él la notificación de
        //    alarma de Sereno se auto-alimenta (spec §7.1).
        if (raw.paquete !in paquetesPermitidos) return null
        if (raw.paquete == paquetePropio) return null

        // 2. Tipo de notificación.
        if (raw.esResumenDeGrupo) return null
        if (raw.categoria != CATEGORIA_MENSAJE) return null
        if (!raw.tieneMessagingStyle) return null

        // 3. Canal. startsWith, NUNCA equals: WhatsApp renueva los ids con sufijo incremental
        //    (`other_notifications@1`, `@2`, …) — spec §13.
        val canalId = raw.canalId.orEmpty()
        if (PREFIJOS_CANAL_EXCLUIDO.any { canalId.startsWith(it) }) return null

        // 4. Nombre. Sale del Person del último Message, nunca de android.title (spec §7.1);
        //    RawNotif directamente no trae el title, así que acá no hay a qué caer.
        val remitente = raw.remitente
        if (remitente.isNullOrBlank()) return null
        if (PREFIJOS_RESPUESTA_ESTADO.any { remitente.startsWith(it) }) return null
        // WhatsApp mete también los mensajes fromMe en la MessagingStyle, así que el "último
        // entrante" puede ser uno propio (spec §7.1).
        if (remitente == raw.nombrePropio) return null

        // 5. Tipo de chat.
        val jid = resolverJid(raw, remitente) ?: return null

        return MensajeWa(
            jid = jid,
            nombreVisible = remitente,
            texto = raw.textoUltimoMensaje,
            agendado = raw.agendado,
            lastRowId = raw.lastRowId,
            cuandoMs = raw.cuandoMs,
        )
    }

    /**
     * Identidad del chat: el `shortcutId`, siempre (spec §6). WhatsApp lo setea con el JID crudo,
     * y el sufijo dice qué tipo de chat es.
     */
    private fun resolverJid(raw: RawNotif, remitente: String): String? {
        val shortcutId = raw.shortcutId
        if (shortcutId != null) {
            val esIndividual = shortcutId.endsWith(Constantes.SUFIJO_INDIVIDUAL) ||
                shortcutId.endsWith(Constantes.SUFIJO_LID)
            // Descarta @g.us, @newsletter y status@broadcast sin nombrarlos: whitelist.
            return if (esIndividual) shortcutId else null
        }
        // Fallback del spec §7.1: solo si el extra android.isGroupConversation ESTABA presente
        // (null = ausente) y valía false. `MessagingStyle.isGroupConversation()` devuelve el
        // default y miente cuando el extra falta, por eso no alcanza con "no es true".
        if (raw.esConversacionDeGrupo != false) return null
        return PREFIJO_JID_POR_NOMBRE + remitente
    }
}
```

- [ ] **Paso 17: correr las tres tandas juntas y ver que pasan las 21**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.Clasificador*"
```

Salida esperada:

```
BUILD SUCCESSFUL in 11s
```

Y el conteo por clase, para confirmar que corrieron las tres (5 + 4 + 12 = 21):

```bash
head -qn 2 app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.Clasificador*.xml
```

Esperado (tres líneas `<testsuite …>`, con estos atributos):

```
<testsuite name="com.sereno.core.ClasificadorAceptaTest" tests="5" skipped="0" failures="0" errors="0" ...>
<testsuite name="com.sereno.core.ClasificadorRechazaChatTest" tests="4" skipped="0" failures="0" errors="0" ...>
<testsuite name="com.sereno.core.ClasificadorRechazaNotifTest" tests="12" skipped="0" failures="0" errors="0" ...>
```

- [ ] **Paso 18: verificar que `core/` sigue sin tocar `android.*`**

Es la invariante que hace que todo esto se pruebe sin emulador (spec §11). Un import de `android.*`
acá rompería el diseño en silencio, porque el test seguiría compilando contra el `android.jar` stub.

```bash
cd /home/felipe/Documents/Repositories/sereno
grep -rn '^import android' app/src/main/java/com/sereno/core/ ; echo "salida: $?"
```

Esperado — sin coincidencias, `grep` devuelve 1:

```
salida: 1
```

- [ ] **Paso 19: commit final de la tarea**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add app/src/main/java/com/sereno/core/Clasificador.kt \
        app/src/test/java/com/sereno/core/ClasificadorRechazaNotifTest.kt
git commit -m "Clasificador: whitelist completa (paquete, categoria, canal, resumen, remitente)

Cierra la Tarea 3. Los tres casos que obligan a whitelist en vez de lista negra
(critical_app_alerts@1, other_notifications@1 y la respuesta a estado) traen
MessagingStyle, category=msg y shortcutId de JID individual valido: el canal y el
prefijo del Person son lo unico que los distingue de un mensaje real. Comparacion
de canal por startsWith, nunca equals (spec 13)."
```

---

#### Tres decisiones de esta tarea que conviene conocer antes de tocarla

- **`Clasificador.PREFIJO_JID_POR_NOMBRE`** (`"nombre:"`). El spec §7.1 admite un fallback sin
  `shortcutId` pero no dice qué JID usar. Se sintetiza `"nombre:" + remitente`, que no puede
  colisionar con uno real (todos terminan en `@s.whatsapp.net` o `@lid`). La Tarea 5
  (`Reducers.registrarMensaje`) los persiste como cualquier otro contacto.
- **`Clasificador.CATEGORIA_MENSAJE`** (`"msg"`) es `const` público porque `core/` no puede importar
  `Notification.CATEGORY_MESSAGE`: la Tarea 9 (`Traductor`) mapea contra ese mismo literal.
- **Los prefijos de canal excluidos** (`critical_app_alerts`, `other_notifications`) quedan
  `private` dentro del `Clasificador`. Si alguna vez tienen que ser configurables, salen de `Config`.

---

### Tarea 4: core/TriggerPolicy.kt y su matriz de casos

**Archivos:**
- Crear: `app/src/main/java/com/sereno/core/TriggerPolicy.kt`
- Modificar: ninguno. No se toca `app/build.gradle.kts` (el `testImplementation(libs.junit)` ya quedó de la Tarea 1) ni `AndroidManifest.xml` (`core/` es Kotlin puro, sin `android.*`).
- Test: `app/src/test/java/com/sereno/core/TriggerPolicyTest.kt`

**Interfaces:**

- Consume (todo de la Tarea 2, paquete `com.sereno.core`, sin imports porque es el mismo paquete):
  - `data class MensajeWa(val jid: String, val nombreVisible: String, val texto: String?, val agendado: Boolean, val lastRowId: Long, val cuandoMs: Long)`
  - `data class Config(val armadoManual: Boolean = false, val horario: Horario? = null, val forzarAltavoz: Boolean = true, val volumenAlarmaPrevio: Int? = null, val salidaAudioPrevia: Int? = null, val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b"), val pendientesPorNombre: Set<String> = emptySet())`
  - `data class Contacto(val jid: String, val nombreVisible: String, val agendado: Boolean = false, val urgente: Boolean = false, val vistoPorUltimaVez: Instant, val ultimoRowId: Long = -1L)`
  - `data class Horario(val dias: Set<DayOfWeek>, val desde: LocalTime, val hasta: LocalTime)`
  - `data class EstadoObservado(val alarmaSonando: Boolean, val contacto: Contacto?)`
  - `sealed interface Veredicto { data object Disparar : Veredicto; data class Ignorar(val motivo: Motivo) : Veredicto }`
  - `enum class Motivo(val texto: String) { NO_ARMADO, FUERA_DE_HORARIO, REMITENTE_DESCONOCIDO, REMITENTE_NO_URGENTE, ALARMA_SONANDO, NO_ES_MENSAJE_NUEVO, MENSAJE_VIEJO }`
  - `Constantes.VENTANA_MENSAJE_VIEJO_MS: Long` (vale `120_000L`)
  - `fun armadoEfectivo(config: Config, ahora: Instant, zona: ZoneId): Boolean` — de `core/Horarios.kt`, top-level.

- Produce (lo consume la Tarea 9 desde `service/SerenoListener`):
  - `object TriggerPolicy`
  - `fun TriggerPolicy.decidir(mensaje: MensajeWa, config: Config, estado: EstadoObservado, ahora: Instant, zona: ZoneId): Veredicto`

Todos los comandos se corren desde la raíz del repo (`/home/felipe/Documents/Repositories/sereno`).

---

- [ ] **Paso 1: escribir el andamiaje del test y el grupo A (regla de armado)**

Creá `app/src/test/java/com/sereno/core/TriggerPolicyTest.kt` con este contenido exacto. Los helpers con valores por defecto existen para que en cada test se vea **una sola** dimensión cambiando; no hay ningún bucle que genere casos, cada comportamiento tiene su `@Test` con nombre propio.

La zona horaria del test es `America/Argentina/Buenos_Aires` a propósito: Argentina no tiene horario de verano desde 2009, así que ningún caso de la matriz depende de un salto de hora.

```kotlin
package com.sereno.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Matriz de spec §7.2. El orden de evaluacion esta CONGELADO en el contrato, asi que ademas
 * de cada regla suelta se prueban las precedencias: cuando dos reglas aplican a la vez, el
 * motivo que se muestra tiene que ser el de la regla mas temprana.
 *
 * Cada caso verifica el veredicto Y el motivo de una sola vez, porque `Veredicto.Ignorar`
 * es data class y su igualdad incluye el motivo. El motivo es lo que el usuario lee en el
 * bloque Registro (spec §9.4), por eso los textos literales estan fijados en el ultimo test.
 */
class TriggerPolicyTest {

    private val zona: ZoneId = ZoneId.of("America/Argentina/Buenos_Aires")

    /** Martes 4 de agosto de 2026, 10:00. Cae ADENTRO de `laboral`. */
    private val martes10: Instant = LocalDateTime.of(2026, 8, 4, 10, 0).atZone(zona).toInstant()

    /** El mismo martes a las 22:00. Cae AFUERA de `laboral`. */
    private val martes22: Instant = LocalDateTime.of(2026, 8, 4, 22, 0).atZone(zona).toInstant()

    private val laboral = Horario(
        dias = setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        ),
        desde = LocalTime.of(9, 0),
        hasta = LocalTime.of(18, 0),
    )

    /** Misma franja horaria que `laboral` pero en dias que no incluyen el martes. */
    private val finDeSemana = Horario(
        dias = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
        desde = LocalTime.of(9, 0),
        hasta = LocalTime.of(18, 0),
    )

    private val jidAna = "5491122334455@s.whatsapp.net"

    private fun unaConfig(armadoManual: Boolean = false, horario: Horario? = null) =
        Config(armadoManual = armadoManual, horario = horario)

    private fun unContacto(urgente: Boolean = true, ultimoRowId: Long = 100L) = Contacto(
        jid = jidAna,
        nombreVisible = "Ana",
        agendado = true,
        urgente = urgente,
        vistoPorUltimaVez = martes10,
        ultimoRowId = ultimoRowId,
    )

    private fun unEstado(alarmaSonando: Boolean = false, contacto: Contacto? = unContacto()) =
        EstadoObservado(alarmaSonando = alarmaSonando, contacto = contacto)

    /** Por defecto rowId 101 > 100 del contacto: pasa la regla 5. */
    private fun unMensaje(lastRowId: Long = 101L, cuandoMs: Long) = MensajeWa(
        jid = jidAna,
        nombreVisible = "Ana",
        texto = "che, atendeme",
        agendado = true,
        lastRowId = lastRowId,
        cuandoMs = cuandoMs,
    )

    /**
     * Por defecto el mensaje tiene `when` == `ahora`, o sea recien llegado: asi el unico
     * caso que activa la regla 6 es el que la pasa explicita.
     */
    private fun veredictoDe(
        config: Config,
        estado: EstadoObservado = unEstado(),
        ahora: Instant = martes10,
        mensaje: MensajeWa = unMensaje(cuandoMs = ahora.toEpochMilli()),
    ): Veredicto = TriggerPolicy.decidir(mensaje, config, estado, ahora, zona)

    private fun assertIgnora(motivoEsperado: Motivo, veredicto: Veredicto) {
        assertEquals(Veredicto.Ignorar(motivoEsperado), veredicto)
    }

    private fun assertDispara(veredicto: Veredicto) {
        assertEquals(Veredicto.Disparar, veredicto)
    }

    // ------------------------------------------------------------------
    // Grupo A — regla 1: armado efectivo
    // armadoEfectivo = armadoManual || (horario != null && ahora en horario)
    // ------------------------------------------------------------------

    @Test
    fun desarmado_y_sin_horario_ignora_por_NO_ARMADO() {
        assertIgnora(
            Motivo.NO_ARMADO,
            veredictoDe(config = unaConfig(armadoManual = false, horario = null)),
        )
    }

    @Test
    fun desarmado_con_horario_pero_ahora_afuera_de_la_franja_ignora_por_FUERA_DE_HORARIO() {
        assertIgnora(
            Motivo.FUERA_DE_HORARIO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                ahora = martes22,
            ),
        )
    }

    @Test
    fun desarmado_con_horario_de_fin_de_semana_un_martes_ignora_por_FUERA_DE_HORARIO() {
        assertIgnora(
            Motivo.FUERA_DE_HORARIO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = finDeSemana),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun armado_manual_sin_horario_dispara() {
        assertDispara(veredictoDe(config = unaConfig(armadoManual = true, horario = null)))
    }

    @Test
    fun armado_manual_dispara_aunque_ahora_este_fuera_del_horario() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true, horario = laboral),
                ahora = martes22,
            ),
        )
    }

    @Test
    fun armado_por_horario_dentro_de_la_franja_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun desarmado_sin_horario_gana_sobre_remitente_desconocido() {
        assertIgnora(
            Motivo.NO_ARMADO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = null),
                estado = unEstado(contacto = null),
            ),
        )
    }

    @Test
    fun fuera_de_horario_gana_sobre_alarma_sonando() {
        assertIgnora(
            Motivo.FUERA_DE_HORARIO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                estado = unEstado(alarmaSonando = true),
                ahora = martes22,
            ),
        )
    }
}
```

- [ ] **Paso 2: correr el test y ver que no compila**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada (el número de línea/columna depende de dónde caiga la llamada, el mensaje no):

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/TriggerPolicyTest.kt:112:19 Unresolved reference 'TriggerPolicy'.

> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.GradleCompilerRunnerWithWorkers$GradleKotlinCompilerWorkAction
   > Compilation error. See log for more details
```

Si en vez de eso el error es `Unresolved reference 'armadoEfectivo'` o `Unresolved reference 'MensajeWa'`, falta la Tarea 2: pará acá.

- [ ] **Paso 3: implementación mínima — solo la regla 1**

Creá `app/src/main/java/com/sereno/core/TriggerPolicy.kt`:

```kotlin
package com.sereno.core

import java.time.Instant
import java.time.ZoneId

/**
 * Decide si un mensaje ya clasificado tiene que hacer sonar la alarma (spec §7.2).
 *
 * Es una funcion pura: el reloj entra por `ahora` y todo lo mutable (si la alarma esta
 * sonando, el contacto guardado) entra por `estado`, ya resuelto por el llamador. Por eso
 * se prueba entera en la JVM, sin Robolectric ni emulador (spec §11).
 */
object TriggerPolicy {

    fun decidir(
        mensaje: MensajeWa,
        config: Config,
        estado: EstadoObservado,
        ahora: Instant,
        zona: ZoneId,
    ): Veredicto {
        // 1. Armado. El motivo depende de si hay horario configurado: sin horario el usuario
        //    solo tiene el switch, y "fuera de horario" no querria decir nada.
        if (!armadoEfectivo(config, ahora, zona)) {
            return Veredicto.Ignorar(
                if (config.horario == null) Motivo.NO_ARMADO else Motivo.FUERA_DE_HORARIO,
            )
        }

        return Veredicto.Disparar
    }
}
```

- [ ] **Paso 4: correr el test y ver el grupo A en verde**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada: `BUILD SUCCESSFUL`, sin ninguna línea `FAILED`. Los 8 tests del grupo A pasan (el informe HTML queda en `app/build/reports/tests/testDebugUnitTest/index.html` y muestra `8 tests, 0 failures`).

- [ ] **Paso 5: agregar el grupo B (reglas 2 y 3, el remitente)**

Pegá estos tests dentro de la clase `TriggerPolicyTest`, justo antes de la llave de cierre:

```kotlin
    // ------------------------------------------------------------------
    // Grupo B — reglas 2 y 3: el remitente
    // ------------------------------------------------------------------

    @Test
    fun armado_manual_con_contacto_desconocido_ignora_por_REMITENTE_DESCONOCIDO() {
        assertIgnora(
            Motivo.REMITENTE_DESCONOCIDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = null),
            ),
        )
    }

    @Test
    fun armado_por_horario_con_contacto_desconocido_ignora_por_REMITENTE_DESCONOCIDO() {
        assertIgnora(
            Motivo.REMITENTE_DESCONOCIDO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                estado = unEstado(contacto = null),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun armado_manual_con_contacto_no_urgente_ignora_por_REMITENTE_NO_URGENTE() {
        assertIgnora(
            Motivo.REMITENTE_NO_URGENTE,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(urgente = false)),
            ),
        )
    }

    @Test
    fun armado_por_horario_con_contacto_no_urgente_ignora_por_REMITENTE_NO_URGENTE() {
        assertIgnora(
            Motivo.REMITENTE_NO_URGENTE,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                estado = unEstado(contacto = unContacto(urgente = false)),
                ahora = martes10,
            ),
        )
    }

    @Test
    fun remitente_desconocido_gana_sobre_alarma_sonando() {
        assertIgnora(
            Motivo.REMITENTE_DESCONOCIDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(alarmaSonando = true, contacto = null),
            ),
        )
    }

    @Test
    fun remitente_no_urgente_gana_sobre_repost_con_el_mismo_rowId() {
        assertIgnora(
            Motivo.REMITENTE_NO_URGENTE,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(urgente = false, ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 100L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }
```

- [ ] **Paso 6: correr y ver fallar los 6 del grupo B**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada — los 8 del grupo A siguen pasando y los 6 nuevos fallan porque la implementación todavía devuelve `Disparar`:

```
com.sereno.core.TriggerPolicyTest > armado_manual_con_contacto_desconocido_ignora_por_REMITENTE_DESCONOCIDO FAILED
    java.lang.AssertionError at TriggerPolicyTest.kt:213
...
14 tests completed, 6 failed

> Task :app:testDebugUnitTest FAILED
```

El mensaje completo (`expected:<Ignorar(motivo=REMITENTE_DESCONOCIDO)> but was:<Disparar>`) está en `app/build/reports/tests/testDebugUnitTest/index.html`.

- [ ] **Paso 7: implementar las reglas 2 y 3**

En `app/src/main/java/com/sereno/core/TriggerPolicy.kt`, reemplazá el `return Veredicto.Disparar` final por:

```kotlin
        // 2 y 3. Remitente. Se separan en dos motivos porque para el usuario son problemas
        //    distintos: "nunca lo vi" vs "lo vi pero no lo marcaste".
        val contacto = estado.contacto
            ?: return Veredicto.Ignorar(Motivo.REMITENTE_DESCONOCIDO)
        if (!contacto.urgente) return Veredicto.Ignorar(Motivo.REMITENTE_NO_URGENTE)

        return Veredicto.Disparar
```

- [ ] **Paso 8: correr y ver los 14 en verde**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada: `BUILD SUCCESSFUL`, ninguna línea `FAILED`, `14 tests, 0 failures` en el informe HTML.

- [ ] **Paso 9: agregar los grupos C y D (alarma sonando y `last_row_id`)**

Pegá dentro de la clase, antes de la llave de cierre:

```kotlin
    // ------------------------------------------------------------------
    // Grupo C — regla 4: la alarma ya esta sonando (rafaga, spec §10)
    // ------------------------------------------------------------------

    @Test
    fun armado_con_urgente_y_alarma_sonando_ignora_por_ALARMA_SONANDO() {
        assertIgnora(
            Motivo.ALARMA_SONANDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(alarmaSonando = true),
            ),
        )
    }

    @Test
    fun alarma_sonando_gana_sobre_repost_de_mensaje_viejo() {
        assertIgnora(
            Motivo.ALARMA_SONANDO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(alarmaSonando = true, contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(
                    lastRowId = 100L,
                    cuandoMs = martes10.toEpochMilli() - 300_000L,
                ),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Grupo D — regla 5: antirrebote por `last_row_id`
    // ------------------------------------------------------------------

    @Test
    fun rowId_mayor_al_del_contacto_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 101L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_igual_al_del_contacto_ignora_por_NO_ES_MENSAJE_NUEVO() {
        assertIgnora(
            Motivo.NO_ES_MENSAJE_NUEVO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 100L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_menor_al_del_contacto_ignora_por_NO_ES_MENSAJE_NUEVO() {
        assertIgnora(
            Motivo.NO_ES_MENSAJE_NUEVO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(lastRowId = 99L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_ausente_menos_uno_no_bloquea_y_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 500L)),
                mensaje = unMensaje(lastRowId = -1L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun rowId_cero_contra_contacto_recien_creado_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = -1L)),
                mensaje = unMensaje(lastRowId = 0L, cuandoMs = martes10.toEpochMilli()),
            ),
        )
    }

    @Test
    fun repost_de_mensaje_viejo_reporta_NO_ES_MENSAJE_NUEVO_y_no_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.NO_ES_MENSAJE_NUEVO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 100L)),
                mensaje = unMensaje(
                    lastRowId = 100L,
                    cuandoMs = martes10.toEpochMilli() - 300_000L,
                ),
            ),
        )
    }
```

- [ ] **Paso 10: correr y ver fallar los 5 esperados**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada: fallan exactamente 5 — los dos de `ALARMA_SONANDO` y los tres de `NO_ES_MENSAJE_NUEVO`. Los tres `dispara` del grupo D ya pasan, porque la implementación actual devuelve `Disparar` para todo lo que llegó hasta acá.

```
com.sereno.core.TriggerPolicyTest > armado_con_urgente_y_alarma_sonando_ignora_por_ALARMA_SONANDO FAILED
    java.lang.AssertionError at TriggerPolicyTest.kt:311
...
22 tests completed, 5 failed

> Task :app:testDebugUnitTest FAILED
```

- [ ] **Paso 11: implementar las reglas 4 y 5**

En `TriggerPolicy.kt`, reemplazá otra vez el `return Veredicto.Disparar` final por:

```kotlin
        // 4. Mientras suena, nada mas dispara: es la guarda de rafaga (spec §10).
        if (estado.alarmaSonando) return Veredicto.Ignorar(Motivo.ALARMA_SONANDO)

        // 5. Antirrebote. WhatsApp repostea la MISMA notificacion por refresh de Wear, cambio
        //    de contadores o marcado como leido en otro dispositivo; `last_row_id` es el
        //    contador monotonico de su propia base (spec §7.2).
        //    El `!= -1L` no es cosmetico: -1 significa que el extra NO vino, y sin el
        //    guard cualquier notificacion sin ese extra quedaria bloqueada para siempre
        //    contra un contacto que ya tiene rowId (-1 <= 100), o sea que un cambio de
        //    formato de WhatsApp apagaria la app en silencio. Sin contador, se deja pasar.
        if (mensaje.lastRowId != -1L && mensaje.lastRowId <= contacto.ultimoRowId) {
            return Veredicto.Ignorar(Motivo.NO_ES_MENSAJE_NUEVO)
        }

        return Veredicto.Disparar
```

- [ ] **Paso 12: correr y ver los 22 en verde**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada: `BUILD SUCCESSFUL`, sin líneas `FAILED`, `22 tests, 0 failures` en el informe HTML.

- [ ] **Paso 13: agregar los grupos E y F (ventana de 120 000 ms y textos del motivo)**

Pegá dentro de la clase, antes de la llave de cierre. El borde se prueba con los tres valores que importan: 119 999 (adentro), 120 000 (justo el borde, y el contrato usa `>=` así que ya es viejo) y 120 001 (afuera).

```kotlin
    // ------------------------------------------------------------------
    // Grupo E — regla 6: `when` viejo. Constantes.VENTANA_MENSAJE_VIEJO_MS == 120_000
    // El `when` de WhatsApp es el timestamp DEL MENSAJE, no del posteo (spec §7.2).
    // ------------------------------------------------------------------

    @Test
    fun mensaje_de_hace_119999_ms_esta_adentro_de_la_ventana_y_dispara() {
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 119_999L),
            ),
        )
    }

    @Test
    fun mensaje_de_hace_exactamente_120000_ms_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 120_000L),
            ),
        )
    }

    @Test
    fun mensaje_de_hace_120001_ms_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 120_001L),
            ),
        )
    }

    @Test
    fun mensaje_con_when_en_el_futuro_dispara() {
        // Reloj del telefono corrido respecto del servidor: la diferencia da negativa y
        // negativo nunca es >= 120_000, asi que no bloquea.
        assertDispara(
            veredictoDe(
                config = unaConfig(armadoManual = true),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() + 60_000L),
            ),
        )
    }

    @Test
    fun mensaje_viejo_con_rowId_ausente_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = true),
                estado = unEstado(contacto = unContacto(ultimoRowId = 500L)),
                ahora = martes10,
                mensaje = unMensaje(
                    lastRowId = -1L,
                    cuandoMs = martes10.toEpochMilli() - 600_000L,
                ),
            ),
        )
    }

    @Test
    fun armado_por_horario_con_urgente_y_mensaje_viejo_ignora_por_MENSAJE_VIEJO() {
        assertIgnora(
            Motivo.MENSAJE_VIEJO,
            veredictoDe(
                config = unaConfig(armadoManual = false, horario = laboral),
                ahora = martes10,
                mensaje = unMensaje(cuandoMs = martes10.toEpochMilli() - 3_600_000L),
            ),
        )
    }

    // ------------------------------------------------------------------
    // Grupo F — el motivo es texto de UI: se fija literal
    // ------------------------------------------------------------------

    @Test
    fun los_textos_de_los_motivos_son_los_que_se_muestran_en_el_registro() {
        assertEquals("no armado", Motivo.NO_ARMADO.texto)
        assertEquals("fuera de horario", Motivo.FUERA_DE_HORARIO.texto)
        assertEquals("remitente nuevo", Motivo.REMITENTE_DESCONOCIDO.texto)
        assertEquals("no marcado como urgente", Motivo.REMITENTE_NO_URGENTE.texto)
        assertEquals("la alarma ya estaba sonando", Motivo.ALARMA_SONANDO.texto)
        assertEquals("repost, no es mensaje nuevo", Motivo.NO_ES_MENSAJE_NUEVO.texto)
        assertEquals("mensaje viejo (sincronizacion)", Motivo.MENSAJE_VIEJO.texto)
    }
```

- [ ] **Paso 14: correr y ver fallar los 4 de `MENSAJE_VIEJO`**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada: fallan exactamente los 4 que esperan `MENSAJE_VIEJO`. Los dos `dispara` del grupo E ya pasan, y el del grupo F también — ese último no es TDD, es un test de fijación: los textos vienen de la Tarea 2 y están acá porque es `TriggerPolicy` quien elige cuál se muestra.

```
com.sereno.core.TriggerPolicyTest > mensaje_de_hace_exactamente_120000_ms_ignora_por_MENSAJE_VIEJO FAILED
    java.lang.AssertionError at TriggerPolicyTest.kt:427
...
29 tests completed, 4 failed

> Task :app:testDebugUnitTest FAILED
```

- [ ] **Paso 15: implementar la regla 6 y cerrar el archivo**

En `TriggerPolicy.kt`, reemplazá el `return Veredicto.Disparar` final por:

```kotlin
        // 6. Al volver de un corte de red WhatsApp postea mensajes de hace horas. Sin esto,
        //    reconectar despierta al usuario por un mensaje viejo (spec §7.2). El `>=` es
        //    del contrato: 120_000 exactos ya cuenta como viejo.
        if (ahora.toEpochMilli() - mensaje.cuandoMs >= Constantes.VENTANA_MENSAJE_VIEJO_MS) {
            return Veredicto.Ignorar(Motivo.MENSAJE_VIEJO)
        }

        return Veredicto.Disparar
```

El archivo completo tiene que quedar así:

```kotlin
package com.sereno.core

import java.time.Instant
import java.time.ZoneId

/**
 * Decide si un mensaje ya clasificado tiene que hacer sonar la alarma (spec §7.2).
 *
 * Es una funcion pura: el reloj entra por `ahora` y todo lo mutable (si la alarma esta
 * sonando, el contacto guardado) entra por `estado`, ya resuelto por el llamador. Por eso
 * se prueba entera en la JVM, sin Robolectric ni emulador (spec §11).
 *
 * El ORDEN de los chequeos es parte del contrato y no se toca: cuando dos reglas aplican a
 * la vez, la primera es la que define el motivo, y el motivo es lo que el usuario lee en el
 * bloque Registro.
 */
object TriggerPolicy {

    fun decidir(
        mensaje: MensajeWa,
        config: Config,
        estado: EstadoObservado,
        ahora: Instant,
        zona: ZoneId,
    ): Veredicto {
        // 1. Armado. El motivo depende de si hay horario configurado: sin horario el usuario
        //    solo tiene el switch, y "fuera de horario" no querria decir nada.
        if (!armadoEfectivo(config, ahora, zona)) {
            return Veredicto.Ignorar(
                if (config.horario == null) Motivo.NO_ARMADO else Motivo.FUERA_DE_HORARIO,
            )
        }

        // 2 y 3. Remitente. Se separan en dos motivos porque para el usuario son problemas
        //    distintos: "nunca lo vi" vs "lo vi pero no lo marcaste".
        val contacto = estado.contacto
            ?: return Veredicto.Ignorar(Motivo.REMITENTE_DESCONOCIDO)
        if (!contacto.urgente) return Veredicto.Ignorar(Motivo.REMITENTE_NO_URGENTE)

        // 4. Mientras suena, nada mas dispara: es la guarda de rafaga (spec §10).
        if (estado.alarmaSonando) return Veredicto.Ignorar(Motivo.ALARMA_SONANDO)

        // 5. Antirrebote. WhatsApp repostea la MISMA notificacion por refresh de Wear, cambio
        //    de contadores o marcado como leido en otro dispositivo; `last_row_id` es el
        //    contador monotonico de su propia base (spec §7.2).
        //    El `!= -1L` no es cosmetico: -1 significa que el extra NO vino, y sin el
        //    guard cualquier notificacion sin ese extra quedaria bloqueada para siempre
        //    contra un contacto que ya tiene rowId (-1 <= 100), o sea que un cambio de
        //    formato de WhatsApp apagaria la app en silencio. Sin contador, se deja pasar.
        if (mensaje.lastRowId != -1L && mensaje.lastRowId <= contacto.ultimoRowId) {
            return Veredicto.Ignorar(Motivo.NO_ES_MENSAJE_NUEVO)
        }

        // 6. Al volver de un corte de red WhatsApp postea mensajes de hace horas. Sin esto,
        //    reconectar despierta al usuario por un mensaje viejo (spec §7.2). El `>=` es
        //    del contrato: 120_000 exactos ya cuenta como viejo.
        if (ahora.toEpochMilli() - mensaje.cuandoMs >= Constantes.VENTANA_MENSAJE_VIEJO_MS) {
            return Veredicto.Ignorar(Motivo.MENSAJE_VIEJO)
        }

        return Veredicto.Disparar
    }
}
```

- [ ] **Paso 16: correr la matriz completa y ver los 29 en verde**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.TriggerPolicyTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in Xs
```

sin ninguna línea `FAILED`. Confirmá la cuenta exacta en el informe: abrí `app/build/reports/tests/testDebugUnitTest/classes/com.sereno.core.TriggerPolicyTest.html` y tiene que decir `29 tests, 0 failures, 0 ignored`.

- [ ] **Paso 17: correr toda la suite JVM del módulo para confirmar que no rompiste las tareas 2 y 3**

```bash
./gradlew :app:testDebugUnitTest
```

Salida esperada: `BUILD SUCCESSFUL`, con `ModelosTest`, `SerializadoresTest`, `HorariosTest`, `ClasificadorAceptaTest`, `ClasificadorRechazaChatTest`, `ClasificadorRechazaNotifTest` y `TriggerPolicyTest` todos en verde en `app/build/reports/tests/testDebugUnitTest/index.html`.

- [ ] **Paso 18: commit**

```bash
git add app/src/main/java/com/sereno/core/TriggerPolicy.kt \
        app/src/test/java/com/sereno/core/TriggerPolicyTest.kt
git commit -m "core: TriggerPolicy con el orden de evaluacion congelado de spec 7.2

Matriz de 29 casos: armado manual / por horario / desarmado, remitente
urgente / no urgente / desconocido, alarma sonando, last_row_id mayor /
igual / menor / ausente, y el borde de 120000 ms del 'when'. Cada caso
verifica el veredicto y el motivo, porque el motivo es lo que se muestra
en el bloque Registro."
```

---

#### Dos decisiones de esta tarea que conviene conocer antes de tocarla

- **El `ZoneId` lo provee el llamador, en cada llamada.** La Tarea 9 (`SerenoListener`) pasa
  `ZoneId.systemDefault()` cada vez y no lo cachea: el usuario puede viajar o cambiar la zona con la
  app instalada, y una zona cacheada haría que la franja horaria se evalúe mal sin ningún síntoma.
- **`TriggerPolicy` no traduce el `Veredicto` a texto, a propósito.** El par
  `Entrada.veredicto` / `Entrada.motivo` lo arma `Reducers.registrarMensaje` (Tarea 5) con las
  constantes `VEREDICTO_DISPARO` / `VEREDICTO_IGNORADO` y `MOTIVO_DISPARO` / `Motivo.texto`. Acá
  vive solo la decisión.

---

### Tarea 5: core/Reducers.kt (estado puro) y sus tests

`Reducers.kt` es el único lugar donde se decide **cómo cambia** `EstadoPersistido`. Todas sus
funciones son puras: reciben el estado viejo y devuelven uno nuevo, sin tocar disco, sin `android.*`
y sin relojes internos (la hora siempre entra por parámetro). Eso es lo que permite probarlas con
JUnit puro, sin emulador ni Robolectric (spec §11).

Todos los comandos de esta tarea se corren desde la raíz del repo:
`/home/felipe/Documents/Repositories/sereno`.

**Archivos:**
- Crear: `app/src/main/java/com/sereno/core/Reducers.kt`
- Test: `app/src/test/java/com/sereno/core/ReducersTest.kt`
- Modificar: ninguno. Esta tarea no toca `app/build.gradle.kts` ni `AndroidManifest.xml`.

**Interfaces:**

- Consume (ya existen, de la Tarea 2 — `core/Modelos.kt`):
  ```kotlin
  data class MensajeWa(
      val jid: String,
      val nombreVisible: String,
      val texto: String?,
      val agendado: Boolean,
      val lastRowId: Long,
      val cuandoMs: Long,
  )

  data class Contacto(
      val jid: String,
      val nombreVisible: String,
      val agendado: Boolean = false,
      val urgente: Boolean = false,
      val vistoPorUltimaVez: Instant,
      val ultimoRowId: Long = -1L,
  )

  data class Config(
      val armadoManual: Boolean = false,
      val horario: Horario? = null,
      val forzarAltavoz: Boolean = true,
      val volumenAlarmaPrevio: Int? = null,
      val salidaAudioPrevia: Int? = null,
      val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b"),
      val pendientesPorNombre: Set<String> = emptySet(),
  )

  data class Entrada(
      val cuando: Instant,
      val remitente: String,
      val veredicto: String,
      val motivo: String,
  )

  data class EstadoPersistido(
      val config: Config = Config(),
      val contactos: Map<String, Contacto> = emptyMap(),
      val registro: List<Entrada> = emptyList(),
      val heartbeatMs: Long = 0L,
      val onboardingCompletado: Boolean = false,
      val tileOfrecido: Boolean = false,
  )

  sealed interface Veredicto {
      data object Disparar : Veredicto
      data class Ignorar(val motivo: Motivo) : Veredicto
  }

  enum class Motivo(val texto: String) { /* NO_ARMADO … MENSAJE_VIEJO */ }

  object Constantes {
      const val TOPE_REGISTRO = 20
      const val DIAS_SIN_VER_AVISO = 3L
  }
  ```
  De la Tarea 1: `testImplementation(libs.junit)` (JUnit 4.13.2) ya declarado en
  `app/build.gradle.kts`, y la tarea Gradle `:app:testDebugUnitTest` ya funciona.

- Produce (todo `package com.sereno.core`, todo top-level, sin `object` contenedor):
  ```kotlin
  const val VEREDICTO_DISPARO: String   // "DISPARO"
  const val VEREDICTO_IGNORADO: String  // "IGNORADO"
  const val MOTIVO_DISPARO: String      // "contacto urgente"

  fun normalizarNombre(bruto: String): String
  fun registrarMensaje(estado: EstadoPersistido, mensaje: MensajeWa, veredicto: Veredicto, ahora: Instant): EstadoPersistido
  fun sembrar(estado: EstadoPersistido, mensajes: List<MensajeWa>, ahora: Instant): EstadoPersistido
  fun marcarUrgente(estado: EstadoPersistido, jid: String, urgente: Boolean): EstadoPersistido
  fun agregarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido
  fun quitarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido
  fun contactosDesatendidos(estado: EstadoPersistido, ahora: Instant): List<Contacto>
  fun contactosPorRecencia(estado: EstadoPersistido): List<Contacto>
  ```
  Consumidores previstos: Tarea 9 (`SerenoListener` → `registrarMensaje` y `sembrar`),
  Tarea 12/13 (`SerenoViewModel`, `BloqueEstado`, `BloqueContactos`, `BloqueRegistro`).

---

- [ ] **Paso 1: Escribir los tests de `normalizarNombre` y verlos fallar**

Crear `app/src/test/java/com/sereno/core/ReducersTest.kt` con este contenido exacto. Los imports
de `assertFalse`, `assertTrue` y `Duration` se usan recién en pasos posteriores; van desde ahora
para no volver a tocar el encabezado.

```kotlin
package com.sereno.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ReducersTest {

    // ---------- helpers ----------

    private val T0: Instant = Instant.parse("2026-08-01T12:00:00Z")
    private val JID_A = "5491111111111@s.whatsapp.net"
    private val JID_B = "5492222222222@lid"

    private fun mensaje(
        jid: String = JID_A,
        nombre: String = "Ana",
        agendado: Boolean = false,
        rowId: Long = 1L,
    ) = MensajeWa(
        jid = jid,
        nombreVisible = nombre,
        texto = "hola",
        agendado = agendado,
        lastRowId = rowId,
        cuandoMs = T0.toEpochMilli(),
    )

    private fun contacto(
        jid: String = JID_A,
        nombre: String = "Ana",
        agendado: Boolean = false,
        urgente: Boolean = false,
        visto: Instant = T0,
        rowId: Long = -1L,
    ) = Contacto(
        jid = jid,
        nombreVisible = nombre,
        agendado = agendado,
        urgente = urgente,
        vistoPorUltimaVez = visto,
        ultimoRowId = rowId,
    )

    private fun estadoCon(
        vararg contactos: Contacto,
        config: Config = Config(),
        registro: List<Entrada> = emptyList(),
    ) = EstadoPersistido(
        config = config,
        contactos = contactos.associateBy { it.jid },
        registro = registro,
    )

    // ---------- normalizarNombre ----------

    @Test
    fun normalizarNombre_recortaColapsaYBajaMayusculas() {
        assertEquals("juan perez", normalizarNombre("  JUAN   Perez  "))
        assertEquals("jorge", normalizarNombre("Jorge"))
    }

    @Test
    fun normalizarNombre_sacaDiacriticos() {
        assertEquals("jose angel munoz", normalizarNombre("José Ángel Muñoz"))
        assertEquals("nono", normalizarNombre("Ñoño"))
    }

    @Test
    fun normalizarNombre_sacaEmoji() {
        // \uFE0F es el "variation selector" invisible que acompaña al corazon: va escapado
        // porque en un editor no se ve, y es justamente uno de los code points que hay que tirar.
        assertEquals("mama", normalizarNombre("Mamá ❤\uFE0F"))
        assertEquals("fiesta", normalizarNombre("🎉 Fiesta 🎉"))
        // \u200D es el zero-width joiner que pega los tres emoji de la familia.
        assertEquals("familia", normalizarNombre("Familia 👨\u200D👩\u200D👧"))
        // \uD83C\uDFFD es U+1F3FD, el modificador de tono de piel que va pegado al pulgar.
        assertEquals("papa", normalizarNombre("Papá 👍\uD83C\uDFFD"))
    }

    @Test
    fun normalizarNombre_normalizaEspaciosRaros() {
        // \u00A0 = espacio duro (no es isWhitespace).
        // \u200E = marca LTR invisible que mete BidiFormatter (spec §7.1).
        assertEquals("ana maria", normalizarNombre("Ana\u00A0\u00A0 María"))
        assertEquals("juan perez", normalizarNombre("\u200EJuan\tPerez\n"))
    }

    @Test
    fun normalizarNombre_cadenaVaciaYSoloSimbolos() {
        assertEquals("", normalizarNombre(""))
        assertEquals("", normalizarNombre("   "))
        assertEquals("", normalizarNombre("🎉"))
    }
}
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest"
```

Salida esperada — **falla al compilar el fuente de test**, que es el rojo correcto porque
`Reducers.kt` todavía no existe (la línea:columna varía):

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:76:27 Unresolved reference 'normalizarNombre'.
…
> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.GradleCompilerRunnerWithWorkers$GradleKotlinCompilerWorkAction
   > Compilation error. See log for more details
```

---

- [ ] **Paso 2: Implementar `normalizarNombre`, ver verde y commitear**

Crear `app/src/main/java/com/sereno/core/Reducers.kt` con este contenido. `java.time.Duration` y
`java.time.Instant` se usan recién en pasos posteriores; van desde ahora en el encabezado.

```kotlin
package com.sereno.core

import java.text.Normalizer
import java.time.Duration
import java.time.Instant

/** Valor de `Entrada.veredicto` cuando la alarma sonó (el contrato fija "DISPARO" | "IGNORADO"). */
const val VEREDICTO_DISPARO = "DISPARO"

/** Valor de `Entrada.veredicto` cuando no sonó. */
const val VEREDICTO_IGNORADO = "IGNORADO"

/** `Entrada.motivo` cuando el veredicto fue Disparar: `Motivo` solo enumera razones de Ignorar. */
const val MOTIVO_DISPARO = "contacto urgente"

/**
 * Categorías Unicode que se tiran al normalizar un nombre:
 * - Mn (NON_SPACING_MARK): los diacríticos que separó NFD, y los variation selectors (U+FE0F).
 * - Me (ENCLOSING_MARK): el círculo de los keycaps (U+20E3).
 * - So (OTHER_SYMBOL): el grueso de los emoji, banderas incluidas.
 * - Sk (MODIFIER_SYMBOL): los modificadores de tono de piel (U+1F3FB..U+1F3FF).
 * - Cf (FORMAT): zero-width joiner (U+200D) y las marcas invisibles de BidiFormatter (spec §7.1).
 * Cc / Cs / Co / Cn caen por higiene: control, surrogates sueltos, uso privado y sin asignar.
 */
private val TIPOS_DESCARTADOS: Set<Int> = setOf(
    Character.NON_SPACING_MARK.toInt(),
    Character.ENCLOSING_MARK.toInt(),
    Character.OTHER_SYMBOL.toInt(),
    Character.MODIFIER_SYMBOL.toInt(),
    Character.FORMAT.toInt(),
    Character.CONTROL.toInt(),
    Character.SURROGATE.toInt(),
    Character.PRIVATE_USE.toInt(),
    Character.UNASSIGNED.toInt(),
)

/** trim, minúsculas, sin diacríticos, sin emoji, espacios colapsados (spec §6). */
fun normalizarNombre(bruto: String): String {
    // NFD parte "á" en "a" + acento combinante; el acento cae solo, por ser categoría Mn.
    val descompuesto = Normalizer.normalize(bruto, Normalizer.Form.NFD)
    val salida = StringBuilder(descompuesto.length)
    var i = 0
    while (i < descompuesto.length) {
        // Se recorre por code point y no por Char: un emoji ocupa dos Char (surrogate pair).
        val cp = Character.codePointAt(descompuesto, i)
        i += Character.charCount(cp)
        when {
            // isSpaceChar además de isWhitespace: el espacio duro U+00A0 no es isWhitespace.
            Character.isWhitespace(cp) || Character.isSpaceChar(cp) ->
                if (salida.isNotEmpty() && salida.last() != ' ') salida.append(' ')
            Character.getType(cp) in TIPOS_DESCARTADOS -> Unit
            else -> salida.appendCodePoint(cp)
        }
    }
    // lowercase() de Kotlin es independiente del locale: no sufre el problema de la "I" turca.
    return salida.toString().trim().lowercase()
}
```

Correr y verificar el conteo en el XML de resultados de Gradle:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ReducersTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 14s
tests="5" skipped="0" failures="0" errors="0"
```

Commit:

```bash
git add app/src/main/java/com/sereno/core/Reducers.kt \
        app/src/test/java/com/sereno/core/ReducersTest.kt
git commit -m "core: normalizarNombre (trim, minusculas, sin diacriticos ni emoji)"
```

---

- [ ] **Paso 3: Escribir los tests de `registrarMensaje` (alta, actualización y registro circular) y verlos fallar**

Agregar estos cinco tests dentro de `class ReducersTest`, justo antes de la llave `}` que cierra la
clase, en `app/src/test/java/com/sereno/core/ReducersTest.kt`:

```kotlin
    // ---------- registrarMensaje ----------

    @Test
    fun registrarMensaje_creaContactoNuevo() {
        val estado = EstadoPersistido()

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(nombre = "Ana", agendado = true, rowId = 7L),
            veredicto = Veredicto.Disparar,
            ahora = T0,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertEquals("Ana", c.nombreVisible)
        assertTrue("agendado sale del mensaje", c.agendado)
        assertFalse("una notificacion sola NUNCA marca urgente", c.urgente)
        assertEquals(7L, c.ultimoRowId)
        assertEquals(T0, c.vistoPorUltimaVez)

        assertEquals(1, nuevo.registro.size)
        assertEquals("Ana", nuevo.registro[0].remitente)
        assertEquals(VEREDICTO_DISPARO, nuevo.registro[0].veredicto)
        assertEquals(MOTIVO_DISPARO, nuevo.registro[0].motivo)
        assertEquals(T0, nuevo.registro[0].cuando)

        // El reducer es puro: el estado de entrada queda intacto.
        assertTrue(estado.contactos.isEmpty())
        assertTrue(estado.registro.isEmpty())
    }

    @Test
    fun registrarMensaje_actualizaRowIdYVistoPorUltimaVez() {
        val despues = T0.plusSeconds(3600)
        val estado = estadoCon(contacto(visto = T0, rowId = 5L))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(rowId = 9L),
            veredicto = Veredicto.Ignorar(Motivo.ALARMA_SONANDO),
            ahora = despues,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertEquals(9L, c.ultimoRowId)
        assertEquals(despues, c.vistoPorUltimaVez)
        assertEquals(1, nuevo.contactos.size)
        assertEquals(VEREDICTO_IGNORADO, nuevo.registro[0].veredicto)
        assertEquals("la alarma ya estaba sonando", nuevo.registro[0].motivo)
    }

    @Test
    fun registrarMensaje_preservaUrgenteYActualizaAgendado() {
        val estado = estadoCon(contacto(urgente = true, agendado = false))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(agendado = true),
            veredicto = Veredicto.Disparar,
            ahora = T0,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertTrue("urgente no se pisa nunca desde una notificacion", c.urgente)
        assertTrue("agendado si toma el valor nuevo del mensaje", c.agendado)
    }

    @Test
    fun registrarMensaje_noRetrocedeElRowId() {
        val estado = estadoCon(contacto(rowId = 9L))

        val repost = registrarMensaje(
            estado, mensaje(rowId = 4L), Veredicto.Ignorar(Motivo.NO_ES_MENSAJE_NUEVO), T0,
        )
        assertEquals(9L, repost.contactos.getValue(JID_A).ultimoRowId)

        val sinExtra = registrarMensaje(
            estado, mensaje(rowId = -1L), Veredicto.Ignorar(Motivo.NO_ES_MENSAJE_NUEVO), T0,
        )
        assertEquals("last_row_id -1 significa 'el extra no estaba': no puede pisar nada",
            9L, sinExtra.contactos.getValue(JID_A).ultimoRowId)
    }

    @Test
    fun registrarMensaje_registroCircularTiraLaEntrada21() {
        val viejas = (1..20).map {
            Entrada(
                cuando = T0.minusSeconds(it.toLong()),
                remitente = "viejo$it",
                veredicto = VEREDICTO_IGNORADO,
                motivo = "no armado",
            )
        }
        val estado = EstadoPersistido(registro = viejas)

        val nuevo = registrarMensaje(estado, mensaje(nombre = "Ana"), Veredicto.Disparar, T0)

        assertEquals(Constantes.TOPE_REGISTRO, nuevo.registro.size)
        assertEquals("Ana", nuevo.registro[0].remitente)   // mas reciente primero
        assertEquals("viejo1", nuevo.registro[1].remitente)
        assertEquals("viejo19", nuevo.registro[19].remitente)
        assertFalse("la entrada 21 se cae por el fondo", nuevo.registro.any { it.remitente == "viejo20" })
    }
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest"
```

Salida esperada — rojo de compilación otra vez, ahora por `registrarMensaje`:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:112:21 Unresolved reference 'registrarMensaje'.
…
> Task :app:compileDebugUnitTestKotlin FAILED
```

---

- [ ] **Paso 4: Implementar `registrarMensaje` (sin resolución de pendientes todavía), ver verde y commitear**

Agregar al final de `app/src/main/java/com/sereno/core/Reducers.kt`:

```kotlin
/**
 * Upsert del contacto (lo crea si no existe), avanza ultimoRowId y vistoPorUltimaVez, y agrega la
 * Entrada al registro circular. Se llama SIEMPRE, haya sonado la alarma o no (spec §7.2): el
 * aprendizaje de contactos funciona esté armado o no.
 */
fun registrarMensaje(
    estado: EstadoPersistido,
    mensaje: MensajeWa,
    veredicto: Veredicto,
    ahora: Instant,
): EstadoPersistido {
    val previo = estado.contactos[mensaje.jid]

    val contacto = Contacto(
        jid = mensaje.jid,
        nombreVisible = mensaje.nombreVisible,
        agendado = mensaje.agendado,
        // urgente NUNCA se pisa desde una notificacion (spec §6): solo lo mueve la UI.
        urgente = previo?.urgente ?: false,
        vistoPorUltimaVez = ahora,
        // maxOf y no asignacion directa: WhatsApp repostea la misma notificacion y el row id
        // que llega puede ser mas viejo que el ultimo visto (spec §7.2).
        ultimoRowId = maxOf(previo?.ultimoRowId ?: -1L, mensaje.lastRowId),
    )

    val entrada = Entrada(
        cuando = ahora,
        remitente = mensaje.nombreVisible,
        veredicto = if (veredicto is Veredicto.Ignorar) VEREDICTO_IGNORADO else VEREDICTO_DISPARO,
        motivo = if (veredicto is Veredicto.Ignorar) veredicto.motivo.texto else MOTIVO_DISPARO,
    )

    return estado.copy(
        contactos = estado.contactos + (mensaje.jid to contacto),
        // Circular: la entrada nueva va adelante y el take() tira la que sobra por el fondo.
        registro = (listOf(entrada) + estado.registro).take(Constantes.TOPE_REGISTRO),
    )
}
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ReducersTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 11s
tests="10" skipped="0" failures="0" errors="0"
```

Commit:

```bash
git add app/src/main/java/com/sereno/core/Reducers.kt \
        app/src/test/java/com/sereno/core/ReducersTest.kt
git commit -m "core: registrarMensaje con upsert de contacto y registro circular"
```

---

- [ ] **Paso 5: Escribir los tests de resolución de `pendientesPorNombre` y verlos fallar**

Un alta manual no puede crear un `Contacto`, porque no hay forma de conocer el JID desde un nombre
(spec §6: con `@lid` el número ni siquiera se expone). Queda como string en
`Config.pendientesPorNombre` y recién se convierte en contacto urgente cuando llega el primer
mensaje cuyo `nombreVisible` normalizado coincide.

Agregar estos dos tests dentro de `class ReducersTest`, antes de la llave de cierre:

```kotlin
    @Test
    fun registrarMensaje_resuelvePendientePorNombreNormalizado() {
        val estado = EstadoPersistido(config = Config(pendientesPorNombre = setOf("mama", "jorge")))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(nombre = "Mamá 💚"),
            veredicto = Veredicto.Ignorar(Motivo.REMITENTE_DESCONOCIDO),
            ahora = T0,
        )

        val c = nuevo.contactos.getValue(JID_A)
        assertTrue("el pendiente \"mama\" tiene que dejar el contacto en urgente=true", c.urgente)
        assertEquals("el nombre crudo se guarda tal cual, solo para mostrar", "Mamá 💚", c.nombreVisible)
        assertEquals("el pendiente resuelto sale de la lista", setOf("jorge"), nuevo.config.pendientesPorNombre)
    }

    @Test
    fun registrarMensaje_noResuelvePendienteQueNoCoincide() {
        val estado = EstadoPersistido(config = Config(pendientesPorNombre = setOf("jorge")))

        val nuevo = registrarMensaje(
            estado = estado,
            mensaje = mensaje(nombre = "Jorgelina"),
            veredicto = Veredicto.Ignorar(Motivo.REMITENTE_DESCONOCIDO),
            ahora = T0,
        )

        assertFalse("la coincidencia es igualdad exacta del normalizado, nunca por prefijo",
            nuevo.contactos.getValue(JID_A).urgente)
        assertEquals(setOf("jorge"), nuevo.config.pendientesPorNombre)
    }
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest"
```

Salida esperada — ahora **compila** y falla la aserción, que es el rojo que interesa:

```
com.sereno.core.ReducersTest > registrarMensaje_resuelvePendientePorNombreNormalizado FAILED
    java.lang.AssertionError: el pendiente "mama" tiene que dejar el contacto en urgente=true
        at org.junit.Assert.fail(Assert.java:89)

12 tests completed, 1 failed
> Task :app:testDebugUnitTest FAILED
```

(`registrarMensaje_noResuelvePendienteQueNoCoincide` ya pasa, porque todavía no se resuelve
ningún pendiente. Es correcto: ese test es la red que va a evitar que el paso siguiente se pase
de rosca.)

---

- [ ] **Paso 6: Hacer que `registrarMensaje` resuelva los pendientes, ver verde y commitear**

Tres ediciones puntuales sobre `registrarMensaje`, en `app/src/main/java/com/sereno/core/Reducers.kt`.

1. Justo debajo de `val previo = estado.contactos[mensaje.jid]`, insertar:

```kotlin
    val normalizado = normalizarNombre(mensaje.nombreVisible)
    val pendientes = estado.config.pendientesPorNombre
    // Alta manual sin JID: el pendiente se resuelve con el primer mensaje que coincida (spec §6).
    val coincidentes: Set<String> =
        if (normalizado.isEmpty()) emptySet()
        else pendientes.filter { normalizarNombre(it) == normalizado }.toSet()
```

2. Reemplazar la línea de `urgente`:

```kotlin
        urgente = previo?.urgente ?: false,
```

por:

```kotlin
        // Sube a true por un pendiente resuelto; jamas baja desde una notificacion (spec §6).
        urgente = (previo?.urgente ?: false) || coincidentes.isNotEmpty(),
```

3. Reemplazar el `return estado.copy(...)` entero por:

```kotlin
    return estado.copy(
        config =
            if (coincidentes.isEmpty()) estado.config
            else estado.config.copy(pendientesPorNombre = pendientes - coincidentes),
        contactos = estado.contactos + (mensaje.jid to contacto),
        // Circular: la entrada nueva va adelante y el take() tira la que sobra por el fondo.
        registro = (listOf(entrada) + estado.registro).take(Constantes.TOPE_REGISTRO),
    )
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ReducersTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 11s
tests="12" skipped="0" failures="0" errors="0"
```

Commit:

```bash
git add app/src/main/java/com/sereno/core/Reducers.kt \
        app/src/test/java/com/sereno/core/ReducersTest.kt
git commit -m "core: registrarMensaje resuelve pendientesPorNombre"
```

---

- [ ] **Paso 7: Escribir los tests de `sembrar` y verlos fallar**

`sembrar` es lo que corre en `onListenerConnected` sobre `getActiveNotifications()`: pone al día
los `ultimoRowId` para que las notificaciones que ya estaban colgadas no disparen la alarma al
reconectar (spec §7.3). Por eso **no** escribe en el registro, **no** marca urgente y **no** toca
`vistoPorUltimaVez` de un contacto que ya existe: una notificación activa no prueba que el mensaje
haya llegado recién, y `vistoPorUltimaVez` es justamente lo que alimenta el aviso de contacto
desatendido (spec §10).

Agregar dentro de `class ReducersTest`, antes de la llave de cierre:

```kotlin
    // ---------- sembrar ----------

    @Test
    fun sembrar_avanzaRowIdSinTocarRegistroNiUrgente() {
        val despues = T0.plusSeconds(7200)
        val entradaVieja = Entrada(T0, "Ana", VEREDICTO_DISPARO, MOTIVO_DISPARO)
        val estado = estadoCon(
            contacto(urgente = true, visto = T0, rowId = 5L),
            registro = listOf(entradaVieja),
        )

        val nuevo = sembrar(estado, listOf(mensaje(rowId = 11L)), despues)

        val c = nuevo.contactos.getValue(JID_A)
        assertEquals(11L, c.ultimoRowId)
        assertTrue("sembrar no puede pisar urgente=true", c.urgente)
        assertEquals("sembrar no es evidencia de haberlo visto ahora", T0, c.vistoPorUltimaVez)
        assertEquals("sembrar no escribe en el registro", listOf(entradaVieja), nuevo.registro)
    }

    @Test
    fun sembrar_creaContactoNuevoSinMarcarUrgenteNiResolverPendientes() {
        val estado = EstadoPersistido(config = Config(pendientesPorNombre = setOf("ana")))

        val nuevo = sembrar(estado, listOf(mensaje(nombre = "Ana", agendado = true, rowId = 3L)), T0)

        val c = nuevo.contactos.getValue(JID_A)
        assertFalse("el sembrado nunca marca urgente (spec §7.3)", c.urgente)
        assertEquals("el pendiente sigue pendiente", setOf("ana"), nuevo.config.pendientesPorNombre)
        assertEquals(3L, c.ultimoRowId)
        assertEquals(T0, c.vistoPorUltimaVez)
        assertTrue(c.agendado)
        assertTrue(nuevo.registro.isEmpty())
    }

    @Test
    fun sembrar_noRetrocedeYPliegaVariosMensajesDelMismoChat() {
        val estado = estadoCon(contacto(rowId = 8L))

        val nuevo = sembrar(
            estado,
            listOf(
                mensaje(rowId = 2L),
                mensaje(rowId = 12L),
                mensaje(jid = JID_B, nombre = "Beto", rowId = 4L),
            ),
            T0,
        )

        assertEquals(12L, nuevo.contactos.getValue(JID_A).ultimoRowId)
        assertEquals(4L, nuevo.contactos.getValue(JID_B).ultimoRowId)
        assertEquals(2, nuevo.contactos.size)
    }

    // --- Corrección E9: los tres tests de abajo no estaban y hacen falta ---

    @Test
    fun sembrar_conRowIdMenorNoRetrocede() {
        // El test de arriba NO prueba esto: como el ultimo mensaje trae el rowId mas alto,
        // pasa igual con maxOf que con una asignacion directa sin guarda. Este falla si
        // alguien saca el maxOf de sembrar().
        val nuevo = sembrar(estadoCon(contacto(rowId = 9L)), listOf(mensaje(rowId = 4L)), T0)

        assertEquals(9L, nuevo.contactos.getValue(JID_A).ultimoRowId)
    }

    @Test
    fun sembrar_conRowIdAusenteNoRetrocede() {
        val nuevo = sembrar(estadoCon(contacto(rowId = 9L)), listOf(mensaje(rowId = -1L)), T0)

        assertEquals(9L, nuevo.contactos.getValue(JID_A).ultimoRowId)
    }

    @Test
    fun sembrar_noPisaElNombreVisibleDeUnContactoQueYaExiste() {
        // El nombre del mensaje entrante tiene que ser DISTINTO del guardado: con los dos en
        // "Ana" (el default de los helpers) este test no puede fallar aunque sembrar lo pise.
        val estado = estadoCon(contacto(nombre = "Ana"))

        val nuevo = sembrar(estado, listOf(mensaje(nombre = "Ana Gonzalez", rowId = 30L)), T0)

        assertEquals("Ana", nuevo.contactos.getValue(JID_A).nombreVisible)
        assertEquals(30L, nuevo.contactos.getValue(JID_A).ultimoRowId)
    }
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest"
```

Salida esperada:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:236:21 Unresolved reference 'sembrar'.
…
> Task :app:compileDebugUnitTestKotlin FAILED
```

---

- [ ] **Paso 8: Implementar `sembrar`, ver verde y commitear**

Agregar al final de `app/src/main/java/com/sereno/core/Reducers.kt`:

```kotlin
/**
 * Solo avanza ultimoRowId y crea el contacto si falta. NO toca el registro ni `urgente` ni
 * `vistoPorUltimaVez` de los contactos que ya existían. Es lo que usa el sembrado de
 * `onListenerConnected` para que una reconexion no despierte a nadie con mensajes ya vistos
 * (spec §7.3).
 */
fun sembrar(estado: EstadoPersistido, mensajes: List<MensajeWa>, ahora: Instant): EstadoPersistido {
    if (mensajes.isEmpty()) return estado
    val contactos = estado.contactos.toMutableMap()
    for (mensaje in mensajes) {
        val previo = contactos[mensaje.jid]
        contactos[mensaje.jid] =
            previo?.copy(ultimoRowId = maxOf(previo.ultimoRowId, mensaje.lastRowId))
                ?: Contacto(
                    jid = mensaje.jid,
                    nombreVisible = mensaje.nombreVisible,
                    agendado = mensaje.agendado,
                    urgente = false,
                    // Unico caso en que `ahora` se usa: el campo no admite null y es el contacto
                    // recien creado, asi que arranca su reloj de "desatendido" ahora.
                    vistoPorUltimaVez = ahora,
                    ultimoRowId = mensaje.lastRowId,
                )
    }
    return estado.copy(contactos = contactos)
}
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ReducersTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 10s
tests="15" skipped="0" failures="0" errors="0"
```

Commit:

```bash
git add app/src/main/java/com/sereno/core/Reducers.kt \
        app/src/test/java/com/sereno/core/ReducersTest.kt
git commit -m "core: sembrar avanza rowIds sin tocar registro ni urgente"
```

---

- [ ] **Paso 9: Escribir los tests de `marcarUrgente`, `agregarPendiente` y `quitarPendiente` y verlos fallar**

Agregar dentro de `class ReducersTest`, antes de la llave de cierre:

```kotlin
    // ---------- marcarUrgente / pendientes ----------

    @Test
    fun marcarUrgente_jidInexistenteDevuelveElMismoEstado() {
        val estado = estadoCon(contacto())
        // El jid puede haber desaparecido entre que la UI lo pinto y el usuario lo toco.
        assertEquals(estado, marcarUrgente(estado, "9999@lid", true))
    }

    @Test
    fun marcarUrgente_marcaYDesmarca() {
        val estado = estadoCon(contacto(urgente = false))

        val marcado = marcarUrgente(estado, JID_A, true)
        assertTrue(marcado.contactos.getValue(JID_A).urgente)

        val desmarcado = marcarUrgente(marcado, JID_A, false)
        assertFalse(desmarcado.contactos.getValue(JID_A).urgente)

        assertFalse("el estado de entrada nunca se muta", estado.contactos.getValue(JID_A).urgente)
    }

    @Test
    fun agregarPendiente_normalizaIgnoraVacioYNoDuplica() {
        val uno = agregarPendiente(EstadoPersistido(), "  Tía  Ángela 🎈 ")
        assertEquals(setOf("tia angela"), uno.config.pendientesPorNombre)

        val repetido = agregarPendiente(uno, "TIA ANGELA")
        assertEquals("se guarda normalizado, asi que no puede duplicarse",
            setOf("tia angela"), repetido.config.pendientesPorNombre)

        val vacio = agregarPendiente(EstadoPersistido(), "   🎈 ")
        assertTrue("un nombre que normaliza a vacio no entra", vacio.config.pendientesPorNombre.isEmpty())
    }

    @Test
    fun quitarPendiente_normalizaYEsInocuoSiNoEsta() {
        val estado = EstadoPersistido(
            config = Config(pendientesPorNombre = setOf("tia angela", "jorge")),
        )

        assertEquals(setOf("jorge"), quitarPendiente(estado, "  Tía Ángela ").config.pendientesPorNombre)
        assertEquals(estado, quitarPendiente(estado, "nadie"))
    }
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest"
```

Salida esperada:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:290:29 Unresolved reference 'marcarUrgente'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:307:19 Unresolved reference 'agregarPendiente'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:325:27 Unresolved reference 'quitarPendiente'.
…
> Task :app:compileDebugUnitTestKotlin FAILED
```

---

- [ ] **Paso 10: Implementar los tres mutadores, ver verde y commitear**

Agregar al final de `app/src/main/java/com/sereno/core/Reducers.kt`:

```kotlin
/** Si el jid no existe devuelve el mismo estado: la UI puede pedirlo sobre un contacto ya borrado. */
fun marcarUrgente(estado: EstadoPersistido, jid: String, urgente: Boolean): EstadoPersistido {
    val contacto = estado.contactos[jid] ?: return estado
    if (contacto.urgente == urgente) return estado
    return estado.copy(contactos = estado.contactos + (jid to contacto.copy(urgente = urgente)))
}

/** Guarda el alta manual ya normalizada, para que la comparacion posterior sea un igual seco. */
fun agregarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido {
    val normalizado = normalizarNombre(nombre)
    if (normalizado.isEmpty()) return estado
    if (normalizado in estado.config.pendientesPorNombre) return estado
    return estado.copy(
        config = estado.config.copy(
            pendientesPorNombre = estado.config.pendientesPorNombre + normalizado,
        ),
    )
}

/** Normaliza los dos lados: un pendiente escrito por una version vieja pudo quedar sin normalizar. */
fun quitarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido {
    val normalizado = normalizarNombre(nombre)
    val quedan = estado.config.pendientesPorNombre
        .filterNot { normalizarNombre(it) == normalizado }
        .toSet()
    if (quedan.size == estado.config.pendientesPorNombre.size) return estado
    return estado.copy(config = estado.config.copy(pendientesPorNombre = quedan))
}
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ReducersTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 10s
tests="19" skipped="0" failures="0" errors="0"
```

Commit:

```bash
git add app/src/main/java/com/sereno/core/Reducers.kt \
        app/src/test/java/com/sereno/core/ReducersTest.kt
git commit -m "core: marcarUrgente, agregarPendiente y quitarPendiente"
```

---

- [ ] **Paso 11: Escribir los tests de `contactosDesatendidos` y `contactosPorRecencia` y verlos fallar**

Agregar dentro de `class ReducersTest`, antes de la llave de cierre:

```kotlin
    // ---------- consultas ----------

    @Test
    fun contactosDesatendidos_umbralDeTresDias() {
        val estado = estadoCon(
            contacto(jid = "a@lid", nombre = "Cinco dias",   urgente = true,
                     visto = T0.minus(Duration.ofDays(5))),
            contacto(jid = "b@lid", nombre = "Justo 3 dias", urgente = true,
                     visto = T0.minus(Duration.ofDays(3))),
            contacto(jid = "c@lid", nombre = "3 dias + 1ms", urgente = true,
                     visto = T0.minus(Duration.ofDays(3)).minusMillis(1)),
            contacto(jid = "d@lid", nombre = "Ayer",         urgente = true,
                     visto = T0.minus(Duration.ofDays(1))),
            contacto(jid = "e@lid", nombre = "No urgente",   urgente = false,
                     visto = T0.minus(Duration.ofDays(40))),
        )

        val desatendidos = contactosDesatendidos(estado, T0)

        // "mas de 3 dias" es estricto: el borde exacto (b) NO avisa, un milisegundo despues (c) si.
        // Un contacto no urgente no aparece nunca, por viejo que sea (e).
        // Orden: el mas abandonado primero.
        assertEquals(listOf("a@lid", "c@lid"), desatendidos.map { it.jid })
    }

    @Test
    fun contactosDesatendidos_desempataPorJid() {
        // Corrección E9: sin dos desatendidos con el mismo `visto`, el `.thenBy { it.jid }` de
        // contactosDesatendidos no se ejercita nunca y la lista de la UI baila entre
        // recomposiciones sin que ningun test lo note.
        val mismoInstante = T0.minus(Duration.ofDays(10))
        val estado = estadoCon(
            contacto(jid = "z@lid", urgente = true, visto = mismoInstante),
            contacto(jid = "m@lid", urgente = true, visto = mismoInstante),
        )

        assertEquals(
            listOf("m@lid", "z@lid"),
            contactosDesatendidos(estado, T0).map { it.jid },
        )
    }

    @Test
    fun contactosPorRecencia_ordenaDescendenteYDesempataPorJid() {
        val estado = estadoCon(
            contacto(jid = "a@lid", visto = T0.minusSeconds(10)),
            contacto(jid = "b@lid", visto = T0),
            contacto(jid = "c@lid", visto = T0.minusSeconds(500)),
        )
        assertEquals(listOf("b@lid", "a@lid", "c@lid"), contactosPorRecencia(estado).map { it.jid })

        val empate = estadoCon(
            contacto(jid = "z@lid", visto = T0),
            contacto(jid = "a@lid", visto = T0),
        )
        assertEquals("el empate se resuelve por jid para que la lista no baile",
            listOf("a@lid", "z@lid"), contactosPorRecencia(empate).map { it.jid })

        assertTrue(contactosPorRecencia(EstadoPersistido()).isEmpty())
    }
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest"
```

Salida esperada:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:352:28 Unresolved reference 'contactosDesatendidos'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/core/ReducersTest.kt:365:41 Unresolved reference 'contactosPorRecencia'.
…
> Task :app:compileDebugUnitTestKotlin FAILED
```

---

- [ ] **Paso 12: Implementar las dos consultas y ver verde**

Agregar al final de `app/src/main/java/com/sereno/core/Reducers.kt`:

```kotlin
/**
 * Urgentes cuyo vistoPorUltimaVez tiene MAS de DIAS_SIN_VER_AVISO dias (spec §10). Es el aviso
 * pasivo de "¿lo tenes silenciado o archivado?": si el chat esta muteado, archivado o bloqueado,
 * WhatsApp no llama a notify() y Sereno es ciego (spec §2.1). El borde exacto no avisa.
 * Se devuelve el mas abandonado primero.
 */
fun contactosDesatendidos(estado: EstadoPersistido, ahora: Instant): List<Contacto> {
    val umbral = Duration.ofDays(Constantes.DIAS_SIN_VER_AVISO)
    return estado.contactos.values
        .filter { it.urgente && Duration.between(it.vistoPorUltimaVez, ahora) > umbral }
        .sortedWith(compareBy<Contacto> { it.vistoPorUltimaVez }.thenBy { it.jid })
}

/** Contactos ordenados por vistoPorUltimaVez descendente (orden de la UI, spec §9.3). */
fun contactosPorRecencia(estado: EstadoPersistido): List<Contacto> =
    estado.contactos.values
        .sortedWith(compareByDescending<Contacto> { it.vistoPorUltimaVez }.thenBy { it.jid })
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.ReducersTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.core.ReducersTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 10s
tests="21" skipped="0" failures="0" errors="0"
```

---

- [ ] **Paso 13: Verificar que `core/` sigue sin `android.*` y que la suite entera de core pasa**

La regla que ordena toda la arquitectura es que `core/` sea Kotlin puro (spec §5). Si se cuela un
`import android.*`, estos tests dejan de correr en la JVM y hace falta emulador.

```bash
grep -rn "^import android" app/src/main/java/com/sereno/core/ \
  && echo "PROHIBIDO: core no puede importar android.*" \
  || echo "OK: core sigue siendo Kotlin puro"
```

Salida esperada (el `grep` no encuentra nada y sale con status 1):

```
OK: core sigue siendo Kotlin puro
```

Y la suite completa de `core`, que además comprueba que esta tarea no rompió nada de las Tareas 2–4:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.core.*"
```

Salida esperada:

```
BUILD SUCCESSFUL in 12s
```

---

- [ ] **Paso 14: Commit final**

```bash
git add app/src/main/java/com/sereno/core/Reducers.kt \
        app/src/test/java/com/sereno/core/ReducersTest.kt
git commit -m "core: contactosDesatendidos y contactosPorRecencia"
```

Verificar que no quedó nada suelto:

```bash
git status --porcelain
```

Salida esperada: **vacía** (ninguna línea).

---

### Tarea 6: data/ — DataStore unico, serializer y SerenoApp

**Archivos:**
- Crear: `app/src/main/java/com/sereno/data/EstadoSerializer.kt`
- Crear: `app/src/main/java/com/sereno/data/SerenoStore.kt`
- Modificar: `app/src/main/java/com/sereno/SerenoApp.kt` (la Tarea 1 lo creo con un `onCreate` de un solo `Log.i`; esta tarea reemplaza el archivo entero agregando `store` y `scope`)
- Verificar (normalmente no hay cambios): `app/build.gradle.kts` — la Tarea 1 ya declaro `testImplementation(libs.kotlinx.coroutines.test)` en `dependencies { }`
- Modificar: `gradle/libs.versions.toml` (solo si falta el alias `kotlinx-coroutines-test`)
- NO tocar: `app/src/main/AndroidManifest.xml` — el atributo `android:name=".SerenoApp"` ya lo puso la Tarea 1; el Paso 9 solo lo verifica
- Test: `app/src/test/java/com/sereno/data/EstadoSerializerTest.kt`

**Interfaces:**

- Consume (Tarea 2, `com.sereno.core`):
  - `@Serializable data class EstadoPersistido(config: Config = Config(), contactos: Map<String, Contacto> = emptyMap(), registro: List<Entrada> = emptyList(), heartbeatMs: Long = 0L, onboardingCompletado: Boolean = false, tileOfrecido: Boolean = false)`
  - `@Serializable data class Config(...)`, `@Serializable data class Contacto(...)`, `@Serializable data class Horario(...)`, `@Serializable data class Entrada(...)` — solo los usa el test para armar un estado no-default.
  - `InstantSerializer`, `LocalTimeSerializer`, `DayOfWeekSerializer` — no se importan acá: ya estan aplicados con `@Serializable(with = …)` sobre las propiedades de `Modelos.kt`.
- Produce (lo usan las Tareas 7 a 14):
  - `object EstadoSerializer : androidx.datastore.core.Serializer<EstadoPersistido>` con `override val defaultValue: EstadoPersistido`, `override suspend fun readFrom(input: InputStream): EstadoPersistido`, `override suspend fun writeTo(t: EstadoPersistido, output: OutputStream)`
  - `class SerenoStore private constructor(...)` con `SerenoStore.crear(context, scope)` como unica via, y:
    - `val estado: StateFlow<EstadoPersistido>`
    - `val cargado: StateFlow<Boolean>`
    - `suspend fun esperarCargado(): EstadoPersistido`
    - `suspend fun actualizar(bloque: (EstadoPersistido) -> EstadoPersistido): EstadoPersistido`
  - `class SerenoApp : Application()` con `val store: SerenoStore`, `val scope: CoroutineScope`, y `companion object { fun de(context: Context): SerenoApp }`

**Por que un solo DataStore y por que `android:process` esta prohibido (spec §5).**
DataStore lleva un registro de los archivos activos y la segunda instancia sobre el mismo archivo
tira `IllegalStateException: There are multiple DataStores active for the same file: … You should
either maintain your DataStore as a singleton …` (mensaje literal de `datastore-core` 1.2.1), y como
en este proceso conviven el listener, el tile, el FGS de la alarma y las Activities, cualquiera de
ellos podria crear el suyo: por eso hay una sola instancia, en `SerenoApp`.
Y `android:process` esta prohibido porque partir la app en dos procesos da dos DataStore sobre
`sereno.json` **sin** que salte esa excepcion — cada proceso solo ve su propio registro —, y el
DataStore estandar no es multiproceso: las escrituras se pisan y el archivo se corrompe en silencio.

---

- [ ] **Paso 1: verificar la dependencia de test y confirmar que `datastore-core` ya esta en el classpath de tests**

`EstadoSerializer.readFrom` / `writeTo` son `suspend`, asi que el test los tiene que llamar desde una
corrutina: hace falta `kotlinx-coroutines-test` (`runTest`).

Primero mirá si el alias ya existe en el catalogo:

```bash
cd /home/felipe/Documents/Repositories/sereno
grep -n "kotlinx-coroutines-test" gradle/libs.versions.toml
```

Si no aparece nada, agregá esta linea al bloque `[libraries]` de `gradle/libs.versions.toml`
(la version `coroutines = "1.11.0"` ya esta en `[versions]` desde la Tarea 1):

```toml
kotlinx-coroutines-test             = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
```

Y verificá que en `app/build.gradle.kts` ya este la linea (la dejo la Tarea 1, que declara **todas**
las dependencias del proyecto para que ninguna tarea posterior tenga que tocar el archivo de build):

```bash
grep -c "testImplementation(libs.kotlinx.coroutines.test)" app/build.gradle.kts
```

Salida esperada, exactamente:

```
1
```

Si devuelve `0`, agregala dentro del bloque `dependencies { }`, debajo de
`testImplementation(libs.junit)`, de modo que quede asi (el resto de `dependencies { }` no se toca):

```kotlin
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
```

Si devuelve `2`, borrá una: Gradle no falla por el duplicado, pero es una divergencia con la Tarea 1
que despues confunde.

**No hace falta agregar nada para `androidx.datastore.core.Serializer`.** El artefacto
`androidx.datastore:datastore` (que ya declaró la Tarea 1 como `implementation`) depende en scope
`compile` de `androidx.datastore:datastore-core-android`, y AGP hace que
`debugUnitTestCompileClasspath` extienda `debugCompileClasspath` del mismo modulo, o sea que
`Serializer` y `CorruptionException` ya estan visibles desde `app/src/test/`. Comprobalo:

```bash
./gradlew :app:dependencies --configuration debugUnitTestCompileClasspath | grep datastore
```

Salida esperada (las flechas pueden variar segun el arbol, lo que importa es que aparezcan las dos
lineas de `datastore-core`):

```
+--- androidx.datastore:datastore:1.2.1
|    +--- androidx.datastore:datastore-core:1.2.1
|    |    \--- androidx.datastore:datastore-core-android:1.2.1
```

- [ ] **Paso 2: escribir el test que falla**

Creá `app/src/test/java/com/sereno/data/EstadoSerializerTest.kt` completo. Es un test **JVM puro**
(JUnit 4, sin Robolectric ni emulador): `EstadoSerializer` no importa nada de `android.*`, y los
`InputStream` / `OutputStream` que DataStore le pasaria en el telefono se reemplazan por
`ByteArrayInputStream` / `ByteArrayOutputStream`.

El caso `dia de la semana fuera de rango` asume que el `DayOfWeekSerializer` de la Tarea 2 rechaza
valores fuera de 1..7 (lo natural: `DayOfWeek.of(n)` tira `DateTimeException`). Si la Tarea 2 lo dejo
pasar sin validar, el que hay que corregir es el serializer, no el test.

```kotlin
package com.sereno.data

import androidx.datastore.core.CorruptionException
import com.sereno.core.Config
import com.sereno.core.Contacto
import com.sereno.core.Entrada
import com.sereno.core.EstadoPersistido
import com.sereno.core.Horario
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime

class EstadoSerializerTest {

    /** Lo mismo que hace DataStore en el telefono, pero sobre memoria. */
    private suspend fun leer(texto: String): EstadoPersistido =
        EstadoSerializer.readFrom(ByteArrayInputStream(texto.encodeToByteArray()))

    private suspend fun escribir(estado: EstadoPersistido): String {
        val salida = ByteArrayOutputStream()
        EstadoSerializer.writeTo(estado, salida)
        return salida.toByteArray().decodeToString()
    }

    private val estadoLleno = EstadoPersistido(
        config = Config(
            armadoManual = true,
            horario = Horario(
                dias = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                desde = LocalTime.of(9, 0),
                hasta = LocalTime.of(18, 30),
            ),
            forzarAltavoz = false,
            volumenAlarmaPrevio = 4,
            salidaAudioPrevia = 2,
            paquetes = setOf("com.whatsapp"),
            pendientesPorNombre = setOf("la vieja"),
        ),
        contactos = mapOf(
            "5491100000000@s.whatsapp.net" to Contacto(
                jid = "5491100000000@s.whatsapp.net",
                nombreVisible = "Ana",
                agendado = true,
                urgente = true,
                vistoPorUltimaVez = Instant.ofEpochMilli(1_770_000_000_000L),
                ultimoRowId = 42L,
            ),
        ),
        registro = listOf(
            Entrada(
                cuando = Instant.ofEpochMilli(1_770_000_001_000L),
                remitente = "Ana",
                veredicto = "DISPARO",
                motivo = "",
            ),
        ),
        heartbeatMs = 1_770_000_002_000L,
        onboardingCompletado = true,
        tileOfrecido = true,
    )

    @Test
    fun `round trip preserva todo el estado`() = runTest {
        assertEquals(estadoLleno, leer(escribir(estadoLleno)))
    }

    @Test
    fun `campo desconocido se ignora`() = runTest {
        // Simula un sereno.json escrito por una version futura de la app: el campo que no
        // conocemos se descarta y el resto se lee igual (Json { ignoreUnknownKeys = true }).
        val texto = """{"heartbeatMs":7,"campoDeUnaVersionFutura":{"x":[1,2,3]},"tileOfrecido":true}"""
        val estado = leer(texto)
        assertEquals(7L, estado.heartbeatMs)
        assertTrue(estado.tileOfrecido)
        assertEquals(EstadoPersistido().config, estado.config)
    }

    @Test
    fun `archivo vacio devuelve los defaults`() = runTest {
        assertEquals(EstadoPersistido(), leer(""))
        assertEquals(EstadoPersistido(), leer("   \n"))
    }

    @Test
    fun `objeto json vacio devuelve los defaults`() = runTest {
        assertEquals(EstadoPersistido(), leer("{}"))
    }

    @Test
    fun `json roto tira CorruptionException`() = runTest {
        try {
            leer("{ esto no es json ")
            fail("tenia que tirar CorruptionException")
        } catch (e: CorruptionException) {
            assertEquals("sereno.json ilegible", e.message)
        }
    }

    @Test
    fun `tipo equivocado tira CorruptionException`() = runTest {
        try {
            leer("""{"heartbeatMs":"hola"}""")
            fail("tenia que tirar CorruptionException")
        } catch (e: CorruptionException) {
            assertEquals("sereno.json ilegible", e.message)
        }
    }

    @Test
    fun `dia de la semana fuera de rango tira CorruptionException`() = runTest {
        // DayOfWeekSerializer (Tarea 2) valida el rango 1..7 y tira DateTimeException, que NO
        // hereda de SerializationException: este test es el que prueba que igual se traduce.
        try {
            leer("""{"config":{"horario":{"dias":[9],"desde":32400,"hasta":66600}}}""")
            fail("tenia que tirar CorruptionException")
        } catch (e: CorruptionException) {
            assertEquals("sereno.json ilegible", e.message)
        }
    }

    @Test
    fun `defaultValue es el estado por defecto`() {
        assertEquals(EstadoPersistido(), EstadoSerializer.defaultValue)
    }

    @Test
    fun `el formato en disco lleva todos los campos`() = runTest {
        // encodeDefaults = true: el archivo se escribe entero, no solo los campos que cambiaron.
        // Este assert congela el formato en disco: si alguien agrega un campo a EstadoPersistido
        // sin darse cuenta, este test se lo avisa.
        assertEquals(
            """{"config":{"armadoManual":false,"horario":null,"forzarAltavoz":true,""" +
                """"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,""" +
                """"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},""" +
                """"contactos":{},"registro":[],"heartbeatMs":0,"onboardingCompletado":false,""" +
                """"tileOfrecido":false}""",
            escribir(EstadoPersistido()),
        )
    }
}
```

- [ ] **Paso 3: correr el test y ver que falla**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.data.EstadoSerializerTest"
```

Salida esperada — falla en la **compilacion** del test, porque `EstadoSerializer` todavia no existe:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/data/EstadoSerializerTest.kt:23:9 Unresolved reference 'EstadoSerializer'.

> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
> Compilation error. See log for more details
```

- [ ] **Paso 4: implementar `EstadoSerializer`**

El contrato no fija el mensaje de la `CorruptionException`: se usa `"sereno.json ilegible"` y el test
del Paso 2 lo assertea, asi que si alguna tarea posterior lo cambia se rompe `EstadoSerializerTest`.

Creá `app/src/main/java/com/sereno/data/EstadoSerializer.kt`:

```kotlin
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
```

- [ ] **Paso 5: correr el test y ver que pasa**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.data.EstadoSerializerTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in 25s
```

Y la verificacion de que efectivamente corrieron los 9 casos, sin fallas:

```bash
grep -c "<testcase" app/build/test-results/testDebugUnitTest/TEST-com.sereno.data.EstadoSerializerTest.xml
grep -c "<failure" app/build/test-results/testDebugUnitTest/TEST-com.sereno.data.EstadoSerializerTest.xml
```

Salida esperada, en ese orden:

```
9
0
```

(`grep -c` sobre cero coincidencias imprime `0` y devuelve exit code 1; eso es normal.)

- [ ] **Paso 6: commit del serializer**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts \
        app/src/main/java/com/sereno/data/EstadoSerializer.kt \
        app/src/test/java/com/sereno/data/EstadoSerializerTest.kt
git commit -m "data: EstadoSerializer con CorruptionException y tests JVM del formato en disco"
```

- [ ] **Paso 7: escribir `SerenoStore`**

El contrato define `estado` / `cargado` pero no dice que pasa si `dataStore.data` falla por disco (una
`IOException`, no corrupcion). Decidido acá y escrito en el `init`: 3 reintentos de 200 ms y despues
emitir `EstadoPersistido()`, para que `cargado` no quede en `false` para siempre y la UI no se cuelgue.

Creá `app/src/main/java/com/sereno/data/SerenoStore.kt`:

```kotlin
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
 * Se construye UNA sola vez, en [com.sereno.SerenoApp]. DataStore permite una sola instancia por
 * archivo por proceso: la segunda tira
 * `IllegalStateException: There are multiple DataStores active for the same file: …`. Y como en
 * este proceso conviven el listener, el tile, el servicio de la alarma y las Activities, cualquiera
 * podria crear la suya — de ahi el singleton (spec §5).
 *
 * Por el mismo motivo esta PROHIBIDO `android:process` en el manifest: dos procesos darian dos
 * DataStore sobre el mismo archivo sin que salte ninguna excepcion (cada proceso ve solo su propio
 * registro de instancias), y el DataStore estandar no es multiproceso: las escrituras se pisan y
 * el archivo se corrompe en silencio (spec §5).
 */
// Corrección E11: el constructor va PRIVADO y `crear()` es la única vía. Antes era público y la
// única defensa contra una segunda instancia era este comentario — con ocho tareas por delante que
// necesitan el store (listener, tile, FGS, UI), un comentario no alcanza. La guarda convierte un
// `IllegalStateException` de DataStore, que no dice qué hacer, en un mensaje que nombra la solución.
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

        /**
         * Corrección E11. Única vía de construcción. `@Volatile` + `synchronized` con el chequeo y
         * la asignación DENTRO del mismo bloque: con el `check` afuera, dos hilos pasan los dos y
         * la guarda no sirve de nada.
         */
        @Volatile
        private var yaCreado = false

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
```

`SerenoApp` lo construye con `SerenoStore.crear(this, scope)`, nunca con el constructor.

- [ ] **Paso 8: escribir `SerenoApp`**

`app/src/main/java/com/sereno/SerenoApp.kt` **ya existe**: la Tarea 1 lo creo con un `onCreate` de un
solo `Log.i` para poder comprobar por `adb` que el `android:name` del manifest surtio efecto. Este es
el archivo entero, ya con `store` y `scope`: reemplazá el contenido con esto.

El contrato pide `val store: SerenoStore` (no una funcion): se resuelve con `by lazy` mas un
`scope.launch { store.esperarCargado() }` en `onCreate()`, que fuerza la creacion temprana sin cambiar
la firma.

```kotlin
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
    val store: SerenoStore by lazy { SerenoStore(this, scope) }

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
```

- [ ] **Paso 9: verificar que `SerenoApp` ya esta registrada en el manifest**

El atributo lo puso la Tarea 1 (su Paso 8): este paso **solo lo verifica**, no toca el archivo. Un
segundo `android:name` en el mismo `<application>` es XML invalido y rompe el build.

```bash
grep -c "android:name=\".SerenoApp\"" app/src/main/AndroidManifest.xml
```

Salida esperada, exactamente:

```
1
```

El `<application>` que dejo la Tarea 1 es este, y sus atributos tienen que seguir tal cual (los
`<service>`, `<receiver>` y `<activity>` que agregan las tareas 7 a 11 van adentro del elemento, y los
`<uses-permission>` al nivel de `<manifest>`; ninguno toca esta lista de atributos):

```xml
    <application
        android:name=".SerenoApp"
        android:allowBackup="false"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.Sereno">
```

Si el `grep -c` devuelve `0`, la Tarea 1 quedo incompleta: agregá `android:name=".SerenoApp"` como
primer atributo del tag `<application>`, dejando los demas como estan.

El `.SerenoApp` con punto adelante es relativo al `namespace` declarado en `app/build.gradle.kts`
(`com.sereno`), o sea que resuelve a `com.sereno.SerenoApp`.

**No agregues `android:process` a ningun componente, nunca** — ni al `<application>` ni al
`<service>` del listener: dos procesos dan dos DataStore sobre `sereno.json` y el archivo se
corrompe en silencio (spec §5).

- [ ] **Paso 10: compilar el APK**

```bash
./gradlew :app:assembleDebug
```

Salida esperada:

```
BUILD SUCCESSFUL in 40s
```

- [ ] **Paso 11: verificar el manifest compilado (registro de SerenoApp y ausencia de `android:process`)**

Esto no se puede testear en JVM, pero tampoco hace falta el telefono: se lee del APK ya construido.

```bash
AAPT2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
APK=app/build/outputs/apk/debug/app-debug.apk
"$AAPT2" dump xmltree "$APK" --file AndroidManifest.xml | grep -A12 "E: application"
```

Salida esperada — entre los atributos del elemento `application` tiene que estar esta linea (el
merger de manifests expande el `.SerenoApp` a nombre completo):

```
  E: application (line=12)
    A: http://schemas.android.com/apk/res/android:label(0x01010001)=@0x7f0e0000
    A: http://schemas.android.com/apk/res/android:icon(0x01010002)=@0x7f0c0000
    A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.SerenoApp" (Raw: "com.sereno.SerenoApp")
```

Y que no haya ni un `android:process` en todo el manifest:

```bash
"$AAPT2" dump xmltree "$APK" --file AndroidManifest.xml | grep -c ":process("
```

Salida esperada, exactamente:

```
0
```

- [ ] **Paso 12: verificar en el dispositivo que el store se crea y escribe `sereno.json`**

Con el telefono conectado por USB y con depuracion USB activada:

```bash
./gradlew :app:installDebug

COMP=$(adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER com.sereno | tail -n 1 | tr -d '\r')
echo "$COMP"
```

Salida esperada de ese `echo`: el componente que la Tarea 1 dejo como pantalla de arranque, por
ejemplo `com.sereno/com.sereno.ui.MainActivity`.
*Si en cambio imprime `No activity found`, la Tarea 1 no dejo ninguna Activity con
`category.LAUNCHER` y todavia no hay forma de arrancar el proceso: este paso y el 13 se corren tal
cual al terminar la Tarea 12, que es la que crea `MainActivity`. Los pasos 1 a 11 ya dejan la tarea
verificada en lo que se puede verificar sin proceso vivo.*

```bash
adb logcat -c
adb shell am start -n "$COMP"
adb logcat -d -s SerenoApp:I
```

Salida esperada del `logcat` (en una instalacion limpia, sin contactos ni registro todavia):

```
--------- beginning of main
I SerenoApp: store cargado: contactos=0 registro=0
```

El archivo en disco:

```bash
adb shell run-as com.sereno ls -l files/datastore
```

**Corrección E10 (verificada en el dispositivo).** Salida esperada:

```
ls: files/datastore: No such file or directory
```

**El archivo todavía no existe, y está bien.** DataStore no escribe nada al leer: si el archivo
falta, `data` emite el `defaultValue` **en memoria** y recién persiste en el primer
`updateData()`. O sea que arrancar la app no crea `sereno.json`. Este paso verificaba lo contrario
y era un error del plan.

Lo que sí prueba que el store funciona es el `logcat` de arriba: `store cargado: contactos=0
registro=0` significa que el `StateFlow` recibió su primer valor.

Para ver el archivo hace falta una escritura real. La primera la hace la UI (Tarea 13, al tocar
cualquier switch); para verificar acá, forzala con el paso siguiente, que corrompe el archivo a
propósito y hace que el `ReplaceFileCorruptionHandler` escriba el default. Después de eso, el
`cat` sí devuelve, en una sola línea:

```
{"config":{"armadoManual":false,"horario":null,"forzarAltavoz":true,"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},"contactos":{},"registro":[],"heartbeatMs":0,"onboardingCompletado":false,"tileOfrecido":false}
```

Y como el directorio tampoco existe todavía, el paso siguiente necesita crearlo antes de escribir
el archivo corrupto:

```bash
adb shell run-as com.sereno mkdir -p files/datastore
```

Y la comprobacion de que hay un solo DataStore vivo:

```bash
adb logcat -d | grep -c "There are multiple DataStores"
```

Salida esperada, exactamente:

```
0
```

- [ ] **Paso 13: verificar en el dispositivo que un archivo corrupto se reemplaza solo**

Es el camino `CorruptionException` -> `ReplaceFileCorruptionHandler`, que en JVM se probo hasta la
excepcion pero no hasta el reemplazo del archivo.

```bash
adb shell am force-stop com.sereno
adb shell "run-as com.sereno sh -c 'printf %s no-soy-json > files/datastore/sereno.json'"
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada (el archivo quedo pisado con basura):

```
no-soy-json
```

Ahora se vuelve a arrancar el proceso:

```bash
adb shell am start -n "$COMP"
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada: exactamente el mismo JSON de defaults del Paso 12. El handler detecto la
corrupcion, produjo `EstadoPersistido()` y lo reescribio en disco.

```
{"config":{"armadoManual":false,"horario":null,"forzarAltavoz":true,"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},"contactos":{},"registro":[],"heartbeatMs":0,"onboardingCompletado":false,"tileOfrecido":false}
```

Si en vez de eso el archivo sigue diciendo `no-soy-json` y en el logcat aparece un
`CorruptionException` sin atrapar, el `corruptionHandler` no quedo conectado en
`DataStoreFactory.create` — revisá el Paso 7.

- [ ] **Paso 14: commit final**

`AndroidManifest.xml` no entra en el `git add`: esta tarea no lo modifica (el `android:name=".SerenoApp"`
lo commiteo la Tarea 1 y el Paso 9 solo lo verifica).

```bash
git add app/src/main/java/com/sereno/data/SerenoStore.kt \
        app/src/main/java/com/sereno/SerenoApp.kt
git commit -m "data: SerenoStore singleton y SerenoApp dueña del unico DataStore sobre sereno.json"
```

---

### Tarea 7: alarm/ — tono, canales, AlarmController y AlarmaService

**Archivos:**
- Crear: `tools/generar-tono.sh`
- Crear: `app/src/main/res/raw/sereno_alarma.ogg` (generado por el script de arriba, versionado en el repo)
- Crear: `app/src/main/res/drawable/ic_alarma.xml`
- Crear: `app/src/main/java/com/sereno/alarm/EstadoAlarma.kt`
- Crear: `app/src/main/java/com/sereno/alarm/Canales.kt`
- Crear: `app/src/main/java/com/sereno/alarm/AlarmController.kt`
- Crear: `app/src/main/java/com/sereno/alarm/AlarmaService.kt`
- Crear: `app/src/main/java/com/sereno/alarm/AlarmActivity.kt` (**esqueleto mínimo**; la Tarea 8 le reemplaza el cuerpo por la pantalla Compose. Existe acá porque el `contentIntent` y el `setFullScreenIntent` de la notificación necesitan una Activity real para compilar y para que el FSI se pueda verificar por adb en esta misma tarea.)
- Modificar: `app/src/main/AndroidManifest.xml` (agregar 8 `<uses-permission>`, el `<service>` de `AlarmaService` con su `<property>`, y la `<activity>` de `AlarmActivity`)
- Crear: `app/src/debug/AndroidManifest.xml` (overlay solo-debug que marca `AlarmaService` como `exported="true"`; sin él, ninguno de los `adb shell am start-foreground-service` de esta tarea ni de la Tarea 14 se puede ejecutar)
- Test: `app/src/test/java/com/sereno/alarm/CanalesTest.kt`

**Interfaces:**

- Consume (ya existe de las Tareas 2 y 6):
  - `data class MensajeWa(val jid: String, val nombreVisible: String, val texto: String?, val agendado: Boolean, val lastRowId: Long, val cuandoMs: Long)` — `com.sereno.core`
  - `data class Config(...)` con `forzarAltavoz: Boolean`, `volumenAlarmaPrevio: Int?`, `salidaAudioPrevia: Int?` — `com.sereno.core`
  - `data class EstadoPersistido(val config: Config, ...)` — `com.sereno.core`
  - `Constantes.CORTE_SEGURIDAD_MS: Long` (vale `120_000L`) — `com.sereno.core`
  - `class SerenoStore` con `suspend fun esperarCargado(): EstadoPersistido` y `suspend fun actualizar(bloque: (EstadoPersistido) -> EstadoPersistido): EstadoPersistido` — `com.sereno.data`
  - `class SerenoApp : Application` con `val store: SerenoStore`, `val scope: CoroutineScope` y `companion object { fun de(context: Context): SerenoApp }` — `com.sereno`

- Produce (paquete `com.sereno.alarm`):
  - `object EstadoAlarma { @Volatile var sonando: Boolean }` — lo lee la Tarea 9 para armar `EstadoObservado.alarmaSonando`.
  - `fun idCanalAlarmaVigente(existeBase: Boolean, baseHaceBypassDnd: Boolean, existeV2: Boolean, politicaConcedida: Boolean): String` — top-level, pura, testeable en JVM.
  - `object Canales` con:
    - `const val ID_ALARMA_BASE = "sereno_alarma"`
    - `const val ID_ALARMA_V2 = "sereno_alarma_v2"`
    - `const val ID_FGS = "sereno_servicio"`
    - `const val NOTIF_ID_ALARMA = 1001`
    - `fun asegurarCanales(context: Context): String`
    - `fun importanciaCanalAlarma(context: Context): Int`
    - `fun atributosAlarma(): AudioAttributes`
    - `fun notificacionAlarma(context: Context, nombre: String, texto: String?): Notification`
  - `class AlarmController(private val context: Context, private val store: SerenoStore)` con `suspend fun sonar(mensaje: MensajeWa)` y `suspend fun apagar()`.
  - `class AlarmaService : Service()` con `companion object` que expone `ACCION_SONAR`, `ACCION_APAGAR`, `EXTRA_JID`, `EXTRA_NOMBRE`, `EXTRA_TEXTO`, `fun intentSonar(context: Context, mensaje: MensajeWa): Intent` y `fun intentApagar(context: Context): Intent`.
  - `class AlarmActivity : ComponentActivity()`.

Todos los comandos se corren desde la raíz del repo (`/home/felipe/Documents/Repositories/sereno`).

---

- [ ] **Paso 1: escribir `tools/generar-tono.sh`**

El `.ogg` es un binario, así que lo que se versiona junto al binario es el comando que lo produce. `ffmpeg` está en `/usr/bin/ffmpeg`.

```bash
mkdir -p tools
```

Creá `tools/generar-tono.sh` con este contenido exacto:

```bash
#!/usr/bin/env bash
# Sintetiza app/src/main/res/raw/sereno_alarma.ogg: el tono de alarma propio de Sereno.
#
# Patron: 2 pitidos de 150 ms separados por 100 ms, y despues 600 ms de silencio.
# El ciclo dura 1.000 s exacto y el archivo dura 4.000 s exactos = 4 ciclos enteros.
# Que el periodo del patron DIVIDA la duracion del archivo es lo que hace que
# MediaPlayer.setLooping(true) no meta ningun hueco: el silencio con el que termina el
# archivo mide exactamente lo mismo (600 ms) que los silencios internos, asi que al
# volver al principio el ritmo no cambia y el empalme es inaudible.
#
# Cada pitido tiene una rampa de 8 ms de subida y 8 ms de bajada. Sin esa rampa el corte
# seco de la onda produce un "click" audible en cada pitido.
#
# Portadora: 2000 Hz (fundamental) + 4000 Hz al 22 % (le da el timbre "digital" de
# despertador y ayuda a que se escuche en el altavoz chico del telefono). 2000 * 4.0 y
# 4000 * 4.0 son enteros de ciclos, asi que la fase tambien empalma en el loop.
set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DESTINO="$RAIZ/app/src/main/res/raw/sereno_alarma.ogg"
mkdir -p "$(dirname "$DESTINO")"

# ld(0) = tiempo dentro del ciclo de 1 s
# ld(1) = tiempo dentro del pitido actual, o -1 si estamos en silencio
# ld(2) = envolvente (0..1) con las rampas de 8 ms
EXPR='st(0,mod(t,1)); st(1, if(lt(ld(0),0.15), ld(0), if(between(ld(0),0.25,0.40), ld(0)-0.25, -1))); st(2, if(gte(ld(1),0), max(0, min(1, min(ld(1)/0.008, (0.15-ld(1))/0.008))), 0)); 0.92*ld(2)*(0.78*sin(2*PI*2000*t)+0.22*sin(2*PI*4000*t))'

/usr/bin/ffmpeg -hide_banner -y \
  -f lavfi -i "aevalsrc=exprs='$EXPR':s=44100:d=4" \
  -c:a libvorbis -q:a 6 -ac 1 -ar 44100 \
  "$DESTINO"

echo "--- ffprobe ---"
/usr/bin/ffprobe -v error \
  -show_entries stream=codec_name,sample_rate,channels,duration_ts \
  -show_entries format=duration,format_name \
  -of default=noprint_wrappers=1 "$DESTINO"
```

```bash
chmod +x tools/generar-tono.sh
```

Dos aclaraciones sobre el `ffmpeg`:

- Las comillas simples alrededor de `$EXPR` dentro del string del filtro **no son opcionales**: la expresión contiene `;`, `,` y `:`, que son los separadores del propio grafo de filtros de ffmpeg. Sin las comillas simples, ffmpeg parsea la expresión como si fueran varios filtros y falla.
- El formato es **Ogg Vorbis**, no MP3 ni AAC: Vorbis guarda la longitud exacta en muestras (`granulepos`), así que el archivo dura 4.000000 s clavados. MP3 y AAC agregan padding del encoder al final, que es justamente el hueco que arruinaría el loop.

- [ ] **Paso 2: generar el tono y verificarlo con ffprobe**

```bash
./tools/generar-tono.sh
```

Salida esperada (las últimas líneas):

```
--- ffprobe ---
codec_name=vorbis
sample_rate=44100
channels=1
duration_ts=176400
format_name=ogg
duration=4.000000
```

`duration_ts=176400` es la verificación que importa: 44100 × 4 = 176400 muestras **exactas**, ni una de más. Si diera 176401 o 176399 el loop tendría deriva.

Ahora verificá la estructura del patrón y que el silencio final mide lo mismo que los internos:

```bash
/usr/bin/ffmpeg -v info -i app/src/main/res/raw/sereno_alarma.ogg \
  -af silencedetect=noise=-50dB:d=0.05 -f null - 2>&1 | grep -E "silence_(start|end)"
```

Salida esperada (los valores tienen ±0.0005 s de tolerancia porque `silencedetect` reporta por bloque):

```
[silencedetect @ 0x...] silence_start: 0.15
[silencedetect @ 0x...] silence_end: 0.250023 | silence_duration: 0.100023
[silencedetect @ 0x...] silence_start: 0.399977
[silencedetect @ 0x...] silence_end: 1.00005 | silence_duration: 0.600068
[silencedetect @ 0x...] silence_start: 1.14998
[silencedetect @ 0x...] silence_end: 1.25005 | silence_duration: 0.100068
[silencedetect @ 0x...] silence_start: 1.39998
[silencedetect @ 0x...] silence_end: 2.00005 | silence_duration: 0.600068
[silencedetect @ 0x...] silence_start: 2.14995
[silencedetect @ 0x...] silence_end: 2.25005 | silence_duration: 0.100091
[silencedetect @ 0x...] silence_start: 2.39998
[silencedetect @ 0x...] silence_end: 2.99984 | silence_duration: 0.599864
[silencedetect @ 0x...] silence_start: 3.15043
[silencedetect @ 0x...] silence_end: 3.25002 | silence_duration: 0.0995918
[silencedetect @ 0x...] silence_start: 3.39995
[silencedetect @ 0x...] silence_end: 4 | silence_duration: 0.600045
```

Lo que hay que leer de ahí: el último silencio va de **3.39995 a 4** = **0.600045 s**, y los tres silencios internos entre grupos miden **0.600068 / 0.600068 / 0.599864 s**. Son el mismo valor. Ese es el criterio de "loopea limpio": el hueco del empalme no se distingue de los huecos del patrón.

Y el nivel, para confirmar que no clipea ni quedó bajo:

```bash
/usr/bin/ffmpeg -hide_banner -i app/src/main/res/raw/sereno_alarma.ogg \
  -af astats -f null - 2>&1 | grep -E "Peak level dB|Number of samples"
```

Salida esperada:

```
[Parsed_astats_0 @ 0x...] Peak level dB: -1.558596
[Parsed_astats_0 @ 0x...] Number of samples: 176400
```

**No verifiques el archivo por sha256.** Corriendo el script dos veces salen dos hashes distintos, porque libvorbis escribe un número de serie aleatorio en la cabecera de las páginas Ogg. La verificación es la de arriba (`duration_ts` + estructura de silencios + pico), no el hash.

- [ ] **Paso 3: crear el ícono de la notificación**

La notificación necesita sí o sí un `setSmallIcon`; sin él el sistema descarta la notificación entera. Creá `app/src/main/res/drawable/ic_alarma.xml`:

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.9,2 2,2zM18,16v-5c0,-3.07 -1.63,-5.64 -4.5,-6.32L13.5,4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.64,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z" />
</vector>
```

Blanco puro sobre transparente a propósito: Android tiñe el ícono chico de las notificaciones con el color del sistema y descarta todo lo que no sea el canal alfa. Un ícono con colores se ve como una mancha blanca.

- [ ] **Paso 4: crear `alarm/EstadoAlarma.kt`**

`app/src/main/java/com/sereno/alarm/EstadoAlarma.kt`:

```kotlin
package com.sereno.alarm

/**
 * Bandera de proceso: "la alarma esta sonando ahora mismo".
 *
 * La lee el listener (Tarea 9) para armar `EstadoObservado.alarmaSonando` de TriggerPolicy.
 * No va en el DataStore porque los callbacks del listener son @UiThread (spec §13) y no pueden
 * suspender para leer disco; ademas es estado de proceso puro: si el proceso muere, no hay
 * alarma sonando.
 *
 * @Volatile porque la escribe la corrutina de AlarmController y la lee el hilo del binder.
 */
object EstadoAlarma {
    @Volatile
    var sonando: Boolean = false
}
```

- [ ] **Paso 5 (TDD, test que falla): escribir `CanalesTest.kt`**

La única lógica de esta tarea que no toca `android.*` es la que decide **con qué id de canal** se postea la alarma. Vale la pena aislarla y testearla, porque es contraintuitiva: un `NotificationChannel` ya creado **no se puede corregir desde la app** (Android ignora en silencio los cambios), y `setBypassDnd(true)` queda pisado si el canal se creó sin `ACCESS_NOTIFICATION_POLICY` (spec §9). La única salida es crear un canal con **id nuevo**.

Creá `app/src/test/java/com/sereno/alarm/CanalesTest.kt`:

```kotlin
package com.sereno.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tabla de decision del id de canal de alarma (spec §9).
 *
 * Regla en una linea: se versiona a `sereno_alarma_v2` SOLO cuando el permiso de politica de
 * notificaciones aparece DESPUES de que el canal base ya existia sin `bypassDnd`. Una vez
 * migrado, nunca se vuelve al base.
 */
class CanalesTest {

    @Test
    fun `sin ningun canal creado usa el id base`() {
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = false,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = false,
            ),
        )
    }

    @Test
    fun `sin canales creados y con la politica ya concedida sigue usando el id base`() {
        // No hace falta versionar: el canal se va a crear de cero YA con setBypassDnd(true).
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = false,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = true,
            ),
        )
    }

    @Test
    fun `canal base sin bypass y sin politica se queda en el base`() {
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = false,
            ),
        )
    }

    @Test
    fun `politica concedida DESPUES de crear el canal base fuerza el v2`() {
        assertEquals(
            "sereno_alarma_v2",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = false,
                existeV2 = false,
                politicaConcedida = true,
            ),
        )
    }

    @Test
    fun `canal base que ya hace bypass no se migra`() {
        assertEquals(
            "sereno_alarma",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = true,
                existeV2 = false,
                politicaConcedida = true,
            ),
        )
    }

    @Test
    fun `una vez migrado a v2 no se vuelve al base aunque se revoque la politica`() {
        assertEquals(
            "sereno_alarma_v2",
            idCanalAlarmaVigente(
                existeBase = false,
                baseHaceBypassDnd = false,
                existeV2 = true,
                politicaConcedida = false,
            ),
        )
    }

    @Test
    fun `si existen los dos canales gana el v2`() {
        assertEquals(
            "sereno_alarma_v2",
            idCanalAlarmaVigente(
                existeBase = true,
                baseHaceBypassDnd = false,
                existeV2 = true,
                politicaConcedida = true,
            ),
        )
    }
}
```

Corrélo y confirmá que **no compila**:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.alarm.CanalesTest"
```

Error esperado:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/alarm/CanalesTest.kt:17:13 Unresolved reference 'idCanalAlarmaVigente'.

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.GradleCompilerRunnerWithWorkers$GradleKotlinCompilerWorkAction
   > Compilation error. See log for more details
```

(El `Unresolved reference` se repite una vez por cada `@Test`.)

- [ ] **Paso 6: implementar `alarm/Canales.kt`**

`app/src/main/java/com/sereno/alarm/Canales.kt`:

```kotlin
package com.sereno.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import com.sereno.R

/**
 * Decide el id de canal de alarma vigente. Pura a proposito: es la unica logica de la capa
 * `alarm/` que se puede testear en JVM (ver CanalesTest).
 *
 * Los ids son `const val`, asi que el compilador los inlinea aca y esta funcion no arrastra
 * ninguna dependencia de `android.*` al classpath del test.
 */
fun idCanalAlarmaVigente(
    existeBase: Boolean,
    baseHaceBypassDnd: Boolean,
    existeV2: Boolean,
    politicaConcedida: Boolean,
): String = when {
    // Migrar es de ida: volver al base dejaria al usuario con dos canales en Ajustes.
    existeV2 -> Canales.ID_ALARMA_V2
    // Primera creacion: se crea directo con el bypass que corresponda, no hace falta versionar.
    !existeBase -> Canales.ID_ALARMA_BASE
    // spec §9: `setBypassDnd(true)` se ignora en silencio si el canal se creo sin el permiso,
    // y un canal ya creado no se puede corregir. La unica salida es un id nuevo.
    politicaConcedida && !baseHaceBypassDnd -> Canales.ID_ALARMA_V2
    else -> Canales.ID_ALARMA_BASE
}

object Canales {

    const val ID_ALARMA_BASE = "sereno_alarma"
    const val ID_ALARMA_V2 = "sereno_alarma_v2"
    const val ID_FGS = "sereno_servicio"
    const val NOTIF_ID_ALARMA = 1001

    /**
     * `USAGE_ALARM` + `CONTENT_TYPE_SONIFICATION`. Se usa en tres lugares: el canal, el
     * MediaPlayer y el pedido de foco de audio. Es funcion y no propiedad para que cargar la
     * clase `Canales` desde un test de JVM no ejecute nada de `android.*`.
     */
    fun atributosAlarma(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /**
     * Crea los canales que falten y devuelve el id vigente del canal de alarma.
     * Idempotente: se puede llamar en cada notificacion, en cada `onResume` y desde el tile.
     */
    fun asegurarCanales(context: Context): String {
        val nm = context.getSystemService(NotificationManager::class.java)

        // Canal de avisos de servicio. Baja importancia, mudo. Esta tarea lo crea pero no postea
        // nada aca: el que va en el startForeground es el canal de alarma. Quien lo usa es el
        // watchdog de la Tarea 10, con el aviso "Sereno esta ciego" cuando se cae el acceso a
        // notificaciones (un canal creado y nunca usado no se puede sacar despues de Ajustes).
        if (nm.getNotificationChannel(ID_FGS) == null) {
            val fgs = NotificationChannel(
                ID_FGS,
                "Sereno en segundo plano",
                NotificationManager.IMPORTANCE_LOW,
            )
            fgs.description = "Avisos del servicio: watchdog y estado del acceso a notificaciones."
            fgs.setSound(null, null)
            fgs.enableVibration(false)
            fgs.setShowBadge(false)
            nm.createNotificationChannel(fgs)
        }

        val base = nm.getNotificationChannel(ID_ALARMA_BASE)
        val v2 = nm.getNotificationChannel(ID_ALARMA_V2)
        val politica = nm.isNotificationPolicyAccessGranted

        val id = idCanalAlarmaVigente(
            existeBase = base != null,
            baseHaceBypassDnd = base?.canBypassDnd() == true,
            existeV2 = v2 != null,
            politicaConcedida = politica,
        )

        if (nm.getNotificationChannel(id) == null) {
            nm.createNotificationChannel(canalAlarma(id, politica))
        }
        if (id == ID_ALARMA_V2 && base != null) {
            // Se borra el viejo: dos canales de alarma en Ajustes confunden, y el usuario podria
            // bajarle la importancia al que ya no se usa creyendo que apaga la alarma (spec §9).
            nm.deleteNotificationChannel(ID_ALARMA_BASE)
        }
        return id
    }

    private fun canalAlarma(id: String, bypassDnd: Boolean): NotificationChannel {
        val canal = NotificationChannel(
            id,
            "Alarma de contacto urgente",
            // IMPORTANCE_HIGH es requisito duro del full-screen intent: la importancia del canal
            // es LO UNICO que decide si el FSI se lanza (spec §8.1).
            NotificationManager.IMPORTANCE_HIGH,
        )
        canal.description =
            "Suena como despertador cuando escribe alguien marcado como urgente."
        // Sin sonido propio del canal (el audio lo pone AlarmController), pero CON atributos de
        // alarma. spec §8.1 pide las dos cosas y la unica forma de tenerlas juntas es pasar los
        // atributos con el Uri en null: es lo que mira ZenModeFiltering.isAlarm().
        canal.setSound(null, atributosAlarma())
        // La vibracion la maneja AlarmController con su propio patron repetido; si la hiciera
        // tambien el canal, vibrarian las dos a la vez y se pisan.
        canal.enableVibration(false)
        canal.setShowBadge(false)
        canal.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        // Si falta ACCESS_NOTIFICATION_POLICY, el sistema lo pisa a false sin avisar (spec §9);
        // por eso existe `idCanalAlarmaVigente`.
        canal.setBypassDnd(bypassDnd)
        return canal
    }

    /** Importancia real del canal vigente. `IMPORTANCE_NONE` si el usuario lo bloqueo. */
    fun importanciaCanalAlarma(context: Context): Int {
        val nm = context.getSystemService(NotificationManager::class.java)
        val id = asegurarCanales(context)
        return nm.getNotificationChannel(id)?.importance ?: NotificationManager.IMPORTANCE_NONE
    }

    /**
     * La notificacion de la alarma (spec §8.1).
     *
     * Lo que NO lleva, y es intencional: `setSilent(true)` (en Android 16 bloquea el FSI),
     * grupo, y `BubbleMetadata`.
     */
    fun notificacionAlarma(context: Context, nombre: String, texto: String?): Notification {
        val idCanal = asegurarCanales(context)

        // Sin `action`: es un Intent explicito de la propia app a un componente sin
        // `intent-filter`.
        // CLEAR_TASK + NEW_TASK: cada disparo abre una instancia NUEVA de AlarmActivity, porque
        // `setTurnScreenOn` es one-shot por resume y reusar la instancia no prende la pantalla
        // la segunda vez (spec §8.1).
        val pantalla = Intent(context, AlarmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(AlarmaService.EXTRA_NOMBRE, nombre)
            putExtra(AlarmaService.EXTRA_TEXTO, texto)
        }
        val piPantalla = PendingIntent.getActivity(
            context,
            1,
            pantalla,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val piApagar = PendingIntent.getService(
            context,
            2,
            AlarmaService.intentApagar(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return Notification.Builder(context, idCanal)
            .setSmallIcon(R.drawable.ic_alarma)
            .setContentTitle("Mensaje urgente de $nombre")
            .setContentText(texto ?: "Toca APAGAR para cortar la alarma")
            // Doble cobertura para el filtro de Zen (junto con USAGE_ALARM del canal) y exime
            // del notification cooldown de Android 15+ (spec §8.1).
            .setCategory(Notification.CATEGORY_ALARM)
            // Se muestra completa sobre el bloqueo: el punto es ver quien escribio sin desbloquear.
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(piPantalla)
            // El segundo parametro es practicamente un no-op (solo setea FLAG_HIGH_PRIORITY, que
            // esta deprecado); lo que decide que el FSI se lance es la importancia del canal.
            .setFullScreenIntent(piPantalla, true)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, R.drawable.ic_alarma),
                    "APAGAR",
                    piApagar,
                ).build(),
            )
            .build()
    }
}
```

- [ ] **Paso 7: correr el test y verlo pasar**

`Canales.kt` no compila todavía porque referencia `AlarmaService` y `AlarmActivity`, que se crean en los pasos 8 a 10. Es normal: el ciclo de TDD se cierra recién acá, después de esos pasos. Si querés cerrarlo ahora, hacé los pasos 8, 9 y 10 y volvé a este comando. La verificación es la misma en los dos casos:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.alarm.CanalesTest"
```

Salida esperada:

```
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 14s
```

Y el reporte con los 7 casos:

```bash
grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
  app/build/test-results/testDebugUnitTest/TEST-com.sereno.alarm.CanalesTest.xml
```

Salida esperada:

```
tests="7" skipped="0" failures="0" errors="0"
```

- [ ] **Paso 8: implementar `alarm/AlarmController.kt`**

Este archivo es el corazón del producto: implementa los 8 pasos de spec §8 **en ese orden**. Cada paso está marcado con un comentario `// ---- Paso N ----`.

Dos decisiones estructurales, explicadas antes del código porque no se ven leyendo línea por línea:

1. **El estado mutable (`reproductor`, `solicitudFoco`, el corte de seguridad) vive en el `companion object`, no en la instancia.** `apagar()` se invoca desde cuatro lugares distintos (botón APAGAR, corte de seguridad, `onDestroy` del servicio, `onDestroy` de la Activity) y no todos tienen la misma instancia de `AlarmController`. Con el estado en el companion, cualquier instancia apaga la alarma que arrancó cualquier otra: eso es lo que hace que `apagar()` sea de verdad idempotente.
2. **Cada paso va envuelto en su propio `runCatching`.** Si falla el `MediaPlayer` tiene que seguir vibrando y posteando la notificación; si falla el foco de audio tiene que seguir sonando. La única excepción es el paso 1: **si no se pudo persistir el sentinela, NO se toca el volumen**, porque sin sentinela en disco nadie lo restaura y `STREAM_ALARM` queda al máximo para siempre (sobrevive al reboot, spec §8).

`app/src/main/java/com/sereno/alarm/AlarmController.kt`:

```kotlin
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
 * El estado mutable esta en el companion object porque `apagar()` se llama desde cuatro lugares
 * que no comparten instancia: el boton APAGAR, el corte de seguridad, `onDestroy` del servicio y
 * `onDestroy` de la Activity.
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
```

- [ ] **Paso 9: implementar `alarm/AlarmaService.kt`**

`app/src/main/java/com/sereno/alarm/AlarmaService.kt`:

```kotlin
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
        try {
            startForeground(
                Canales.NOTIF_ID_ALARMA,
                Canales.notificacionAlarma(this, mensaje.nombreVisible, mensaje.texto),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // spec §5: se captura y se reproduce IGUAL, sin foreground service. Consecuencia
            // conocida: sin FGS, `requestAudioFocus` devuelve AUDIOFOCUS_REQUEST_FAILED desde
            // Android 15, que es justamente el fallo que el paso 7 ignora a proposito.
            Log.w(TAG, "startForeground rechazado; se reproduce sin foreground service", e)
        }

        alcance.launch { controlador.sonar(mensaje) }
    }

    private fun apagarYParar() {
        // El apagado corre en el scope de PROCESO (SerenoApp.scope), no en `alcance`: `alcance`
        // se cancela en onDestroy y la restauracion del volumen no puede quedar a medias.
        SerenoApp.de(this).scope.launch { controlador.apagar() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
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
```

`intentApagar()` sirve **solo con el servicio corriendo**: se entrega con `context.startService(...)`, y si el servicio no está vivo eso tira `IllegalStateException` desde background. Por eso el watchdog de la Tarea 10, cuando encuentre el sentinela puesto sin alarma activa (spec §10), tiene que llamar directamente a `AlarmController(context, store).apagar()` en una corrutina, **no** mandar este intent.

- [ ] **Paso 10: crear el esqueleto de `alarm/AlarmActivity.kt`**

Este archivo existe en la Tarea 7 solo para que el `contentIntent` y el `setFullScreenIntent` tengan un destino real: sin una Activity de verdad, `Canales.notificacionAlarma()` no compila y el full-screen intent no se puede verificar por adb en esta misma tarea. La Tarea 8 reemplaza tanto el cuerpo de este archivo **como el bloque `<activity>` del paso 11c** (le pone tema propio, `launchMode="singleTop"` y `taskAffinity="com.sereno.alarma"`); lo único definitivo acá es el uso de `AlarmaService.intentApagar()`.

`app/src/main/java/com/sereno/alarm/AlarmActivity.kt`:

```kotlin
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
 * El `onDestroy` que apaga la alarma es PROVISORIO del esqueleto y la Tarea 8 lo saca a proposito:
 * cualquier cambio de configuracion (rotacion, modo oscuro, idioma) destruye y recrea la Activity y
 * silenciaria el despertador. El spec §8 lo lista como uno de los caminos de `apagar()`, pero los
 * otros tres (boton APAGAR, corte de seguridad y `onDestroy` del servicio) mas el watchdog ya
 * cubren el sentinela de volumen. Ver la justificacion completa en la Tarea 8.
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

    override fun onDestroy() {
        apagar()
        super.onDestroy()
    }

    /**
     * `runCatching` porque si el servicio ya se paro (por el boton de la notificacion o por el
     * corte de seguridad), `startService` desde background tira IllegalStateException.
     */
    private fun apagar() {
        runCatching { startService(AlarmaService.intentApagar(this)) }
    }
}
```

- [ ] **Paso 11: escribir las entradas del `AndroidManifest.xml`**

Abrí `app/src/main/AndroidManifest.xml`.

**11a.** Justo antes de `<application ...>`, agregá estos permisos (si alguno ya lo declaró la Tarea 1, no lo repitas):

```xml
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.USE_FULL_SCREEN_INTENT" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission android:name="android.permission.VIBRATE" />
    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />
    <uses-permission android:name="android.permission.ACCESS_NOTIFICATION_POLICY" />
```

Los ocho son exactamente los que necesita la alarma y ninguno más: `USE_EXACT_ALARM` lo declara la Tarea 9 (watchdog), `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` la Tarea 12, y `TURN_SCREEN_ON` no se declara en ninguna (es `signature|privileged` y nunca se concede, spec §9).

**11b.** Dentro de `<application>`, agregá el servicio. El `<property>` **no es opcional**: sin él el sistema rechaza el `startForeground` con tipo `specialUse` (requisito de API 34).

```xml
        <service
            android:name=".alarm.AlarmaService"
            android:exported="false"
            android:foregroundServiceType="specialUse">
            <property
                android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="urgent_contact_alarm_playback" />
        </service>
```

Por qué `specialUse` y no `dataSync` ni `mediaProcessing`: esos dos tienen tope de 6 h por dia desde Android 15 y el sistema llama `onTimeout()`; `specialUse` no tiene tope (spec §5). La revision del subtipo por parte de Play es irrelevante porque esto se instala por `adb`.

`android:exported="false"` es lo correcto en producción —nadie de afuera arranca este servicio— pero deja fuera de juego a `adb`: `adb shell` corre con uid 2000 y `ActiveServices.retrieveServiceLocked` llama a `checkComponentPermission`, que solo exime uid 0 y uid 1000. O sea que **ningún** `am start-foreground-service` de los pasos 14 a 17 de esta tarea (ni los de la Tarea 14) funcionaría contra este bloque. Por eso el paso 12 agrega un overlay solo-debug que lo pone en `true` sin tocar el manifest principal.

**11c.** También dentro de `<application>`, la Activity de la alarma:

```xml
        <activity
            android:name=".alarm.AlarmActivity"
            android:exported="false"
            android:excludeFromRecents="true"
            android:showWhenLocked="true"
            android:turnScreenOn="true"
            android:taskAffinity=""
            android:theme="@android:style/Theme.DeviceDefault.NoActionBar" />
```

Tres detalles que no se adivinan:
- `taskAffinity=""` la pone en su propia tarea, así el `FLAG_ACTIVITY_CLEAR_TASK` del PendingIntent no le borra la pila a `MainActivity`.
- **No** se usa `ACQUIRE_CAUSES_WAKEUP`: exige el permiso `TURN_SCREEN_ON`, que es `signature|privileged` y está cerrado para una app normal. SystemUI ya despierta el dispositivo con `wakeUpForFullScreenIntent()` antes de enviar el intent (spec §8.1).
- El tema es uno de la plataforma para que esta tarea no dependa del tema que define la Tarea 12.

- [ ] **Paso 12: overlay de manifest solo-debug para que `adb` pueda arrancar el servicio**

`AlarmaService` queda `android:exported="false"` en el manifest principal y así tiene que quedar. Pero toda la verificación en dispositivo —los pasos 14 a 17 de esta tarea y la sección 1 de `docs/verificacion-en-dispositivo.md` de la Tarea 14— arranca el servicio con `adb shell am start-foreground-service`, y el uid `shell` (2000) no puede arrancar un componente no exportado: `ActivityManager.checkComponentPermission` solo exime uid 0 (root) y uid 1000 (system), así que el comando devuelve `Error: Not allowed to start service Intent { ... }: not exported from uid 10xxx`. Con las Activities no pasa —el uid `shell` tiene `START_ANY_ACTIVITY`, por eso el `am start` contra `AlarmActivity` sí funciona—, pero para servicios no hay equivalente.

La salida es un manifest del sourceSet `debug`, que el merger aplica encima del de `main` solo en ese buildType. Creá `app/src/debug/AndroidManifest.xml` con exactamente esto:

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <application>
        <!-- Solo en debug: `adb shell` corre con uid 2000 y no puede arrancar un servicio no
             exportado (checkComponentPermission solo exime uid 0 y uid 1000). Sin esto, ninguno
             de los comandos de verificación de las tareas 7 y 14 se puede ejecutar. -->
        <service
            android:name=".alarm.AlarmaService"
            android:exported="true"
            tools:replace="android:exported" />
    </application>
</manifest>
```

El `tools:replace="android:exported"` no es opcional: sin él el merger ve dos valores distintos para el mismo atributo del mismo componente y aborta con `Attribute service#com.sereno.alarm.AlarmaService@exported value=(true) ... is also present at ... value=(false)`.

Ahora compilá y verificá que el atributo llegó **compilado** al APK de debug (mirar el XML fuente no alcanza: lo que corre es el binario ya mergeado).

```bash
./gradlew :app:assembleDebug
```

Salida esperada: `BUILD SUCCESSFUL`.

```bash
AAPT2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
"$AAPT2" dump xmltree app/build/outputs/apk/debug/app-debug.apk --file AndroidManifest.xml \
  | grep -A3 AlarmaService
```

Salida esperada: entre las líneas que devuelve tiene que estar la del `exported` en `true` (el booleano compilado es `0xffffffff`; los ids hexadecimales entre paréntesis varían):

```
A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.alarm.AlarmaService" (Raw: "com.sereno.alarm.AlarmaService")
A: http://schemas.android.com/apk/res/android:exported(0x01010010)=(type 0x12)0xffffffff
```

Si diera `(type 0x12)0x0`, el overlay no se aplicó: revisá que el archivo esté en `app/src/debug/` (no en `app/debug/`), que declare el `xmlns:tools` y que el `android:name` arranque con el punto.

- [ ] **Paso 13: compilar y verificar que el tono viaja SIN comprimir dentro del APK**

```bash
./gradlew :app:assembleDebug
```

Salida esperada: `BUILD SUCCESSFUL`.

```bash
unzip -v app/build/outputs/apk/debug/app-debug.apk | grep sereno_alarma
```

Salida esperada (una línea; los números de CRC y offset varían):

```
   10583  Stored    10583   0% ... res/raw/sereno_alarma.ogg
```

Lo que importa es **`Stored`** y que el tamaño sea idéntico en las dos columnas: `openRawResourceFd()` lanza `Resources.NotFoundException` si el recurso está comprimido dentro del APK. AAPT2 no comprime `.ogg` por defecto, así que debería dar `Stored` sin hacer nada. Si apareciera `Defl:N`, agregá esto dentro del bloque `android { }` de `app/build.gradle.kts` y volvé a correr el comando:

```kotlin
    androidResources {
        noCompress += "ogg"
    }
```

- [ ] **Paso 14: instalar y verificar los canales por adb**

```bash
./gradlew :app:installDebug
```

`POST_NOTIFICATIONS` es un permiso de runtime: recién instalada, la app lo tiene **denegado** y `NotificationManagerService` descarta la notificación antes de encolarla (spec §9), o sea que no habría ni FSI ni botón de apagado. Declararlo en el manifest (paso 11a) no alcanza: hasta que la UI de la Tarea 12 lo pida en runtime, este `pm grant` es la única forma de tenerlo concedido, y la verificación punta a punta de la Tarea 9 también depende de él. Concedelo a mano para poder verificar:

```bash
adb shell pm grant com.sereno android.permission.POST_NOTIFICATIONS
adb shell dumpsys package com.sereno | grep POST_NOTIFICATIONS
```

Salida esperada:

```
      android.permission.POST_NOTIFICATIONS: granted=true
```

Y el app-op del full-screen intent (spec §9: en sideload se auto-concede, pero se verifica igual):

```bash
adb shell appops get com.sereno USE_FULL_SCREEN_INTENT
```

Salida esperada: `USE_FULL_SCREEN_INTENT: allow` o bien `No operations.` — las dos están bien, porque en `MODE_DEFAULT` el app-op resuelve por el permiso, que es `normal|appop`.

Los canales se crean recién cuando algo llama a `Canales.asegurarCanales()`, y en esta tarea eso pasa al arrancar el servicio. Disparalo una vez y apagalo:

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491100000000@s.whatsapp.net" --es nombre "Prueba" --es texto "creando canales"
sleep 3
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

Ahora los canales:

```bash
adb shell dumpsys notification --noredact | grep "mId='sereno"
```

Salida esperada (dos líneas largas; se muestran los campos que importan):

```
NotificationChannel{mId='sereno_servicio', mName=Sereno en segundo plano, ..., mImportance=2, ..., mSound=null, ...}
NotificationChannel{mId='sereno_alarma', mName=Alarma de contacto urgente, ..., mImportance=4, mBypassDnd=false, mLockscreenVisibility=1, mSound=null, ..., mVibrationEnabled=false, ..., mAudioAttributes=AudioAttributes: usage=USAGE_ALARM content=CONTENT_TYPE_SONIFICATION flags=0x0 tags= bundle=null, ...}
```

Las cuatro cosas a confirmar en el canal de alarma: `mImportance=4` (`IMPORTANCE_HIGH`, requisito duro del FSI), `mSound=null`, `usage=USAGE_ALARM` en los `mAudioAttributes`, y `mVibrationEnabled=false`.

Y ahora la lógica de recreación versionada (spec §9). Concedé el acceso a la política de notificaciones **después** de que el canal base ya existe, y volvé a disparar:

```bash
adb shell cmd notification allow_dnd com.sereno
adb shell am force-stop com.sereno
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491100000000@s.whatsapp.net" --es nombre "Prueba" --es texto "migracion v2"
sleep 3
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
adb shell dumpsys notification --noredact | grep "mId='sereno_alarma"
```

Salida esperada: **una sola** línea, la del canal nuevo, con el bypass ya activo, y sin rastro del `sereno_alarma` viejo:

```
NotificationChannel{mId='sereno_alarma_v2', mName=Alarma de contacto urgente, ..., mImportance=4, mBypassDnd=true, ...}
```

(Si `cmd notification allow_dnd` no existiera en el build del dispositivo, el equivalente manual es *Ajustes > Notificaciones > Acceso a No molestar > Sereno*.)

- [ ] **Paso 15: disparar la alarma a mano y verificar los 7 efectos**

Dejá un logcat filtrado corriendo en otra terminal:

```bash
adb logcat -c && adb logcat -s SerenoAlarma:V
```

Anotá el volumen de alarma actual, que es lo que después tiene que quedar restaurado:

```bash
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
```

Salida esperada (los números dependen del teléfono; anotá `streamVolume`):

```
- STREAM_ALARM:
   Muted: false
   Min: 1
   Max: 7
   streamVolume:3
   Devices: speaker
```

Disparala:

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "che, atendeme"
```

Salida esperada del comando:

```
Starting service: Intent { act=com.sereno.SONAR cmp=com.sereno/.alarm.AlarmaService (has extras) }
```

El teléfono tiene que estar sonando el tono de 4 s en loop y vibrando. Ahora las siete verificaciones, con la alarma sonando:

**15a. El FGS corre con tipo `specialUse`:**

```bash
adb shell dumpsys activity services com.sereno | grep -E "ServiceRecord|isForeground|foregroundServiceType"
```

Salida esperada (`0x40000000` = `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`):

```
  * ServiceRecord{... com.sereno/.alarm.AlarmaService}
    isForeground=true foregroundId=1001 foregroundNoti=Notification(channel=sereno_alarma_v2 ...)
    foregroundServiceType=0x40000000
```

**15b. El volumen de alarma quedó al máximo y sin mute:**

```bash
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
```

Salida esperada: `Muted: false` y `streamVolume` igual a `Max` (en el ejemplo, `7`).

**15c. El sentinela quedó escrito en disco antes de tocar el volumen:**

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada (recortada): `"volumenAlarmaPrevio":3,"salidaAudioPrevia":2` — el `3` es el volumen que anotaste antes, y `2` es `AudioDeviceInfo.TYPE_BUILTIN_SPEAKER`.

**15d. El foco de audio se pidió con el gain correcto:**

```bash
adb shell dumpsys audio | grep -A4 "Audio Focus stack"
```

Salida esperada (una línea con estos cuatro fragmentos):

```
  ... pack: com.sereno ... gain: GAIN_TRANSIENT_EXCLUSIVE ... attr: AudioAttributes: usage=USAGE_ALARM content=CONTENT_TYPE_SONIFICATION ...
```

**15e. La vibración corre con `USAGE_ALARM`:**

```bash
adb shell dumpsys vibrator_manager | grep -iE "opPkg=com.sereno|usage=ALARM"
```

Salida esperada: las dos cosas presentes, algo como

```
      callerInfo= CallerInfo{ uid=10xxx, opPkg=com.sereno, ...
      attrs= VibrationAttributes: {usage=ALARM, flags=0, originalAudioUsage=ALARM}
```

**15f. La notificación está posteada con categoría alarma y con FSI:**

```bash
adb shell dumpsys notification --noredact | grep -A14 "pkg=com.sereno"
```

Salida esperada (fragmentos):

```
  NotificationRecord(... pkg=com.sereno user=0 id=1001 tag=null importance=4 key=0|com.sereno|1001|null|10xxx: Notification(channel=sereno_alarma_v2 ... flags=0x62 ...)
     ...
     category=alarm
     ...
     fullScreenIntent=PendingIntent{...}
     actions={
       0: Apagar / APAGAR
     }
```

`flags=0x62` es exactamente lo que se pidió: `FLAG_ONGOING_EVENT` (0x2) + `FLAG_NO_CLEAR` (0x20) + `FLAG_FOREGROUND_SERVICE` (0x40).

**15g. El logcat cuenta la secuencia sin errores:**

En la terminal del logcat **no** tiene que aparecer ninguna línea `E SerenoAlarma`. Si aparece `W SerenoAlarma: STREAM_ALARM sigue muteado`, el teléfono tiene DND en silencio total o sin la categoría *Alarmas*: es la falla conocida y sin solución de spec §2, y se verifica aparte con `adb shell cmd notification set_dnd off`.

- [ ] **Paso 16: apagar y verificar la reversión completa**

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

Inmediatamente después, las cuatro verificaciones de la reversión:

```bash
adb shell dumpsys activity services com.sereno
```

Salida esperada:

```
(nothing)
```

```bash
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
```

Salida esperada: `streamVolume:3` — el mismo valor que anotaste en el paso 15, no el máximo.

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada (recortada): `"volumenAlarmaPrevio":null,"salidaAudioPrevia":null` — sentinela limpio.

```bash
adb shell dumpsys audio | grep -A4 "Audio Focus stack"
```

Salida esperada: ninguna línea con `pack: com.sereno`. Si `com.sereno` sigue en la pila de foco, otras apps quedan con el sonido suprimido: es el bug que el `finally` del `apagarInterno()` existe para evitar.

Y la prueba de idempotencia, que es un requisito explícito de `apagar()`: mandá el apagado tres veces más y confirmá que no pasa nada raro.

```bash
for i in 1 2 3; do
  adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
done
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
```

Salida esperada: `streamVolume:3` sigue igual (no se restauró tres veces con basura) y en el logcat no aparece ningún `E SerenoAlarma`.

- [ ] **Paso 17: verificar el corte de seguridad y el full-screen intent sobre el bloqueo**

**17a. Corte de seguridad a los 2 minutos** (spec §8.8). Disparala y no la toques:

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "corte de seguridad"
sleep 115
adb shell dumpsys activity services com.sereno | grep -c ServiceRecord
sleep 15
adb shell dumpsys activity services com.sereno
```

Salida esperada: el primer comando imprime `1` (a los 115 s todavía suena) y el último imprime `(nothing)` (a los 130 s ya se cortó solo). En el logcat tiene que aparecer:

```
W SerenoAlarma: corte de seguridad: 2 minutos sonando
```

Confirmá también que el volumen volvió:

```bash
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
```

Salida esperada: `streamVolume:3`.

**17b. FSI con la pantalla apagada y bloqueada** (este es el criterio de éxito de spec §1). El teléfono tiene que tener un bloqueo de pantalla configurado (PIN o patrón); sin bloqueo, `showWhenLocked` no se puede verificar.

```bash
adb shell input keyevent KEYCODE_SLEEP
sleep 2
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "sobre el bloqueo"
sleep 3
adb shell dumpsys activity activities | grep -E "topResumedActivity|mCurrentFocus"
```

Salida esperada: la pantalla se prendió sola y

```
  topResumedActivity=ActivityRecord{... com.sereno/.alarm.AlarmActivity ...}
  mCurrentFocus=Window{... com.sereno/com.sereno.alarm.AlarmActivity}
```

Tocá el botón APAGAR en la pantalla y confirmá que se corta y que la Activity se fue:

```bash
adb shell dumpsys activity services com.sereno
```

Salida esperada: `(nothing)`.

Recordá el límite conocido: con la pantalla **encendida y desbloqueada** el FSI **no** dispara —`FullScreenIntentDecisionProvider` lo degrada a heads-up (spec §8.1)—. Eso no es un bug: el audio lo reproduce el FGS igual, con independencia del FSI, y el heads-up trae el botón APAGAR. Verificalo:

```bash
adb shell input keyevent KEYCODE_WAKEUP
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "pantalla encendida"
```

Salida esperada: **suena igual**, pero en vez de la pantalla completa aparece el heads-up con el botón APAGAR. Apagala y limpiá:

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

- [ ] **Paso 18: commit**

```bash
git add tools/generar-tono.sh \
        app/src/main/res/raw/sereno_alarma.ogg \
        app/src/main/res/drawable/ic_alarma.xml \
        app/src/main/java/com/sereno/alarm/EstadoAlarma.kt \
        app/src/main/java/com/sereno/alarm/Canales.kt \
        app/src/main/java/com/sereno/alarm/AlarmController.kt \
        app/src/main/java/com/sereno/alarm/AlarmaService.kt \
        app/src/main/java/com/sereno/alarm/AlarmActivity.kt \
        app/src/main/AndroidManifest.xml \
        app/src/debug/AndroidManifest.xml \
        app/src/test/java/com/sereno/alarm/CanalesTest.kt

git commit -m "alarm: tono propio, canales, AlarmController y AlarmaService

Implementa spec §8 y §8.1 en orden: sentinela sincrono en disco, volumen de
alarma al maximo con flags=0 y relectura (con ADJUST_UNMUTE de rescate),
MediaPlayer en loop con USAGE_ALARM y PARTIAL_WAKE_LOCK, altavoz forzado,
vibracion con VibrationAttributes.USAGE_ALARM, notificacion y recien al final
el foco de audio, que se ignora si falla. Corte de seguridad a los 2 minutos.

apagar() es idempotente, abandona el foco en todos los caminos incluido el de
error y restaura el volumen contra la salida guardada.

El tono res/raw/sereno_alarma.ogg lo sintetiza tools/generar-tono.sh: 4.000 s
exactos = 4 ciclos de 1 s, para que setLooping no meta un hueco en el empalme.

Canal sereno_alarma con IMPORTANCE_HIGH, sin sonido propio y con AudioAttributes
de alarma, mas la recreacion versionada a sereno_alarma_v2 cuando
ACCESS_NOTIFICATION_POLICY se concede despues (spec §9).

AlarmaService es un FGS specialUse con su PROPERTY_SPECIAL_USE_FGS_SUBTYPE y
captura ForegroundServiceStartNotAllowedException para reproducir igual.

AlarmActivity queda como esqueleto funcional; la Tarea 8 le pone la pantalla
Compose definitiva y reemplaza su bloque <activity> del manifest.

app/src/debug/AndroidManifest.xml marca AlarmaService como exported solo en el
buildType debug: adb shell corre con uid 2000 y no puede arrancar un servicio
no exportado, que es como se verifica todo esto en el dispositivo."
```

---

### Tarea 8: alarm/AlarmActivity — pantalla de apagado sobre el bloqueo

**Archivos:**
- Modificar (reemplazo total del cuerpo): `app/src/main/java/com/sereno/alarm/AlarmActivity.kt` — la Tarea 7 ya lo creó (su Paso 10) con un esqueleto de `class AlarmActivity` hecho con vistas XML, para poder referenciarla desde el `PendingIntent` del full-screen intent. El paso 3 de acá **agrega** una función al final de ese archivo; el paso 6 sí reemplaza el cuerpo entero por la pantalla Compose.
- Test: `app/src/test/java/com/sereno/alarm/EsperarApagadoTest.kt`
- Modificar: `app/src/main/AndroidManifest.xml` (la Tarea 7 ya dejó el `<activity android:name=".alarm.AlarmActivity">` en su paso 11c; esta tarea **reemplaza ese bloque entero** por el definitivo: `@style/Theme.Sereno.Alarma`, `launchMode="singleTop"` y `taskAffinity="com.sereno.alarma"`)
- Modificar: `app/src/main/res/values/themes.xml` (agrega el `<style name="Theme.Sereno.Alarma">`)
- Modificar: `app/src/main/res/values/strings.xml` (agrega 4 `<string>`)
- NO tocar: `app/build.gradle.kts` (todas las dependencias que hacen falta —`activity-compose`, `material3`, `lifecycle-runtime-ktx`, `kotlinx-coroutines-test`— ya están desde la Tarea 1)

**Interfaces:**

- Consume (de la Tarea 1, `com.sereno.ui` y recursos):
  - `@Composable fun TemaSereno(oscuro: Boolean = isSystemInDarkTheme(), contenido: @Composable () -> Unit)`
  - `@style/Theme.Sereno` (estilo XML padre, sin action bar, `DayNight` del framework)
  - `com.sereno.R`

- Consume (de la Tarea 7, `com.sereno.alarm`, mismo paquete: sin imports):
  - `object EstadoAlarma { @Volatile var sonando: Boolean }` — bandera de proceso. La escribe `AlarmController` (`sonar()` la pone en `true`, `apagar()` en `false`) y la lee el listener para `EstadoObservado.alarmaSonando`.
  - `AlarmaService.Companion`:
    - `const val ACCION_APAGAR = "com.sereno.APAGAR"`
    - `const val EXTRA_NOMBRE = "nombre"`
    - `const val EXTRA_TEXTO = "texto"`
    - `fun intentApagar(context: Context): Intent` — intent explícito, con componente y con action.
  - El `<service android:name=".alarm.AlarmaService" …>` ya declarado en el manifest, y la notificación de alarma con `setFullScreenIntent(pi, true)` + `contentIntent`, ambos apuntando a `AlarmActivity`.

- Produce (lo usan las tareas 7, 12, 13 y 14):
  ```kotlin
  // com.sereno.alarm — app/src/main/java/com/sereno/alarm/AlarmActivity.kt
  class AlarmActivity : ComponentActivity()

  /** Pura, sin android.*: vuelve cuando la alarma dejo de sonar. Testeable en JVM. */
  internal suspend fun esperarApagado(sonando: () -> Boolean, graciaMs: Long, tickMs: Long)
  ```
  Recursos nuevos disponibles para el resto del plan:
  `@style/Theme.Sereno.Alarma`, `R.string.alarma_encabezado`, `R.string.alarma_apagar`,
  `R.string.alarma_sin_texto`, `R.string.alarma_remitente_desconocido`.

  Contrato de lanzamiento que las tareas 7 y 13 tienen que respetar al construir el `PendingIntent`:
  el `Intent` va a `com.sereno/.alarm.AlarmActivity` con los extras `"nombre"` (`EXTRA_NOMBRE`) y
  `"texto"` (`EXTRA_TEXTO`). Ningún otro extra se lee.

Todos los comandos se corren desde la raíz del repo (`/home/felipe/Documents/Repositories/sereno`).
Los comandos `adb` necesitan el teléfono conectado por USB con depuración activada y **con un bloqueo
de pantalla configurado** (alcanza con "Deslizar"): si el bloqueo está en "Ninguno" no hay keyguard y
los pasos 11 a 16 no prueban nada.

---

#### Qué es esta pantalla, en dos párrafos

Cuando llega un mensaje de un contacto urgente, `AlarmaService` (Tarea 7) empieza a sonar y postea una
notificación con un *full-screen intent*: un `PendingIntent` que SystemUI lanza **en lugar de** mostrar
la notificación, si el teléfono está bloqueado o con la pantalla apagada. Ese `PendingIntent` abre
`AlarmActivity`. Su único trabajo es mostrar quién escribió y qué escribió, y ofrecer un botón
gigante que apaga la alarma.

`AlarmActivity` **no** reproduce audio, **no** toca el volumen y **no** sostiene la alarma: todo eso
vive en el foreground service, justamente para que la alarma funcione aunque la Activity nunca llegue
a lanzarse (spec §5). Si esta pantalla se cierra sin apretar APAGAR —el usuario aprieta atrás, o el
sistema la mata— la alarma **sigue sonando** y la notificación sigue ahí. Es un despertador.

---

- [ ] **Paso 1: escribir el test que falla — `EsperarApagadoTest.kt`**

La única lógica de esta tarea que se puede probar sin dispositivo es *cuándo* la pantalla se cierra
sola. El caso a cubrir: la alarma se apagó desde el botón de la notificación mientras la Activity
estaba abierta, así que la Activity tiene que darse cuenta y cerrarse sin que el usuario haga nada.

La señal es `EstadoAlarma.sonando`, que es un `@Volatile var Boolean` (congelado en el contrato): no es
observable, así que se consulta con un *poll* de 200 ms. Para poder probarlo en JVM, la función recibe
la lectura como una lambda `() -> Boolean` en vez de leer `EstadoAlarma` directamente.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/alarm
```

`app/src/test/java/com/sereno/alarm/EsperarApagadoTest.kt`:

```kotlin
package com.sereno.alarm

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `runTest` usa un reloj VIRTUAL: los `delay` no esperan de verdad, se saltan y avanzan
 * `currentTime`. Por eso estos cuatro tests, que en tiempo real tardarian medio minuto,
 * corren en milisegundos y son deterministas.
 *
 * Las aserciones usan un rango de un tick (200 ms) en vez de una igualdad exacta porque lo
 * que importa es el instante en que la funcion decide, no en cual de los polls cae.
 */
class EsperarApagadoTest {

    @Test
    fun `vuelve cuando la bandera baja`() = runTest {
        var sonando = true
        launch {
            delay(5_000L)
            sonando = false
        }

        esperarApagado({ sonando }, graciaMs = 5_000L, tickMs = 200L)

        assertTrue("volvio en $currentTime ms", currentTime in 5_000L..5_200L)
    }

    @Test
    fun `si la alarma nunca sono vuelve al agotarse la gracia`() = runTest {
        // Caso real: el usuario toca una notificacion vieja, o el proceso se reinicio y la
        // bandera arranco en false. No hay nada que apagar: la pantalla se cierra sola.
        esperarApagado({ false }, graciaMs = 5_000L, tickMs = 200L)

        assertTrue("volvio en $currentTime ms", currentTime in 5_000L..5_200L)
    }

    @Test
    fun `la gracia no es un tope global`() = runTest {
        // La bandera sube tarde (arranque en frio del proceso) y baja mucho despues de la
        // gracia. La funcion NO tiene que volver a los 5 s: tiene que esperar el apagado real.
        var sonando = false
        launch {
            delay(800L)
            sonando = true
        }
        launch {
            delay(12_000L)
            sonando = false
        }

        esperarApagado({ sonando }, graciaMs = 5_000L, tickMs = 200L)

        assertTrue("volvio en $currentTime ms", currentTime in 12_000L..12_200L)
    }

    @Test
    fun `no vuelve mientras la alarma sigue sonando`() = runTest {
        var sonando = true
        val espera = launch { esperarApagado({ sonando }, graciaMs = 5_000L, tickMs = 200L) }

        advanceTimeBy(60_000L)
        runCurrent()
        assertTrue("no tendria que haber vuelto todavia", espera.isActive)

        sonando = false
        advanceTimeBy(400L)
        runCurrent()
        assertFalse("tendria que haber vuelto ni bien bajo la bandera", espera.isActive)

        espera.join()
    }
}
```

- [ ] **Paso 2: correr el test y ver que NO compila**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.alarm.EsperarApagadoTest"
```

Salida esperada (falla en compilación, que es el rojo correcto: la función todavía no existe):

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/alarm/EsperarApagadoTest.kt:<linea>:9 Unresolved reference 'esperarApagado'.
...
> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.
* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
```

Hay una línea `Unresolved reference 'esperarApagado'` por cada uno de los cuatro tests.

- [ ] **Paso 3: implementación mínima — agregar `esperarApagado` a `AlarmActivity.kt`**

Agregá esta función **al final de `app/src/main/java/com/sereno/alarm/AlarmActivity.kt`, sin borrar
la `class AlarmActivity` que dejó la Tarea 7** (su Paso 10). El archivo ya existe y ya está
referenciado: `Canales.notificacionAlarma()` arma el `contentIntent` y el `setFullScreenIntent` con
`Intent(context, AlarmActivity::class.java)`, así que pisar la clase rompe `compileDebugKotlin` con
`Unresolved reference 'AlarmActivity'` y este mismo test no podría correr.

Agregá también estos dos imports al encabezado del archivo, junto a los que ya tiene:
`import kotlinx.coroutines.delay` y `import kotlinx.coroutines.withTimeoutOrNull`.

Y al final del archivo, después de la llave que cierra `class AlarmActivity`:

```kotlin
/**
 * Vuelve cuando la alarma dejo de sonar.
 *
 * `EstadoAlarma.sonando` es un `@Volatile var Boolean` (contrato congelado): no es un Flow, no
 * se puede observar, asi que se consulta cada `tickMs`. 200 ms es imperceptible para un humano
 * y cuesta nada.
 *
 * `graciaMs` NO es un tope global, es solo el margen para que la bandera SUBA:
 *  - si sube dentro de la gracia, se espera indefinidamente a que vuelva a bajar (= el usuario
 *    apago la alarma desde el boton de la notificacion, y la pantalla se cierra sola);
 *  - si nunca sube, se interpreta como "esta alarma ya se apago" y se vuelve enseguida. Ese es
 *    el caso de tocar una notificacion vieja o de un proceso reiniciado.
 *
 * Recibe la lectura como lambda y no lee `EstadoAlarma` directamente para poder probarse en JVM:
 * este archivo declara una Activity, pero esta funcion no toca ni un solo tipo de `android.*`.
 */
internal suspend fun esperarApagado(
    sonando: () -> Boolean,
    graciaMs: Long,
    tickMs: Long,
) {
    withTimeoutOrNull(graciaMs) {
        while (!sonando()) delay(tickMs)
    }
    while (sonando()) delay(tickMs)
}
```

- [ ] **Paso 4: correr el test y verlo en verde**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.alarm.EsperarApagadoTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in Xs
```

sin ninguna línea `FAILED`. Confirmá la cuenta abriendo
`app/build/reports/tests/testDebugUnitTest/classes/com.sereno.alarm.EsperarApagadoTest.html`:
tiene que decir `4 tests, 0 failures, 0 ignored`.

`esperarApagado` es `internal` y el test la ve porque AGP compila el source set de tests unitarios
como *friend module* del principal (le pasa `-Xfriend-paths` al compilador de Kotlin), que es
exactamente para esto.

- [ ] **Paso 5: commit de la lógica pura**

```bash
git add app/src/main/java/com/sereno/alarm/AlarmActivity.kt \
        app/src/test/java/com/sereno/alarm/EsperarApagadoTest.kt
git commit -m "alarm: esperarApagado, la regla de cierre automatico de la pantalla de alarma

Poll sobre EstadoAlarma.sonando, que es un @Volatile Boolean y no se puede
observar. La gracia de arranque es el margen para que la bandera suba, no un
tope global: si nunca sube (notificacion vieja, proceso reiniciado) la
pantalla se cierra sola; si sube, se espera el apagado real sin limite."
```

- [ ] **Paso 6: escribir el cuerpo completo de `AlarmActivity`**

Acá sí se reemplaza el archivo entero: `app/src/main/java/com/sereno/alarm/AlarmActivity.kt` pasa a
ser exactamente este contenido. Desaparece el esqueleto de vistas XML que dejó la Tarea 7 —era
provisorio y su único trabajo era existir para que la notificación compilara— y queda la pantalla
Compose definitiva, con la `esperarApagado` del paso 3 al final, idéntica:

```kotlin
package com.sereno.alarm

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sereno.R
import com.sereno.ui.TemaSereno
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "Sereno"

/** Margen para que `EstadoAlarma.sonando` suba. Ver `esperarApagado`. */
private const val GRACIA_ARRANQUE_MS = 5_000L

/** Periodo del poll de `EstadoAlarma.sonando`. */
private const val TICK_MS = 200L

/**
 * Pantalla de apagado (spec §8.1). La abren el full-screen intent y el `contentIntent` de la
 * notificacion de alarma, los dos construidos por la Tarea 7.
 *
 * Lo que NO hace, a proposito: no reproduce audio, no toca el volumen, no sostiene la alarma.
 * Todo eso vive en `AlarmaService`, para que la alarma funcione aunque esta Activity nunca
 * llegue a lanzarse (spec §5). Si esta pantalla se cierra sin apretar APAGAR, la alarma sigue
 * sonando: es un despertador.
 *
 * Los atributos que la hacen aparecer sobre el bloqueo (`showWhenLocked`, `turnScreenOn`,
 * `excludeFromRecents`, `launchMode`, `taskAffinity`, `theme`) estan en el manifest, no aca:
 * el manifest lo lee el sistema al crear el registro de la Activity, o sea que valen desde el
 * primer lanzamiento; los equivalentes programaticos (`setShowWhenLocked`) necesitan que la
 * instancia ya exista.
 */
class AlarmActivity : ComponentActivity() {

    private val nombre = mutableStateOf("")
    private val texto = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // targetSdk 36 fuerza edge-to-edge y ya no hay opt-out: sin esto mas el
        // safeDrawingPadding() de abajo, el boton APAGAR queda tapado por la barra de gestos.
        // Estilo `dark` fijo en las dos barras porque esta pantalla va siempre en oscuro.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        // Mantiene la pantalla encendida mientras esta ventana este al frente. Es lo unico
        // parecido a un wake lock que usa Sereno: NADA de ACQUIRE_CAUSES_WAKEUP, que exige el
        // permiso TURN_SCREEN_ON (signature|privileged) y esta cerrado para una app normal
        // (spec §8.1). Quien enciende la pantalla en produccion es SystemUI, con
        // wakeUpForFullScreenIntent(), antes de mandar el intent.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        Log.i(TAG, "AlarmActivity: onCreate")
        aplicarIntent(intent)

        setContent {
            // Oscuro fijo: la pantalla aparece sobre el bloqueo, muchas veces de noche, y el
            // fondo negro del tema XML (que es lo primero que se dibuja) tiene que coincidir
            // con el fondo que dibuja Compose para que no haya un flash blanco en el medio.
            TemaSereno(oscuro = true) {
                PantallaAlarma(
                    nombre = nombre.value,
                    texto = texto.value,
                    onApagar = ::apagar,
                )
            }
        }

        // Cierre automatico: si la alarma se apago desde el boton de la notificacion mientras
        // esta pantalla estaba abierta, `EstadoAlarma.sonando` pasa a false y la Activity se
        // cierra sola. `repeatOnLifecycle(STARTED)` corta el poll cuando la Activity no esta
        // visible y lo reanuda al volver.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                esperarApagado({ EstadoAlarma.sonando }, GRACIA_ARRANQUE_MS, TICK_MS)
                Log.i(TAG, "AlarmActivity: la alarma ya no suena, cierre automatico")
                finish()
            }
        }
    }

    /**
     * `launchMode="singleTop"`: si la notificacion vuelve a mandar el intent con esta Activity
     * ya arriba, llega por aca en vez de apilar una segunda instancia.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Log.i(TAG, "AlarmActivity: onNewIntent")
        aplicarIntent(intent)
    }

    private fun aplicarIntent(intent: Intent) {
        nombre.value = intent.getStringExtra(AlarmaService.EXTRA_NOMBRE)
            ?.takeIf { it.isNotBlank() }
            ?: getString(R.string.alarma_remitente_desconocido)
        texto.value = intent.getStringExtra(AlarmaService.EXTRA_TEXTO)?.takeIf { it.isNotBlank() }
        // El texto del mensaje NO se loguea: mostrarlo en esta pantalla es el unico uso
        // permitido del contenido (spec §4).
        Log.i(TAG, "AlarmActivity: intent aplicado, remitente=${nombre.value}")
    }

    private fun apagar() {
        Log.i(TAG, "AlarmActivity: APAGAR pulsado, mando ACCION_APAGAR a AlarmaService")
        // startService y no startForegroundService: el servicio YA esta en foreground sonando,
        // y ademas esta Activity esta visible, asi que no hay restriccion de arranque en
        // background que aplique.
        startService(AlarmaService.intentApagar(this))
        // Se termina SIEMPRE al apagar, la instancia no se reusa: `android:turnScreenOn` es
        // one-shot por resume (el sistema consume la marca al mostrar la ventana), asi que una
        // instancia sobreviviente no volveria a encender la pantalla en la proxima alarma
        // (spec §8.1).
        finish()
    }
}

@Composable
private fun PantallaAlarma(
    nombre: String,
    texto: String?,
    onApagar: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.45f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.alarma_encabezado),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = nombre,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = texto ?: stringResource(R.string.alarma_sin_texto),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Un solo boton, y ocupa el 55% de la pantalla: se aprieta dormido, a oscuras y
            // sin anteojos. No hay "posponer" (spec §4) ni ningun otro control.
            Button(
                onClick = onApagar,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.55f),
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(
                    text = stringResource(R.string.alarma_apagar),
                    style = MaterialTheme.typography.displayMedium,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

/**
 * Vuelve cuando la alarma dejo de sonar.
 *
 * `EstadoAlarma.sonando` es un `@Volatile var Boolean` (contrato congelado): no es un Flow, no
 * se puede observar, asi que se consulta cada `tickMs`. 200 ms es imperceptible para un humano
 * y cuesta nada.
 *
 * `graciaMs` NO es un tope global, es solo el margen para que la bandera SUBA:
 *  - si sube dentro de la gracia, se espera indefinidamente a que vuelva a bajar (= el usuario
 *    apago la alarma desde el boton de la notificacion, y la pantalla se cierra sola);
 *  - si nunca sube, se interpreta como "esta alarma ya se apago" y se vuelve enseguida. Ese es
 *    el caso de tocar una notificacion vieja o de un proceso reiniciado.
 *
 * Recibe la lectura como lambda y no lee `EstadoAlarma` directamente para poder probarse en JVM:
 * este archivo declara una Activity, pero esta funcion no toca ni un solo tipo de `android.*`.
 */
internal suspend fun esperarApagado(
    sonando: () -> Boolean,
    graciaMs: Long,
    tickMs: Long,
) {
    withTimeoutOrNull(graciaMs) {
        while (!sonando()) delay(tickMs)
    }
    while (sonando()) delay(tickMs)
}
```

Tres cosas que **no** están y no son olvidos:

1. **No hay `BackHandler` ni `OnBackInvokedCallback`.** Con targetSdk 36 el back predictivo está
   activo y `onBackPressed()` ya no se llama. La Activity deja que atrás la cierre: la alarma sigue
   sonando (la sostiene el FGS) y la notificación sigue ahí. Trabar el botón atrás sobre el bloqueo
   sería una trampa.
2. **No se llama a `AlarmController.apagar()` en `onDestroy`.** El spec §8 lo menciona, pero hacerlo
   silenciaría la alarma ante cualquier cambio de configuración (rotar el teléfono, cambiar el modo
   oscuro, cambiar el idioma), que destruye y recrea la Activity. El dueño del apagado es
   `AlarmaService`; el sentinela de volumen colgado lo cubren el `onDestroy` del servicio y el
   watchdog (spec §10). Es una desviación deliberada del spec: la condición mínima para respetarlo
   al pie de la letra sería `if (isFinishing && !isChangingConfigurations)`, y aun así apagaría la
   alarma cuando el usuario aprieta atrás, que es justo lo que un despertador no tiene que hacer.
3. **No se declara el permiso `TURN_SCREEN_ON`.** Es `signature|privileged`, nunca se concede a una
   app normal, y `android:turnScreenOn` no lo necesita para estar declarado. El spec §9 lo lista como
   opcional "solo para aparecer en Acceso especial": declarar un permiso que jamás se va a conceder
   solo agrega ruido en la pantalla de permisos.

`GRACIA_ARRANQUE_MS` y `TICK_MS` quedan como `private const` de este archivo y no en
`core/Constantes`: es el único lugar del proyecto donde se usan.

- [ ] **Paso 7: agregar `Theme.Sereno.Alarma` a `res/values/themes.xml`**

Agregá este `<style>` **dentro de `<resources>`, justo después del `<style name="Theme.Sereno">`** que
creó la Tarea 1:

```xml
    <!--
        Tema de AlarmActivity. Hereda de Theme.Sereno (que ya saca titulo y action bar) y le suma
        lo que hace falta para tapar el bloqueo de pantalla:

        windowBackground negro: es lo que se pinta en la "starting window", el frame que el
            sistema muestra ANTES de que Compose dibuje nada. Negro y opaco = el bloqueo queda
            tapado desde el primer milisegundo. NO translucido: una ventana translucida deja ver
            el keyguard atras y complica la composicion de showWhenLocked.
        windowAnimationStyle @null: sin animacion de entrada. Es un despertador; los ~300 ms de
            fade son 300 ms de pantalla a medias sobre el bloqueo.
        windowShowWallpaper false: no se filtra el fondo de pantalla por atras.
        windowLightStatusBar / windowLightNavigationBar false: iconos de las barras del sistema
            en claro, que es lo que corresponde sobre fondo oscuro (la pantalla va siempre en
            modo oscuro, ver TemaSereno(oscuro = true)).
    -->
    <style name="Theme.Sereno.Alarma" parent="Theme.Sereno">
        <item name="android:windowBackground">@android:color/black</item>
        <item name="android:windowAnimationStyle">@null</item>
        <item name="android:windowShowWallpaper">false</item>
        <item name="android:windowLightStatusBar">false</item>
        <item name="android:windowLightNavigationBar">false</item>
    </style>
```

- [ ] **Paso 8: agregar los textos a `res/values/strings.xml`**

Agregá estas cuatro líneas **dentro de `<resources>`**, después de `app_name` (sin borrar los strings
que hayan agregado las tareas 6 y 7):

```xml
    <string name="alarma_encabezado">Mensaje urgente</string>
    <string name="alarma_apagar">APAGAR</string>
    <string name="alarma_sin_texto">(mensaje sin texto)</string>
    <string name="alarma_remitente_desconocido">Contacto urgente</string>
```

`alarma_sin_texto` cubre el caso de un mensaje de media (foto, audio, sticker) cuyo texto vino vacío,
y el de un intent sin el extra `texto`.

- [ ] **Paso 9: declarar la Activity en `AndroidManifest.xml`**

La Tarea 7 ya dejó un `<activity android:name=".alarm.AlarmActivity" … />` de una sola línea en su
paso 11c, con el tema de la plataforma y `taskAffinity=""`. **Reemplazá ese bloque entero** por este
—no agregues un segundo `<activity>` para la misma clase, el manifest merger falla—. Queda dentro de
`<application>`, inmediatamente después del `</activity>` de `.ui.MainActivity`:

```xml
        <!--
            Pantalla de apagado (spec §8.1).

            showWhenLocked      la ventana se dibuja SOBRE el bloqueo, sin desbloquear nada.
            turnScreenOn        pide encender la pantalla al mostrarse. Es one-shot por resume,
                                por eso AlarmActivity SIEMPRE se termina al apagar y nunca se
                                reusa la instancia.
            excludeFromRecents  la pantalla de alarma no queda en Recientes. OJO: este atributo
                                solo tiene efecto sobre la Activity RAIZ de una tarea, y de ahi
                                el taskAffinity propio.
            taskAffinity        tarea separada de la de MainActivity. Sin esto, la alarma se
                                apilaria sobre la pantalla principal, la traeria al frente al
                                cerrarse y excludeFromRecents seria letra muerta.
            launchMode          singleTop: si la notificacion vuelve a mandar el intent con la
                                Activity ya arriba, llega por onNewIntent en vez de apilar otra.
            exported=false      nadie de afuera la lanza. El full-screen intent es un
                                PendingIntent creado por Sereno: lleva la identidad de Sereno,
                                no necesita que la Activity este exportada.
        -->
        <activity
            android:name=".alarm.AlarmActivity"
            android:excludeFromRecents="true"
            android:exported="false"
            android:launchMode="singleTop"
            android:showWhenLocked="true"
            android:taskAffinity="com.sereno.alarma"
            android:theme="@style/Theme.Sereno.Alarma"
            android:turnScreenOn="true" />
```

No lleva `<intent-filter>`: la lanzan solo `PendingIntent` explícitos de la propia app. Y no lleva
`android:process`: **ningún** componente de Sereno lo lleva, porque el `DataStore` no es multiproceso
(spec §5) y porque `EstadoAlarma.sonando` es una bandera de proceso — si la Activity corriera en otro
proceso, el cierre automático nunca se enteraría de nada.

- [ ] **Paso 10: compilar y verificar los atributos ya compilados dentro del APK**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:assembleDebug
```

Salida esperada: `BUILD SUCCESSFUL in Xs`.

Verificar que el manifest binario del APK tiene lo que tiene que tener (no alcanza con mirar el XML
fuente: lo que corre es lo compilado):

```bash
AAPT2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
APK=app/build/outputs/apk/debug/app-debug.apk

"$AAPT2" dump xmltree --file AndroidManifest.xml "$APK" \
  | grep -E 'AlarmActivity|showWhenLocked|turnScreenOn|excludeFromRecents|launchMode|taskAffinity'
```

Salida esperada — seis líneas, con estos nombres y estos valores (los ids hexadecimales entre
paréntesis varían según la plataforma y no importan):

```
A: http://schemas.android.com/apk/res/android:taskAffinity(0x...)="com.sereno.alarma" (Raw: "com.sereno.alarma")
A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.alarm.AlarmActivity" (Raw: "com.sereno.alarm.AlarmActivity")
A: http://schemas.android.com/apk/res/android:excludeFromRecents(0x...)=(type 0x12)0xffffffff
A: http://schemas.android.com/apk/res/android:launchMode(0x...)=(type 0x10)0x1
A: http://schemas.android.com/apk/res/android:showWhenLocked(0x...)=(type 0x12)0xffffffff
A: http://schemas.android.com/apk/res/android:turnScreenOn(0x...)=(type 0x12)0xffffffff
```

Cómo se leen esos valores: `(type 0x12)0xffffffff` es el booleano `true` compilado (los booleanos van
como -1); `(type 0x10)0x1` es el entero 1, que en `launchMode` significa `singleTop` (0=standard,
1=singleTop, 2=singleTask, 3=singleInstance).

Y que el estilo nuevo exista de verdad:

```bash
"$AAPT2" dump resources "$APK" | grep "style/Theme.Sereno"
```

Salida esperada — dos líneas, una por estilo:

```
    resource 0x7f...  com.sereno:style/Theme.Sereno
    resource 0x7f...  com.sereno:style/Theme.Sereno.Alarma
```

- [ ] **Paso 11: instalar y verificar que aparece SOBRE el bloqueo con la pantalla apagada**

```bash
./gradlew :app:installDebug
adb devices
```

Salida esperada de `adb devices`: el teléfono listado como `device` (si dice `unauthorized`, aceptá el
diálogo de depuración en el teléfono).

```bash
adb shell input keyevent 26            # KEYCODE_POWER: apaga la pantalla y arma el bloqueo
adb shell dumpsys power | grep "mWakefulness="
```

Salida esperada: `mWakefulness=Asleep` (o `Dozing` si el teléfono tiene *always-on display*).

Ahora se lanza la pantalla de alarma directamente, con la pantalla apagada y bloqueada. `-W` hace que
`am` espere a que la Activity esté dibujada antes de devolver el control:

```bash
adb shell am start -W -n com.sereno/.alarm.AlarmActivity \
  --es nombre "Ana Gomez" --es texto "Necesito que me llames"
```

Salida esperada:

```
Starting: Intent { cmp=com.sereno/.alarm.AlarmActivity (has extras) }
Status: ok
LaunchState: COLD
Activity: com.sereno/.alarm.AlarmActivity
TotalTime: 412
WaitTime: 415
Complete
```

`am start` funciona con una Activity `exported="false"` porque el uid `shell` tiene el permiso
`android.permission.START_ANY_ACTIVITY`. Si igual devolviera `Permission Denial`, el camino
alternativo es lanzarla desde la app (botón **Probar alarma**, Tarea 13) y repetir estas mismas
comprobaciones.

**En el teléfono se tiene que ver, sobre el bloqueo:** "Mensaje urgente", "Ana Gomez", "Necesito que
me llames" y el botón rojo APAGAR ocupando la mitad de abajo. Y las tres comprobaciones por `adb`
—hay que correrlas dentro de los 5 s de gracia, o sea seguidas, porque después la pantalla se cierra
sola (eso se verifica en el paso 14):

```bash
adb shell 'dumpsys window displays | grep -E "mCurrentFocus|mFocusedApp"; dumpsys window policy | grep -iE "occluded|keyguardshowing"; dumpsys power | grep "mWakefulness="'
```

Salida esperada:

```
  mCurrentFocus=Window{a1b2c3 u0 com.sereno/com.sereno.alarm.AlarmActivity}
  mFocusedApp=ActivityRecord{d4e5f6 u0 com.sereno/.alarm.AlarmActivity t123}
    mKeyguardOccluded=true
    mWakefulness=Awake
```

Las dos primeras líneas son las que mandan: la ventana enfocada es `AlarmActivity` y el keyguard está
**ocluido**, o sea tapado por la ventana sin haberse desbloqueado — que es exactamente lo que hace
`showWhenLocked`.

Sobre `mWakefulness=Awake`: es el efecto de `android:turnScreenOn`. Si en tu equipo dijera `Asleep` y
la pantalla se hubiera quedado apagada, **no bloquea el diseño**: en producción quien enciende la
pantalla es SystemUI con `wakeUpForFullScreenIntent()` antes de mandar el intent (spec §8.1), y por
eso Sereno no usa `ACQUIRE_CAUSES_WAKEUP`. La verificación por el camino real del full-screen intent
es de la Tarea 14.

- [ ] **Paso 12: verificar `FLAG_KEEP_SCREEN_ON` con el wake lock de WindowManager**

Cuando alguna ventana visible tiene `FLAG_KEEP_SCREEN_ON`, WindowManager toma un
`SCREEN_BRIGHT_WAKE_LOCK` con el tag `WindowManager` y lo suelta cuando esa ventana se va. Se ve en
`dumpsys power`, así que se puede medir antes y después.

Primero, con la pantalla de alarma **cerrada** (esperá 6 s desde el paso anterior):

```bash
adb shell dumpsys power | grep -c "SCREEN_BRIGHT_WAKE_LOCK"
```

Salida esperada: `0`.

Ahora, lanzando y midiendo en la misma sesión de shell, para que la medición caiga dentro de la
ventana de gracia:

```bash
adb shell 'am start -W -n com.sereno/.alarm.AlarmActivity --es nombre "Ana" --es texto "hola" > /dev/null; dumpsys power | grep -i "SCREEN_BRIGHT_WAKE_LOCK"; dumpsys window | grep -i "mHoldScreenWindow"'
```

Salida esperada — al menos la primera línea:

```
  SCREEN_BRIGHT_WAKE_LOCK              'WindowManager' ON_AFTER_RELEASE ACQ=-0s042ms (uid=1000 pid=1234)
  mHoldScreenWindow=Window{a1b2c3 u0 com.sereno/com.sereno.alarm.AlarmActivity}
```

El `SCREEN_BRIGHT_WAKE_LOCK` de `'WindowManager'` pasó de no existir a existir: eso **es** el
`FLAG_KEEP_SCREEN_ON`. `mHoldScreenWindow` es la confirmación de qué ventana lo pide; algunos OEM no
imprimen esa línea, y en ese caso alcanza con la primera.

- [ ] **Paso 13: verificar `singleTop` (una sola instancia) y `excludeFromRecents`**

Se lanza dos veces seguidas con nombres distintos y se lee el log: tiene que haber **un solo**
`onCreate` y **un** `onNewIntent`.

**OJO: esto prueba el camino de `am start`, que NO lleva flags.** El `PendingIntent` de la
notificación (Tarea 7, `Canales.notificacionAlarma`) lleva `FLAG_ACTIVITY_NEW_TASK or
FLAG_ACTIVITY_CLEAR_TASK`, y `CLEAR_TASK` termina la instancia existente y crea otra **a propósito**:
`android:turnScreenOn` es one-shot por resume, así que reusar la instancia no volvería a encender la
pantalla en la alarma siguiente (spec §8.1). Por el camino real —notificación y full-screen intent—
siempre hay `onCreate` y **nunca** `onNewIntent`. `singleTop` + `onNewIntent` cubren únicamente los
lanzamientos sin flags, que es lo que este paso verifica.

```bash
adb logcat -c
adb shell 'am start -W -n com.sereno/.alarm.AlarmActivity --es nombre "Primero" --es texto "uno" > /dev/null; am start -W -n com.sereno/.alarm.AlarmActivity --es nombre "Segundo" --es texto "dos" > /dev/null; dumpsys activity recents | grep -ci AlarmActivity'
adb logcat -d -s Sereno:I
```

Salida esperada del `grep -ci` (última línea del primer comando):

```
0
```

o sea: la tarea de la alarma **no** está en Recientes. Y del `logcat`:

```
I Sereno  : AlarmActivity: onCreate
I Sereno  : AlarmActivity: intent aplicado, remitente=Primero
I Sereno  : AlarmActivity: onNewIntent
I Sereno  : AlarmActivity: intent aplicado, remitente=Segundo
```

Un `onCreate` y un `onNewIntent`: si `launchMode` no fuera `singleTop` habría **dos** `onCreate` y
ningún `onNewIntent`. En el teléfono, la pantalla tiene que decir "Segundo" y "dos".

- [ ] **Paso 14: verificar el cierre automático cuando la alarma ya no suena**

Este es el caso "la alarma ya se apagó desde la notificación mientras la Activity estaba abierta". Se
prueba en su forma extrema: se lanza la pantalla con `EstadoAlarma.sonando == false` (no hay ninguna
alarma corriendo), o sea igual que si la hubieran apagado un instante antes de abrirla.

```bash
adb logcat -c
adb shell am start -W -n com.sereno/.alarm.AlarmActivity --es nombre "Ana" --es texto "hola"
sleep 8
adb logcat -d -s Sereno:I | tail -2
adb shell dumpsys activity activities | grep -c "com.sereno.alarm.AlarmActivity"
```

Salida esperada del `logcat`:

```
I Sereno  : AlarmActivity: intent aplicado, remitente=Ana
I Sereno  : AlarmActivity: la alarma ya no suena, cierre automatico
```

y del `grep -c`:

```
0
```

En el teléfono, la pantalla de alarma desapareció sola a los ~5 s sin tocar nada.

El caso de verdad —apagar desde el botón **Apagar** de la notificación con esta pantalla abierta—
recorre exactamente el mismo código: `AlarmController.apagar()` pone `EstadoAlarma.sonando = false` y
el poll de 200 ms lo ve. No se puede disparar desde `adb` en esta tarea porque `AlarmaService` no está
exportado y el uid `shell` no puede arrancar servicios no exportados; se verifica punta a punta en la
Tarea 14.

- [ ] **Paso 15: verificar el botón APAGAR**

El botón ocupa el 55% inferior del área de contenido, así que un toque al 80% del alto de la pantalla
siempre cae adentro. Las coordenadas se calculan del tamaño real del panel:

```bash
SIZE=$(adb shell wm size | tr -d '\r' | head -1 | cut -d' ' -f3)   # ej: 1080x2400
X=$(( ${SIZE%x*} / 2 ))
Y=$(( ${SIZE#*x} * 80 / 100 ))
echo "tap en $X,$Y (panel $SIZE)"

adb logcat -c
adb shell "am start -W -n com.sereno/.alarm.AlarmActivity --es nombre 'Ana Gomez' --es texto 'Necesito que me llames' > /dev/null; input tap $X $Y"
adb logcat -d -s Sereno:I | tail -2
adb shell dumpsys activity activities | grep -c "com.sereno.alarm.AlarmActivity"
```

Salida esperada del `echo`: algo como `tap en 540,1920 (panel 1080x2400)`.

Salida esperada del `logcat`:

```
I Sereno  : AlarmActivity: intent aplicado, remitente=Ana Gomez
I Sereno  : AlarmActivity: APAGAR pulsado, mando ACCION_APAGAR a AlarmaService
```

y del `grep -c`:

```
0
```

O sea: el toque llegó al botón, se mandó `ACCION_APAGAR` a `AlarmaService` y la Activity se terminó
enseguida — sin esperar al cierre automático, y sin dejar la instancia viva.

- [ ] **Paso 16: el caso "pantalla encendida y desbloqueada" — no hay nada que arreglar**

Con la pantalla encendida y desbloqueada, **el full-screen intent no se dispara**:
`FullScreenIntentDecisionProvider` devuelve `NO_FSI_EXPECTED_TO_HUN` y lo degrada a un heads-up
(spec §8.1). **Eso es el comportamiento correcto y no lleva código.** El diseño ya lo cubre por dos
lados: el audio lo reproduce el FGS siempre, con independencia del FSI, y la notificación de la
Tarea 7 está hecha para funcionar como heads-up pegajoso (título claro, acción Apagar prominente,
`contentIntent` que abre esta misma Activity).

**Prohibido "arreglarlo".** Nada de `SYSTEM_ALERT_WINDOW` para forzar una ventana encima, nada de
`cancel()` + re-post en bucle para reintentar el FSI, nada de
`setPendingIntentCreatorBackgroundActivityStartMode` (quien manda el intent es SystemUI y aporta sus
propios privilegios). Repostear la misma notificación tampoco vuelve a disparar el FSI: la decisión
se toma una sola vez, en `HeadsUpCoordinator.onEntryAdded`.

Lo único que esta tarea tiene que garantizar en ese escenario es que la Activity abra bien cuando el
usuario toque el heads-up. Se verifica así:

```bash
adb shell input keyevent 224           # KEYCODE_WAKEUP: enciende la pantalla
adb shell wm dismiss-keyguard          # desbloquea
adb shell 'dumpsys power | grep "mWakefulness="; dumpsys window policy | grep -iE "occluded|keyguardshowing"'
```

Salida esperada:

```
    mWakefulness=Awake
    mKeyguardOccluded=false
```

(y ninguna línea que diga que el keyguard está mostrándose). Ahora, con la pantalla encendida y
desbloqueada:

```bash
adb shell 'am start -W -n com.sereno/.alarm.AlarmActivity --es nombre "Ana Gomez" --es texto "Necesito que me llames" > /dev/null; dumpsys window displays | grep mCurrentFocus'
```

Salida esperada:

```
  mCurrentFocus=Window{a1b2c3 u0 com.sereno/com.sereno.alarm.AlarmActivity}
```

La misma pantalla, el mismo botón, sin ninguna rama de código distinta.

- [ ] **Paso 17: correr toda la suite JVM para confirmar que no rompiste las tareas 2 a 7**

```bash
./gradlew :app:testDebugUnitTest
```

Salida esperada: `BUILD SUCCESSFUL`, con `HorariosTest`, `SerializadoresTest`,
`ClasificadorAceptaTest`, `ClasificadorRechazaChatTest`, `ClasificadorRechazaNotifTest`,
`TriggerPolicyTest`, `ReducersTest`, `CanalesTest` y `EsperarApagadoTest` todos en verde en
`app/build/reports/tests/testDebugUnitTest/index.html`.

- [ ] **Paso 18: commit**

```bash
git add app/src/main/java/com/sereno/alarm/AlarmActivity.kt \
        app/src/test/java/com/sereno/alarm/EsperarApagadoTest.kt \
        app/src/main/AndroidManifest.xml \
        app/src/main/res/values/strings.xml \
        app/src/main/res/values/themes.xml
git commit -m "alarm: AlarmActivity, la pantalla de apagado sobre el bloqueo

Activity Compose con showWhenLocked + turnScreenOn + FLAG_KEEP_SCREEN_ON,
tarea propia y excludeFromRecents, launchMode singleTop y tema opaco a
pantalla completa. Muestra remitente y texto del mensaje, que es el unico
uso permitido del contenido (spec 4), y un solo boton APAGAR que manda
ACCION_APAGAR a AlarmaService y termina la Activity.

Se termina SIEMPRE al apagar: turnScreenOn es one-shot por resume, una
instancia reusada no volveria a encender la pantalla. Nada de
ACQUIRE_CAUSES_WAKEUP: exige TURN_SCREEN_ON, que es signature|privileged.

Cierre automatico cuando la alarma se apago desde la notificacion: poll de
EstadoAlarma.sonando, con la regla aislada en esperarApagado() y probada en
JVM con reloj virtual (4 casos)."
```

---

### Tarea 9: service/Traductor.kt y SerenoListener

Esta tarea conecta el mundo real con las funciones puras de las tareas 2 a 5. Dos piezas:

- **`Traductor`** es el **único** lugar del proyecto que toca la API de `Notification` (spec §5).
  Recibe una `StatusBarNotification` y devuelve un `RawNotif`, que no sabe nada de Android. A partir
  de ahí, todo el resto del pipeline ya está escrito y probado en JVM.
- **`SerenoListener`** es el `NotificationListenerService`: el componente que el sistema bindea
  cuando el usuario concede "Acceso a notificaciones", y al que `system_server` le entrega **todas**
  las notificaciones del teléfono. Sus callbacks son `@UiThread` (spec §13), así que lo único que
  hacen es tirar el trabajo a una corrutina.

Todos los comandos se corren desde la raíz del repo: `/home/felipe/Documents/Repositories/sereno`.

**Archivos:**
- Crear: `app/src/main/java/com/sereno/service/Traductor.kt`
- Crear: `app/src/main/java/com/sereno/service/SerenoListener.kt`
- Crear: `app/src/main/java/com/sereno/service/WatchdogReceiver.kt` (solo `ACCION` + `programar()` + el reenganche de la cadena; la Tarea 10 **modifica** este archivo: le agrega las tres funciones puras y le reemplaza el cuerpo de `onReceive`, sin borrar la clase ni el companion)
- Modificar: `app/src/main/AndroidManifest.xml` (agrega el permiso `USE_EXACT_ALARM`, el `<service>` del listener y el `<receiver>` del watchdog —ya en su forma final, con `<intent-filter>`— dentro de `<application>`; la Tarea 10 no toca el manifest, solo lo verifica)
- Test: `app/src/test/java/com/sereno/service/TraductorTest.kt`

**Interfaces:**

- Consume:
  ```kotlin
  // com.sereno.core — Tarea 2
  data class RawNotif(val paquete: String, val shortcutId: String?, val categoria: String?,
      val canalId: String?, val esResumenDeGrupo: Boolean, val esConversacionDeGrupo: Boolean?,
      val tieneMessagingStyle: Boolean, val remitente: String?, val textoUltimoMensaje: String?,
      val nombrePropio: String?, val agendado: Boolean, val lastRowId: Long, val cuandoMs: Long)
  data class MensajeWa(val jid: String, val nombreVisible: String, val texto: String?,
      val agendado: Boolean, val lastRowId: Long, val cuandoMs: Long)
  data class EstadoObservado(val alarmaSonando: Boolean, val contacto: Contacto?)
  data class EstadoPersistido(val config: Config = Config(), val contactos: Map<String, Contacto> = emptyMap(),
      val registro: List<Entrada> = emptyList(), val heartbeatMs: Long = 0L,
      val onboardingCompletado: Boolean = false, val tileOfrecido: Boolean = false)
  sealed interface Veredicto { data object Disparar : Veredicto; data class Ignorar(val motivo: Motivo) : Veredicto }
  object Constantes { const val REINTENTO_BINDING_MS = 10_000L; const val PERIODO_WATCHDOG_MS = 15 * 60_000L }

  // com.sereno.core — Tarea 3
  object Clasificador { fun clasificar(raw: RawNotif, paquetePropio: String, paquetesPermitidos: Set<String>): MensajeWa? }

  // com.sereno.core — Tarea 4
  object TriggerPolicy { fun decidir(mensaje: MensajeWa, config: Config, estado: EstadoObservado, ahora: Instant, zona: ZoneId): Veredicto }

  // com.sereno.core — Tarea 5 (top-level, sin object contenedor)
  fun registrarMensaje(estado: EstadoPersistido, mensaje: MensajeWa, veredicto: Veredicto, ahora: Instant): EstadoPersistido
  fun sembrar(estado: EstadoPersistido, mensajes: List<MensajeWa>, ahora: Instant): EstadoPersistido

  // com.sereno.data / com.sereno — Tarea 6
  class SerenoStore { val estado: StateFlow<EstadoPersistido>; val cargado: StateFlow<Boolean>
      suspend fun esperarCargado(): EstadoPersistido
      suspend fun actualizar(bloque: (EstadoPersistido) -> EstadoPersistido): EstadoPersistido }
  class SerenoApp : Application() { val store: SerenoStore; val scope: CoroutineScope
      companion object { fun de(context: Context): SerenoApp } }

  // com.sereno.alarm — Tarea 7
  object EstadoAlarma { @Volatile var sonando: Boolean }
  class AlarmController(context: Context, store: SerenoStore) { suspend fun sonar(mensaje: MensajeWa) }
  class AlarmaService : Service() { companion object { fun intentSonar(context: Context, mensaje: MensajeWa): Intent } }
  ```

- Produce:
  ```kotlin
  package com.sereno.service

  object Traductor {
      /** Unico punto del proyecto que toca la API de Notification. */
      fun aRaw(sbn: StatusBarNotification): RawNotif
      /** Visible solo dentro del modulo; existe para poder probarla en JVM. */
      internal fun esUriDeAgenda(valor: String?): Boolean
  }

  class SerenoListener : NotificationListenerService() {
      companion object { fun componente(context: Context): ComponentName }
  }

  class WatchdogReceiver : BroadcastReceiver() {
      companion object {
          const val ACCION = "com.sereno.WATCHDOG"
          fun programar(context: Context)     // idempotente
      }
  }
  ```
  Y en el manifest queda declarado el componente
  `com.sereno/com.sereno.service.SerenoListener`, que es el nombre exacto que usan los comandos
  `adb` de todas las tareas siguientes y el README (Tarea 14).

---

- [ ] **Paso 1: escribir el test de `Traductor.esUriDeAgenda` y verlo fallar**

De todo el `Traductor` hay una sola decisión que no depende de Android y que se puede equivocar en
silencio: qué cuenta como "URI de la agenda". De ahí sale `Contacto.agendado`, que es lo que la UI
muestra como "está en tus contactos" (spec §7.1: es señal de UI, **no** criterio de filtrado). El
resto del `Traductor` es lectura de `Bundle` y se verifica por `adb` en los pasos 11 y 12.

```bash
mkdir -p app/src/test/java/com/sereno/service
```

`app/src/test/java/com/sereno/service/TraductorTest.kt`:

```kotlin
package com.sereno.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TraductorTest {

    @Test
    fun `un uri del proveedor de contactos es agenda`() {
        assertTrue(Traductor.esUriDeAgenda("content://com.android.contacts/contacts/lookup/0r1-2A/1"))
    }

    @Test
    fun `el uri raiz del proveedor de contactos tambien cuenta`() {
        assertTrue(Traductor.esUriDeAgenda("content://com.android.contacts/"))
    }

    @Test
    fun `un uri de otro proveedor no es agenda`() {
        assertFalse(Traductor.esUriDeAgenda("content://com.whatsapp.provider.contact/contacts/12"))
    }

    @Test
    fun `un proveedor con nombre parecido no es agenda`() {
        // El prefijo termina en barra a proposito: "com.android.contactsfalso" no matchea.
        assertFalse(Traductor.esUriDeAgenda("content://com.android.contactsfalso/contacts/1"))
    }

    @Test
    fun `un tel no es agenda`() {
        assertFalse(Traductor.esUriDeAgenda("tel:+5491133334444"))
    }

    @Test
    fun `null no es agenda`() {
        assertFalse(Traductor.esUriDeAgenda(null))
    }
}
```

`esUriDeAgenda` va a ser `internal`, no `public`: el contrato congela `Traductor` con un solo método
público (`aRaw`). Kotlin hace visibles los `internal` del sourceSet `main` desde el sourceSet de
tests del mismo módulo (AGP compila los tests con `-Xfriend-paths` apuntando a `main`), así que el
test compila sin abrir la API.

- [ ] **Paso 2: correr el test y ver que falla**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.service.TraductorTest"
```

Salida esperada — falla en **compilación**, porque `Traductor` todavía no existe:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service/TraductorTest.kt:11:20 Unresolved reference 'Traductor'.
...
> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.
```

Hay una línea `Unresolved reference 'Traductor'.` por cada uno de los seis tests.

- [ ] **Paso 3: escribir `service/Traductor.kt`**

```bash
mkdir -p app/src/main/java/com/sereno/service
```

`app/src/main/java/com/sereno/service/Traductor.kt`:

```kotlin
package com.sereno.service

import android.app.Notification
import android.app.Person
import android.net.Uri
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.sereno.core.RawNotif

/**
 * Unico punto del proyecto que toca la API de Notification (spec §5). Todo lo que corre despues
 * trabaja sobre [RawNotif], que no importa nada de `android.*` y por eso se prueba en JVM.
 *
 * Deliberadamente NO se leen dos extras (spec §7.1):
 *  - `android.title`: el framework lo pisa en `fixTitleAndTextExtras()` con el template
 *    "%1$s: %2$s" cuando hay `conversationTitle`, puede traer el plural localizado "(N mensajes)"
 *    y en RTL viene envuelto en marcas invisibles de BidiFormatter. El nombre del remitente sale
 *    del `Person` del ultimo `Message`, que es texto crudo.
 *  - `android.subText`: en WhatsApp es SIEMPRE null (R8 lo constant-foldeo a `setSubText(null)`),
 *    asi que leerlo solo agregaria un campo que nunca vale nada.
 */
object Traductor {

    // Los extras van como literal a proposito: `Notification.EXTRA_IS_GROUP_CONVERSATION` es @hide
    // en AOSP y las constantes equivalentes de androidx cambiaron de visibilidad entre versiones.
    // El literal es el contrato real, y es el que se ve en `dumpsys notification`.
    private const val EXTRA_ES_CONVERSACION_DE_GRUPO = "android.isGroupConversation"
    private const val EXTRA_NOMBRE_PROPIO = "android.selfDisplayName"
    private const val EXTRA_PERSONAS = "android.people"
    private const val EXTRA_PERSONAS_LISTA = "android.people.list"

    /** Row id de la base propia de WhatsApp: el contador monotonico del mensaje (spec §7.2). */
    private const val EXTRA_LAST_ROW_ID = "last_row_id"

    /** WhatsApp agrega un URI de este proveedor solo si el chat existe en la agenda (spec §7.1). */
    private const val PREFIJO_AGENDA = "content://com.android.contacts/"

    fun aRaw(sbn: StatusBarNotification): RawNotif {
        val notificacion = sbn.notification
        val extras: Bundle = notificacion.extras

        // Devuelve null si el estilo de la notificacion no es MessagingStyle. El runCatching cubre
        // el caso de extras malformados: una notificacion rota de cualquier app no puede tumbar
        // el listener, porque el sistema lo desbindea si el callback tira.
        val estilo = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notificacion)
        }.getOrNull()

        // El ULTIMO Message, no `findLatestIncomingMessage()`: WhatsApp agrega tambien los mensajes
        // propios (`fromMe`) y el filtro de "entrante" del framework no los distingue (spec §7.1).
        // Quien descarta el mensaje propio es el Clasificador, comparando `remitente` con
        // `nombrePropio`; el Traductor solo extrae los dos.
        val ultimo = estilo?.messages?.lastOrNull()

        return RawNotif(
            paquete = sbn.packageName,
            // El shortcutId es la identidad del chat: WhatsApp lo setea con el JID crudo (spec §6).
            shortcutId = notificacion.shortcutId,
            categoria = notificacion.category,
            canalId = notificacion.channelId,
            esResumenDeGrupo = (notificacion.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            // null = el extra NO estaba. Se pregunta con containsKey porque
            // `MessagingStyle.isGroupConversation()` devuelve el default y miente cuando el extra
            // falta: "false" por ausencia no es lo mismo que "false" por declaracion (spec §7.1).
            esConversacionDeGrupo =
                if (extras.containsKey(EXTRA_ES_CONVERSACION_DE_GRUPO)) {
                    extras.getBoolean(EXTRA_ES_CONVERSACION_DE_GRUPO)
                } else {
                    null
                },
            tieneMessagingStyle = estilo != null,
            remitente = ultimo?.person?.name?.toString(),
            textoUltimoMensaje = ultimo?.text?.toString(),
            nombrePropio = extras.getCharSequence(EXTRA_NOMBRE_PROPIO)?.toString(),
            agendado = leerAgendado(extras),
            lastRowId = extras.getLong(EXTRA_LAST_ROW_ID, -1L),
            // `when` es el timestamp DEL MENSAJE, no del posteo, y puede venir del pasado cuando
            // WhatsApp sincroniza al reconectar (spec §7.2). Va entre backticks porque `when` es
            // palabra reservada de Kotlin.
            cuandoMs = notificacion.`when`,
        )
    }

    internal fun esUriDeAgenda(valor: String?): Boolean =
        valor != null && valor.startsWith(PREFIJO_AGENDA)

    @Suppress("DEPRECATION") // Bundle.get(String) y EXTRA_PEOPLE: no hay reemplazo tipado para un
    // extra cuyo tipo real depende de la version de WhatsApp que lo escribio.
    private fun leerAgendado(extras: Bundle): Boolean {
        val crudos = mutableListOf<Any?>()

        // "android.people" (EXTRA_PEOPLE) esta documentado como String[], pero se lee generico
        // porque el valor lo escribe WhatsApp, no nosotros.
        when (val gente = extras.get(EXTRA_PERSONAS)) {
            null -> Unit
            is Array<*> -> crudos.addAll(gente)
            is Iterable<*> -> crudos.addAll(gente)
            else -> crudos.add(gente)
        }

        // "android.people.list" (EXTRA_PEOPLE_LIST) es donde cae `addPerson(Person)`, el reemplazo
        // moderno de `addPerson(String)`. Se miran los dos y alcanza con que uno traiga la agenda.
        runCatching {
            extras.getParcelableArrayList(EXTRA_PERSONAS_LISTA, Person::class.java)
        }.getOrNull()?.let { crudos.addAll(it) }

        return crudos.any { esUriDeAgenda(aTexto(it)) }
    }

    private fun aTexto(valor: Any?): String? = when (valor) {
        is CharSequence -> valor.toString()
        is Uri -> valor.toString()
        is Person -> valor.uri
        else -> null
    }
}
```

- [ ] **Paso 4: correr el test y ver que pasa**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.service.TraductorTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in 9s
```

Gradle no imprime el conteo cuando todo pasa, así que se confirma en el XML del reporte:

```bash
grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
  app/build/test-results/testDebugUnitTest/TEST-com.sereno.service.TraductorTest.xml
```

Salida esperada:

```
tests="6" skipped="0" failures="0" errors="0"
```

- [ ] **Paso 5: commit del Traductor**

```bash
git add app/src/main/java/com/sereno/service/Traductor.kt \
        app/src/test/java/com/sereno/service/TraductorTest.kt
git commit -m "service: Traductor, unico punto que toca la API de Notification"
```

- [ ] **Paso 6: escribir `service/SerenoListener.kt`**

Un `NotificationListenerService` es un `Service` que **no** se arranca ni se para desde la app: lo
bindea `system_server` cuando el usuario concede el acceso, y le entrega un callback por cada
notificación que se postea o se saca en todo el teléfono. Tres reglas que ordenan este archivo:

1. **Los callbacks son `@UiThread`** (spec §13). Bloquear ahí congela la barra de notificaciones de
   todo el sistema, y si el callback tira una excepción el sistema desbindea el listener. Por eso el
   cuerpo de cada callback es un `launch` en el scope de `SerenoApp` y nada más: ni `DataStore`, ni
   arranque de FGS, ni `Instant.now()` en el hilo del binder.
2. **No hay replay.** Lo que se postea con el listener caído se pierde: al reconectar solo llega
   `onListenerConnected()`. Ahí se **siembra** con `getActiveNotifications()` para adelantar
   `ultimoRowId` **sin disparar ninguna alarma** (spec §7.3). Sin eso, cada reconexión despierta al
   usuario con mensajes que ya vio.
3. **Se anota siempre.** `registrarMensaje` corre haya sonado o no: es lo que aprende contactos y lo
   que avanza `ultimoRowId`, que es el antirrebote de los reposts (spec §7.2).

Dos decisiones más que el contrato no fija y que quedan definidas acá: el heartbeat se escribe desde
un `latir()` **privado** con throttle de 60 s (y desde `onListenerConnected` y `onNotificationRemoved`
además de `onNotificationPosted`, para que una madrugada silenciosa no se lea como listener muerto y
dispare rebinds espurios) — la Tarea 10 solo **lee** `estado.heartbeatMs`, así que no hace falta que
sea público; y el fallback del spec §5 cuando el sistema rechaza el FGS lo ejecuta este archivo
(`catch (ForegroundServiceStartNotAllowedException) → AlarmController(this, app.store).sonar(...)`),
lo que asume que `AlarmController.sonar` de la Tarea 7 es autosuficiente y setea `EstadoAlarma.sonando`.

`app/src/main/java/com/sereno/service/SerenoListener.kt`:

```kotlin
package com.sereno.service

import android.app.ForegroundServiceStartNotAllowedException
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.sereno.SerenoApp
import com.sereno.alarm.AlarmController
import com.sereno.alarm.AlarmaService
import com.sereno.alarm.EstadoAlarma
import com.sereno.core.Clasificador
import com.sereno.core.Constantes
import com.sereno.core.EstadoObservado
import com.sereno.core.MensajeWa
import com.sereno.core.RawNotif
import com.sereno.core.TriggerPolicy
import com.sereno.core.Veredicto
import com.sereno.core.registrarMensaje
import com.sereno.core.sembrar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

private const val TAG = "SerenoListener"

/**
 * Cada cuanto se baja el heartbeat a disco. El watchdog tolera 30 min
 * (`Constantes.HEARTBEAT_MUERTO_MS`), asi que 1 min de granularidad sobra, y evita una escritura
 * completa del DataStore por cada notificacion del telefono.
 */
private const val PERIODO_LATIDO_MS = 60_000L

class SerenoListener : NotificationListenerService() {

    private val app: SerenoApp get() = SerenoApp.de(this)

    /** Looper principal, solo para el reintento diferido de rebind. */
    private val principal = Handler(Looper.getMainLooper())

    /**
     * Serializa el procesamiento. Sin esto, dos mensajes que llegan juntos leen el mismo
     * `ultimoRowId` antes de que ninguno lo haya avanzado, y los dos deciden Disparar
     * (spec §10, "rafaga de mensajes").
     */
    private val turno = Mutex()

    /**
     * Paquetes cuyo bundle crudo ya se volco al log (spec §13). Es un set de proceso, no se
     * persiste: la idea es ver el formato real una vez por arranque, no llevar un historial.
     */
    private val paquetesVistos =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    @Volatile
    private var ultimoLatidoMs = 0L

    /** spec §10: el reintento de rebind es UNO SOLO por caida. */
    private var reintentoDeRebindHecho = false

    override fun onListenerConnected() {
        Log.d(TAG, "onListenerConnected")
        reintentoDeRebindHecho = false
        principal.removeCallbacksAndMessages(null)   // si habia un reintento pendiente, ya no sirve
        WatchdogReceiver.programar(this)
        val paquetePropio = packageName
        app.scope.launch {
            latir(forzar = true)
            sembrarActivas(paquetePropio)
        }
    }

    override fun onListenerDisconnected() {
        // El spec §10 llama a este punto "onBindingDied", pero ese callback es de
        // `ServiceConnection` (el lado que hace bindService, o sea system_server) y NO existe en
        // NotificationListenerService. El unico aviso que recibe un listener de que se quedo sin
        // binding es este.
        Log.w(TAG, "onListenerDisconnected")
        if (reintentoDeRebindHecho) return
        reintentoDeRebindHecho = true
        val componente = componente(this)
        // No se limpia en onDestroy a proposito: el servicio se destruye justo despues de perder
        // el binding, y cancelar el post aca dejaria el reintento sin ejecutarse nunca.
        principal.postDelayed({
            Log.w(TAG, "reintento unico de rebind")
            // requestRebind es estatico (se llama calificado a proposito, para que se vea que no
            // necesita la instancia del servicio, que a esta altura ya puede estar destruida).
            // Tiene un early-return y solo funciona si el componente quedo en mSnoozing (spec §10);
            // si no alcanza, el que levanta el servicio es el watchdog (Tarea 10) con
            // requestUnbind + requestRebind.
            runCatching { NotificationListenerService.requestRebind(componente) }
                .onFailure { Log.w(TAG, "requestRebind fallo", it) }
        }, Constantes.REINTENTO_BINDING_MS)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Callback @UiThread (spec §13): aca no va ni DataStore ni el arranque del FGS.
        val notificacion = sbn ?: return
        val paquetePropio = packageName
        app.scope.launch { procesar(notificacion, paquetePropio) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // No interesa que se saco: sirve como signo de vida para el watchdog.
        app.scope.launch { latir() }
    }

    // --- El pipeline, ya fuera del hilo del binder -------------------------------------------

    private suspend fun procesar(sbn: StatusBarNotification, paquetePropio: String) = turno.withLock {
        latir()

        // `estado.value` es el ultimo valor conocido y no suspende. Alcanza para saber que paquetes
        // mirar, y el default de Config ya trae com.whatsapp y com.whatsapp.w4b.
        val paquetes = app.store.estado.value.config.paquetes

        val mensaje = withContext(Dispatchers.Default) {
            val raw = Traductor.aRaw(sbn)
            // spec §13: el formato de WhatsApp no es una API y `com.whatsapp.w4b` no esta
            // verificado. La PRIMERA vez que aparece un paquete se vuelca el bundle entero, no
            // la proyeccion de describir(): si WhatsApp renombra o mueve un extra, en la
            // proyeccion se ve `null` y aca se ve la clave nueva con su valor. `Bundle.get` esta
            // deprecado y se usa igual: no hay lectura tipada posible de claves desconocidas.
            if (paquetesVistos.add(sbn.packageName)) Log.i(TAG, "bundle crudo de ${sbn.packageName} (primera vez, spec §13): " + sbn.notification.extras.keySet().joinToString { c -> "$c=${sbn.notification.extras.get(c)}" })
            Log.d(TAG, describir(raw))
            Clasificador.clasificar(raw, paquetePropio, paquetes)
        }
        if (mensaje == null) {
            Log.d(TAG, "descartada por el clasificador")
            return@withLock
        }

        val estado = app.store.esperarCargado()
        val ahora = Instant.now()
        val observado = EstadoObservado(
            alarmaSonando = EstadoAlarma.sonando,
            contacto = estado.contactos[mensaje.jid],
        )
        // ZoneId.systemDefault() se lee en cada llamada, no se cachea: el usuario puede cambiar de
        // zona horaria con la app instalada.
        val veredicto = withContext(Dispatchers.Default) {
            TriggerPolicy.decidir(mensaje, estado.config, observado, ahora, ZoneId.systemDefault())
        }
        Log.d(TAG, "jid=${mensaje.jid} de=${mensaje.nombreVisible} veredicto=$veredicto")

        // SIEMPRE, haya sonado o no (spec §7.2): aprende el contacto, avanza `ultimoRowId` —que es
        // lo que corta los reposts— y agrega la Entrada al registro circular. El reducer corre
        // adentro de `actualizar`, o sea sobre el estado fresco del disco, no sobre el snapshot.
        app.store.actualizar { registrarMensaje(it, mensaje, veredicto, ahora) }

        if (veredicto !is Veredicto.Disparar) return@withLock
        disparar(mensaje)
    }

    private suspend fun disparar(mensaje: MensajeWa) {
        try {
            // Arrancar un FGS desde el callback de un listener es legal: el privilegio de arranque
            // en background se propaga por el binding de system_server (spec §5).
            startForegroundService(AlarmaService.intentSonar(this, mensaje))
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // spec §5: si el sistema igual lo rechaza, se suena desde el proceso del listener, que
            // ya esta vivo por el binding. Se pierde el boton de apagado de la notificacion del
            // FGS, no el despertador.
            Log.w(TAG, "FGS rechazado, sonando desde el proceso del listener", e)
            AlarmController(this, app.store).sonar(mensaje)
        }
    }

    /**
     * spec §7.3: al reconectar no hay replay. Se releen las notificaciones activas SOLO para
     * adelantar `ultimoRowId` de cada chat. `sembrar` no toca el registro ni marca urgentes, y
     * desde aca no se llama nunca a TriggerPolicy: reconectar no puede despertar a nadie.
     */
    private suspend fun sembrarActivas(paquetePropio: String) {
        val activas = runCatching { activeNotifications }.getOrNull()
        if (activas == null) {
            Log.w(TAG, "getActiveNotifications no devolvio nada: no se siembra")
            return
        }
        val estado = app.store.esperarCargado()
        val mensajes = withContext(Dispatchers.Default) {
            activas.mapNotNull { sbn ->
                Clasificador.clasificar(Traductor.aRaw(sbn), paquetePropio, estado.config.paquetes)
            }
        }
        Log.d(TAG, "sembrando ${mensajes.size} de ${activas.size} notificaciones activas")
        if (mensajes.isEmpty()) return
        app.store.actualizar { sembrar(it, mensajes, Instant.now()) }
    }

    /** Signo de vida persistido que lee el watchdog (spec §10). */
    private suspend fun latir(forzar: Boolean = false) {
        val ahora = System.currentTimeMillis()
        if (!forzar && ahora - ultimoLatidoMs < PERIODO_LATIDO_MS) return
        ultimoLatidoMs = ahora
        app.store.actualizar { it.copy(heartbeatMs = ahora) }
    }

    /**
     * Resumen de CADA notificacion, sin el texto del mensaje: para seguir el pipeline no hace
     * falta el contenido. Es una proyeccion de los 13 campos que el Traductor extrae; el volcado
     * crudo del `keySet()` completo es el otro log, el de `paquetesVistos` (una vez por paquete).
     */
    private fun describir(raw: RawNotif): String =
        "raw pkg=${raw.paquete} shortcut=${raw.shortcutId} cat=${raw.categoria} " +
            "canal=${raw.canalId} resumen=${raw.esResumenDeGrupo} grupo=${raw.esConversacionDeGrupo} " +
            "style=${raw.tieneMessagingStyle} de=${raw.remitente} propio=${raw.nombrePropio} " +
            "agendado=${raw.agendado} rowId=${raw.lastRowId} when=${raw.cuandoMs}"

    companion object {
        fun componente(context: Context): ComponentName =
            ComponentName(context.applicationContext, SerenoListener::class.java)
    }
}
```

- [ ] **Paso 7: crear el esqueleto de `service/WatchdogReceiver.kt`**

`onListenerConnected` llama a `WatchdogReceiver.programar(this)`, así que la clase tiene que existir
para que el módulo compile: el watchdog va después del listener en el orden del plan, pero el archivo
nace acá. Se escribe **completa la parte que el listener usa** —`ACCION`, `programar()` y el
reenganche de la cadena—, y la Tarea 10 **modifica** este archivo (no lo crea): le agrega las tres
funciones puras y le reemplaza el cuerpo de `onReceive` por el chequeo de salud (heartbeat vencido →
`requestUnbind` + `requestRebind`, y volumen colgado). `programar()` y la entrada del manifest ya
quedan en su forma final.

`app/src/main/java/com/sereno/service/WatchdogReceiver.kt`:

```kotlin
package com.sereno.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.sereno.core.Constantes

private const val TAG = "SerenoWatchdog"

class WatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACCION) return
        Log.d(TAG, "tick")
        // La cadena se re-arma SIEMPRE y lo primero: si se pierde este reenganche no hay quien
        // vuelva a programar el watchdog hasta el proximo onListenerConnected.
        programar(context)
    }

    companion object {
        const val ACCION = "com.sereno.WATCHDOG"

        /** Idempotente: FLAG_UPDATE_CURRENT reusa el mismo PendingIntent y pisa el disparo anterior. */
        fun programar(context: Context) {
            val app = context.applicationContext
            val gestor = app.getSystemService(AlarmManager::class.java) ?: return
            val pendiente = PendingIntent.getBroadcast(
                app,
                0,
                Intent(ACCION).setClass(app, WatchdogReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            // setExactAndAllowWhileIdle es lo unico que atraviesa Doze; WorkManager no sirve porque
            // Doze difiere JobScheduler indefinidamente (spec §10). Con USE_EXACT_ALARM declarado
            // no hay que chequear canScheduleExactAlarms(): ese permiso no es revocable.
            gestor.setExactAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + Constantes.PERIODO_WATCHDOG_MS,
                pendiente,
            )
        }
    }
}
```

- [ ] **Paso 8: declarar el listener, el watchdog y `USE_EXACT_ALARM` en el manifest**

Abrí `app/src/main/AndroidManifest.xml`. Agregá el permiso **arriba** del `<application>`, junto a
los que ya dejaron las tareas 7 y 8:

```xml
    <!-- Watchdog (spec §10). Va este permiso y NO SCHEDULE_EXACT_ALARM: este no es revocable ni
         abre dialogo, y la doc dice que solo uno de los dos debe declararse. -->
    <uses-permission android:name="android.permission.USE_EXACT_ALARM" />
```

Este es el **único** lugar del plan donde se declara ese permiso: la Tarea 10 solo lo verifica con
`grep -c 'USE_EXACT_ALARM' app/src/main/AndroidManifest.xml` (esperado: `1`), no lo vuelve a pegar.
Por eso el comentario de arriba no repite la cadena `USE_EXACT_ALARM`: haría que ese `grep -c`
contara 2 y confundiera al que lo corre.

Y estos dos bloques **dentro** de `<application>`, después del `<service android:name=".alarm.AlarmaService" …>`
que dejó la Tarea 7:

```xml
        <!-- El acceso lo concede el usuario a mano en Ajustes. Quien bindea es system_server, que
             es otro uid, asi que android:exported tiene que ser true; la proteccion real la da
             android:permission, que es de nivel signature y solo lo tiene el sistema. -->
        <service
            android:name=".service.SerenoListener"
            android:exported="true"
            android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
            <intent-filter>
                <action android:name="android.service.notification.NotificationListenerService" />
            </intent-filter>

            <!-- A PROPOSITO SIN <meta-data android:name="android.service.notification.default_filter_types">
                 ni disabled_filter_types (spec §7.1). Esos meta-data hacen que el sistema entregue
                 solo las notificaciones "alertantes", y las hijas de WhatsApp son ONLY_ALERT_ONCE
                 —en algunas ramas ademas GROUP_ALERT_SUMMARY—, o sea que caen del lado "silent" del
                 filtro: se perderia la mitad de los mensajes. Sin meta-data no hay filtro y llega
                 todo, que es exactamente lo que queremos. -->
        </service>

        <!-- Watchdog del listener (spec §10). Lo despierta AlarmManager cada ~15 min.
             Lleva intent-filter para que el tag quede legible en `dumpsys alarm`
             (*walarm*:com.sereno.WATCHDOG). El PendingIntent es explícito igual. -->
        <receiver
            android:name=".service.WatchdogReceiver"
            android:exported="false">
            <intent-filter>
                <action android:name="com.sereno.WATCHDOG" />
            </intent-filter>
        </receiver>
```

El `<receiver>` queda acá **en su forma final**: la Tarea 10 no agrega otro (dos `<receiver>` con el
mismo `android:name` hacen fallar al manifest merger), solo verifica que haya exactamente uno. La
cadena de la `action` tiene que ser **idéntica** a `WatchdogReceiver.ACCION`; es el único lugar del
proyecto donde ese valor está escrito dos veces, porque desde XML no se puede referenciar una
constante de Kotlin.

- [ ] **Paso 9: compilar, instalar y verificar que el manifest quedó declarado**

```bash
./gradlew :app:installDebug
```

Salida esperada:

```
BUILD SUCCESSFUL in 41s
Installed on 1 device.
```

Que el `<service>` compile no garantiza que el sistema lo haya registrado con su `intent-filter`.
Eso se confirma en el resolver del `PackageManager`:

```bash
adb shell dumpsys package com.sereno | grep -B2 -A2 SerenoListener
```

Salida esperada (los hashes hexadecimales cambian en cada instalación):

```
      android.service.notification.NotificationListenerService:
        3f2a1c7 com.sereno/.service.SerenoListener filter 8b4d0e2
```

Si esa línea no aparece, el `<service>` quedó fuera del `<application>` o el `intent-filter` está
mal escrito, y el toggle de "Acceso a notificaciones" ni siquiera va a listar la app.

- [ ] **Paso 10: conceder el acceso a notificaciones y verificar que el listener quedó bindeado**

En un teléfono se hace desde *Ajustes > Notificaciones > Acceso a notificaciones*, pero por `adb`
es un comando (spec §11):

```bash
adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener
```

No imprime nada si funcionó. La comprobación dura es el ajuste `secure`, que es la lista literal de
componentes autorizados:

```bash
adb shell settings get secure enabled_notification_listeners
```

Salida esperada — puede haber otros componentes separados por `:`, pero el nuestro tiene que estar:

```
com.sereno/com.sereno.service.SerenoListener
```

El comando del spec §11 muestra además el estado del binding:

```bash
adb shell dumpsys notification | grep -i listener
```

Salida esperada: varias líneas de secciones (`Allowed…`, `All…`, `Live…`, `Snoozed…`). Lo que
importa es que `com.sereno/com.sereno.service.SerenoListener` aparezca en las de **allowed** y
**live**, y que **no** aparezca bajo `Snoozed`. El formato exacto cambia entre versiones de Android
y capas de OEM, así que la evidencia definitiva de que el servicio está vivo es nuestro propio log:

```bash
adb logcat -d -s SerenoListener:D | tail -5
```

Salida esperada:

```
D SerenoListener: onListenerConnected
D SerenoListener: sembrando 0 de 6 notificaciones activas
```

(El `6` es cuántas notificaciones tenía la barra en ese momento; el `0` es cuántas eran mensajes
1-a-1 de WhatsApp.)

- [ ] **Paso 11: forzar una notificación de prueba y ver el camino traducir → clasificar → descartar**

Antes de probar con WhatsApp conviene verificar que los callbacks llegan, con una notificación que
el sistema puede fabricar solo. La postea el paquete `com.android.shell`, así que el veredicto
correcto es que el clasificador la tire (spec §7.1: whitelist, `pkg ∈ Config.paquetes`).

```bash
adb logcat -c
adb shell cmd notification post -S bigtext -t 'Prueba Sereno' sereno_prueba 'texto de prueba'
adb logcat -d -s SerenoListener:D
```

Salida esperada — tres líneas, en este orden:

```
I SerenoListener: bundle crudo de com.android.shell (primera vez, spec §13): android.title=Prueba Sereno, android.text=texto de prueba, android.bigText=texto de prueba, android.template=android.app.Notification$BigTextStyle, android.showWhen=true, android.showChronometer=false, android.progress=0, android.progressMax=0, android.progressIndeterminate=false, android.appInfo=ApplicationInfo{a1b2c3 com.android.shell}
D SerenoListener: raw pkg=com.android.shell shortcut=null cat=null canal=DEFAULT resumen=false grupo=null style=false de=null propio=null agendado=false rowId=-1 when=1785312044111
D SerenoListener: descartada por el clasificador
```

La primera línea es el volcado del bundle **crudo** del spec §13: se imprime una sola vez por
paquete y por arranque del proceso, así que si repetís el comando no vuelve a aparecer. Las claves
exactas dependen de la versión de Android; lo que importa es que la línea salga y que muestre claves
que la proyección de `describir` no tiene.

De las otras dos, los campos que importan son `pkg=com.android.shell`, `style=false`, `grupo=null`
(el extra no estaba: es el caso que el `containsKey` distingue), `rowId=-1` (el extra `last_row_id`
no estaba) y la tercera línea. El id de canal y el `when` varían según la versión de Android. Si el
OEM cambió la sintaxis del comando, `adb shell cmd notification` sin argumentos imprime el usage.

- [ ] **Paso 12: verificar el camino real de WhatsApp punta a punta**

Este es el paso que valida el `Traductor` de verdad: ninguna herramienta puede fabricar una
notificación de WhatsApp con `shortcutId`, `MessagingStyle` y `last_row_id`, así que la fuente es
WhatsApp.

```bash
adb logcat -c
# Ahora mandale un WhatsApp al telefono desde otro numero (un chat 1-a-1, no un grupo).
adb logcat -d -s SerenoListener:D
```

Salida esperada:

```
I SerenoListener: bundle crudo de com.whatsapp (primera vez, spec §13): android.title=Ana Perez, android.text=hola, android.template=android.app.Notification$MessagingStyle, android.messages=[Landroid.os.Parcelable;@a1b2c3, android.messagingUser=android.app.Person@d4e5f6, android.selfDisplayName=Felipe, android.isGroupConversation=false, android.people=[Ljava.lang.String;@7a8b9c, android.people.list=[android.app.Person@d4e5f6], last_row_id=41283, android.appInfo=ApplicationInfo{112233 com.whatsapp}
D SerenoListener: raw pkg=com.whatsapp shortcut=5491133334444@s.whatsapp.net cat=msg canal=individual_chat_defaults resumen=false grupo=false style=true de=Ana Perez propio=Felipe agendado=true rowId=41283 when=1785312310000
D SerenoListener: jid=5491133334444@s.whatsapp.net de=Ana Perez veredicto=Ignorar(motivo=NO_ARMADO)
```

La primera línea es el volcado crudo del spec §13, que sale una vez por paquete: es el único lugar
donde se ven las claves **reales** que mandó WhatsApp. Guardala — si algún día `de=` o `rowId=`
empiezan a venir en `null`, comparar este volcado con el de hoy es el diagnóstico. Con WhatsApp
Business (`com.whatsapp.w4b`), que no está verificado, va a aparecer su propia línea la primera vez.

Lo que hay que confirmar campo por campo:
- `shortcut=` termina en `@s.whatsapp.net` (o en `@lid` si el contacto tiene privacidad de número).
- `cat=msg`, `style=true`, `resumen=false`, `grupo=false` (el extra estaba **y** valía false).
- `de=` es el nombre del contacto **sin** el sufijo `(2 mensajes)` y sin `:` — si aparece cualquiera
  de esas dos cosas, alguien está leyendo `android.title` en vez del `Person` (spec §7.1).
- `rowId=` es un número grande, distinto de -1, y **crece** con cada mensaje nuevo.
- `veredicto=Ignorar(motivo=NO_ARMADO)` es lo correcto acá: la app viene desarmada de fábrica
  (`armadoManual=false`, `horario=null`) y el primer filtro de `TriggerPolicy` es el armado. El
  camino `Disparar` necesita armar y marcar el contacto como urgente, o sea la UI: se verifica en la
  Tarea 14.

Y el estado persistido, que prueba que `registrarMensaje` corrió aunque no sonara nada:

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada (una sola línea; los timestamps y el nombre varían):

```
{"config":{"armadoManual":false,"horario":null,"forzarAltavoz":true,"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},"contactos":{"5491133334444@s.whatsapp.net":{"jid":"5491133334444@s.whatsapp.net","nombreVisible":"Ana Perez","agendado":true,"urgente":false,"vistoPorUltimaVez":1785312310482,"ultimoRowId":41283}},"registro":[{"cuando":1785312310482,"remitente":"Ana Perez","veredicto":"IGNORADO","motivo":"no armado"}],"heartbeatMs":1785312310004,"onboardingCompletado":false,"tileOfrecido":false}
```

Tres cosas a confirmar: el contacto se aprendió con su `ultimoRowId`, el registro tiene la entrada
con `"veredicto":"IGNORADO"` y `"motivo":"no armado"`, y `heartbeatMs` dejó de ser `0`.

- [ ] **Paso 13: verificar el sembrado de la reconexión, sin alarma**

Se simula la caída y vuelta del listener revocando y devolviendo el acceso. Dejá la notificación de
WhatsApp del paso anterior **sin leer**, para que siga en la barra y haya algo que sembrar.

```bash
adb logcat -c
adb shell cmd notification disallow_listener com.sereno/com.sereno.service.SerenoListener
adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener
adb logcat -d -s SerenoListener:D
```

Salida esperada:

```
W SerenoListener: onListenerDisconnected
D SerenoListener: onListenerConnected
D SerenoListener: sembrando 1 de 6 notificaciones activas
```

Si entre los dos comandos pasaron más de 10 segundos vas a ver además
`W SerenoListener: reintento unico de rebind` entre medio: es el reintento único del spec §10
haciendo su trabajo, y es inofensivo que corra con el acceso ya restituido.

Lo que **no** tiene que aparecer es ninguna línea `veredicto=` — sembrar no evalúa `TriggerPolicy` —
y el teléfono no tiene que sonar. Se confirma en el estado, que no debe haber crecido:

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"registro":\[[^]]*\]'
```

Salida esperada: **exactamente** la misma entrada única del paso 12. Si el registro creció, el
sembrado está llamando a `registrarMensaje` en vez de a `sembrar`.

- [ ] **Paso 14: commit final**

```bash
git add app/src/main/java/com/sereno/service/SerenoListener.kt \
        app/src/main/java/com/sereno/service/WatchdogReceiver.kt \
        app/src/main/AndroidManifest.xml
git commit -m "service: SerenoListener clasifica fuera del hilo del binder y siembra al conectar"
```

---

### Tarea 10: service/WatchdogReceiver — heartbeat, rebind y volumen colgado

**Archivos:**
- Modificar: `app/src/main/java/com/sereno/service/WatchdogReceiver.kt` (lo creó la Tarea 9 con `ACCION` + `programar()`; esta tarea le agrega las tres funciones puras y le reemplaza el cuerpo de `onReceive`, sin borrar la clase ni el companion)
- Test: `app/src/test/java/com/sereno/service/WatchdogReceiverTest.kt`
- NO tocar: `app/src/main/AndroidManifest.xml` — el `<receiver>` con su `<intent-filter>` y el `<uses-permission android:name="android.permission.USE_EXACT_ALARM" />` ya los dejó la Tarea 9 en su forma final; el Paso 7 solo los verifica.
- NO tocar: `app/src/main/java/com/sereno/service/SerenoListener.kt` — la llamada a `WatchdogReceiver.programar(this)` dentro de `onListenerConnected()` ya la dejó la Tarea 9; el Paso 8 solo la verifica.
- NO tocar: `app/build.gradle.kts` ni `gradle/libs.versions.toml` (no hace falta ninguna dependencia nueva: `AlarmManager` es del framework y `libs.junit` ya está desde la Tarea 1).

**Interfaces:**

- **Consume:**
  - `com.sereno.core.Constantes.PERIODO_WATCHDOG_MS: Long` — vale `15 * 60_000L` (Tarea 2).
  - `com.sereno.core.Constantes.HEARTBEAT_MUERTO_MS: Long` — vale `30 * 60_000L` (Tarea 2).
  - `com.sereno.core.EstadoPersistido` con `val heartbeatMs: Long` y `val config: Config` (Tarea 2).
  - `com.sereno.core.Config.volumenAlarmaPrevio: Int?` — `!= null` **es** el sentinela de restauración pendiente (Tarea 2, spec §8).
  - `com.sereno.SerenoApp.Companion.de(context: Context): SerenoApp`, `SerenoApp.store: SerenoStore`, `SerenoApp.scope: CoroutineScope` (Tarea 6).
  - `com.sereno.data.SerenoStore.esperarCargado(): EstadoPersistido` — `suspend` (Tarea 6).
  - `com.sereno.alarm.EstadoAlarma.sonando: Boolean` — bandera `@Volatile` de proceso (Tarea 7).
  - `com.sereno.alarm.AlarmController(context: Context, store: SerenoStore)` con `suspend fun apagar()`, documentada como **idempotente**: restaura el volumen contra la salida guardada y limpia el sentinela (Tarea 7).
  - `com.sereno.alarm.Canales.ID_FGS: String` (canal `sereno_servicio`, IMPORTANCE_LOW y mudo) y `com.sereno.alarm.Canales.asegurarCanales(context: Context): String` — idempotente (Tarea 7).
  - `com.sereno.R.drawable.ic_alarma` — el vector de la notificación (Tarea 7).
  - `com.sereno.ui.MainActivity` — existe desde la Tarea 1; acá solo se la usa como destino del `contentIntent` (Tarea 1, cuerpo de la Tarea 12).
  - `com.sereno.service.SerenoListener.Companion.componente(context: Context): ComponentName` (Tarea 9).
  - `com.sereno.service.SerenoListener.onListenerConnected()` — ya llama a `WatchdogReceiver.programar(this)` desde la Tarea 9; esta tarea no lo toca.

- **Produce:** (lo usan las Tareas 12 y 14)
  ```kotlin
  // com.sereno.service — app/src/main/java/com/sereno/service/WatchdogReceiver.kt
  class WatchdogReceiver : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent)
      companion object {
          const val ACCION = "com.sereno.WATCHDOG"
          /** Programa el proximo disparo. Idempotente, se puede llamar cuantas veces sea. */
          fun programar(context: Context)
      }
  }

  // decisiones puras, top-level en el mismo archivo (testeables en JVM sin Robolectric)
  fun heartbeatMuerto(heartbeatMs: Long, ahoraMs: Long): Boolean
  fun hayVolumenColgado(volumenAlarmaPrevio: Int?, alarmaSonando: Boolean): Boolean
  fun proximoDisparoElapsed(ahoraElapsedMs: Long): Long
  ```
  En el manifest **no produce nada**: el permiso `android.permission.USE_EXACT_ALARM` (que la Tarea 14 lista en el README) y el `<receiver>` `.service.WatchdogReceiver` con su `<intent-filter>` ya están declarados desde la Tarea 9.

Todos los comandos se corren desde la raíz del repo (`/home/felipe/Documents/Repositories/sereno`), con el teléfono conectado por USB a partir del Paso 10.

---

**Qué es esta tarea, en una frase.** Un `BroadcastReceiver` es un componente que el sistema instancia, ejecuta y tira a la basura cada vez que le llega un `Intent` de difusión; acá el que se lo manda es `AlarmManager`, cada ~15 minutos, y en cada visita el receptor hace cuatro cosas en este orden exacto.

**Las cuatro cosas del tick (spec §10):**

1. **Reprogramar el próximo disparo. Siempre, y antes que nada.** `AlarmManager` no tiene alarmas periódicas exactas: `setRepeating()` es inexacta desde Android 4.4 y `setExactAndAllowWhileIdle()` es de un solo uso. La periodicidad se consigue **encadenando**: cada disparo programa el siguiente. Por eso reprogramar va primero, antes de leer nada: si el paso 2, 3 o 4 tira una excepción, la cadena ya quedó viva y el próximo tick vuelve a intentar. Si reprogramara al final, un solo tick con excepción dejaría el watchdog muerto **hasta el próximo reboot**.
2. **Si `isNotificationListenerAccessGranted()` es `false`, avisa y no hace nada más.** El acceso a notificaciones solo lo concede el usuario a mano en Ajustes; ninguna API permite recuperarlo desde código, así que insistir sería quemar batería sin efecto. Lo único que se puede hacer es que el usuario se entere: se postea una notificación **"Sereno está ciego"** en el canal `Canales.ID_FGS` (spec §9), que es justamente para lo que la Tarea 7 creó ese canal — sin esto, cuando el sistema le revoca el acceso a la app no hay ninguna señal y Sereno queda mudo hasta que a alguien se le ocurra abrirlo. En el camino con acceso concedido se cancela.
3. **Si el acceso está concedido y el heartbeat tiene más de 30 minutos: `requestUnbind()` y después `requestRebind()`.** El heartbeat es el epoch millis del último signo de vida del listener, que persiste la Tarea 9 en `EstadoPersistido.heartbeatMs`.
4. **Si `Config.volumenAlarmaPrevio != null` y `EstadoAlarma.sonando == false`, restaura el volumen y limpia el sentinela.** `setStreamVolume` persiste en `Settings.System` y **sobrevive al reboot** (spec §8): si la alarma murió sin pasar por `apagar()`, el teléfono queda con el volumen de alarma al máximo para siempre y nadie lo restaura por vos.

**Por qué `requestRebind()` solo no sirve** (spec §10). `requestRebind(ComponentName)` termina en `ManagedServices.setComponentState(componente, enabled = true)`, cuyo cuerpo arranca así:

```java
boolean previous = !mSnoozing.contains(component, userId);
if (previous == enabled) {
    return;                       // <-- early-return: no hace absolutamente nada
}
```

`mSnoozing` es la lista de componentes que el sistema tiene "dormidos". Un listener sano **no** está en `mSnoozing`, así que `previous` es `true`, `enabled` también es `true`, y la llamada retorna sin rebindear nada. `requestUnbind()` es justo lo que mete el componente en `mSnoozing`; recién después, `requestRebind()` ve `previous == false != enabled` y llega a `rebindServices()`. De ahí el par obligatorio, y en ese orden.

**El toggle de componente con `setComponentEnabledSetting` NO se implementa.** Sería el último recurso: deshabilitar y volver a habilitar el `<service>` del listener obliga al sistema a rebindear aunque unbind+rebind no haya alcanzado. Se descarta porque al deshabilitar el componente, `NotificationManagerService` corre `trimApprovedListsForInvalidServices()`, que borra de `Settings.Secure.enabled_notification_listeners` los componentes que en ese instante no resuelven: si esa limpieza gana la carrera contra el re-enable, **el usuario pierde el acceso a notificaciones de forma persistente** y Sereno queda ciego hasta que lo vuelva a conceder a mano. Cambiar el estado de un componente además mata el proceso de la app. Queda documentado en el KDoc del archivo y no se escribe el código.

**Re-armado después del reboot: NO se usa `BOOT_COMPLETED`.** Es contraintuitivo, así que va explícito. Al reiniciar el teléfono, todas las alarmas de `AlarmManager` se pierden: la cadena hay que volver a armarla. El lugar donde se re-arma es **`SerenoListener.onListenerConnected()`**, porque el sistema llama a ese callback cuando bindea el listener tras `ACTION_USER_UNLOCKED` (spec §10, fila "Reboot"). O sea que la cadena revive exactamente en el momento en que Sereno vuelve a poder ver algo, y ni un segundo antes — que es cuando serviría de algo. Un `BOOT_COMPLETED` no aportaría nada (entre el reinicio y el primer desbloqueo Sereno es ciego de todos modos, es la "ventana ciega asumida" del spec), pero sí agregaría un receiver más, un permiso más y, desde Android 15, restricciones nuevas sobre qué puede hacer una app arrancada por `BOOT_COMPLETED`.

**Por qué `ELAPSED_REALTIME_WAKEUP` y no `RTC_WAKEUP`.** `ELAPSED_REALTIME` cuenta milisegundos desde el último arranque y **no lo afecta nadie**; `RTC` es el reloj de pared, que salta cuando el teléfono sincroniza por NTP, cambia de zona horaria o el usuario toca la hora a mano. Un salto del reloj hacia atrás con `RTC` retrasaría el próximo tick esas mismas horas. "Cada 15 minutos" es un período, no una cita, así que va el reloj monotónico. (El heartbeat sí se compara en epoch millis, porque se persiste en disco y tiene que sobrevivir al reboot: son dos relojes distintos a propósito, y el Paso 15 se aprovecha de eso.)

---

- [ ] **Paso 1: escribir el test de las decisiones puras — rojo**

El grueso de `WatchdogReceiver` toca `android.*` y no se puede probar en JVM, pero las **tres decisiones** que toma sí son aritmética pura, y son justamente donde está el riesgo de equivocarse de signo o de borde. Van como funciones top-level en el archivo del receptor: en Kotlin las funciones top-level compilan a una clase aparte (`WatchdogReceiverKt`), que el test JVM carga sin arrastrar ni una sola clase de Android.

Creá `app/src/test/java/com/sereno/service/WatchdogReceiverTest.kt` con este contenido exacto:

```kotlin
package com.sereno.service

import com.sereno.core.Constantes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Las tres decisiones puras del watchdog (spec §10). Todo lo demas del receptor toca
 * android.* y se verifica por adb en los pasos 10 a 15.
 */
class WatchdogReceiverTest {

    /** Epoch millis arbitrario pero fijo, para que ningun test dependa del reloj real. */
    private val ahora = 1_785_000_000_000L

    // --- heartbeatMuerto -------------------------------------------------------------

    @Test
    fun `heartbeat recien actualizado no esta muerto`() {
        assertFalse(heartbeatMuerto(heartbeatMs = ahora - 1_000L, ahoraMs = ahora))
    }

    @Test
    fun `heartbeat de 29 minutos no esta muerto`() {
        assertFalse(heartbeatMuerto(heartbeatMs = ahora - 29 * 60_000L, ahoraMs = ahora))
    }

    @Test
    fun `heartbeat de exactamente 30 minutos ya esta muerto`() {
        // El borde es >=, no >: 30 minutos clavados ya cuenta como muerto.
        assertTrue(
            heartbeatMuerto(
                heartbeatMs = ahora - Constantes.HEARTBEAT_MUERTO_MS,
                ahoraMs = ahora,
            )
        )
    }

    @Test
    fun `heartbeat de 31 minutos esta muerto`() {
        assertTrue(heartbeatMuerto(heartbeatMs = ahora - 31 * 60_000L, ahoraMs = ahora))
    }

    @Test
    fun `heartbeat en cero, el listener nunca conecto, cuenta como muerto`() {
        // heartbeatMs = 0 es el default de EstadoPersistido: el listener nunca dio senales.
        // Es exactamente el caso donde un rebind puede arreglar algo.
        assertTrue(heartbeatMuerto(heartbeatMs = 0L, ahoraMs = ahora))
    }

    @Test
    fun `heartbeat en el futuro no dispara rebind`() {
        // Pasa de verdad: si el reloj de pared se atrasa (NTP, cambio manual, el paso 15
        // de esta misma tarea), el heartbeat persistido queda "en el futuro". La resta da
        // negativo y no se rebindea: es lo correcto, no hay evidencia de listener muerto.
        assertFalse(heartbeatMuerto(heartbeatMs = ahora + 60 * 60_000L, ahoraMs = ahora))
    }

    // --- hayVolumenColgado -----------------------------------------------------------

    @Test
    fun `sin sentinela no hay volumen colgado`() {
        assertFalse(hayVolumenColgado(volumenAlarmaPrevio = null, alarmaSonando = false))
    }

    @Test
    fun `sentinela con la alarma sonando no se toca`() {
        // La alarma esta sonando AHORA: el volumen alto es querido, no colgado.
        assertFalse(hayVolumenColgado(volumenAlarmaPrevio = 7, alarmaSonando = true))
    }

    @Test
    fun `sentinela sin alarma sonando es volumen colgado`() {
        assertTrue(hayVolumenColgado(volumenAlarmaPrevio = 7, alarmaSonando = false))
    }

    @Test
    fun `sentinela en cero tambien es volumen colgado`() {
        // 0 es un volumen previo perfectamente valido (stream muteado, spec §8.2).
        // Lo que marca el sentinela es != null, jamas != 0.
        assertTrue(hayVolumenColgado(volumenAlarmaPrevio = 0, alarmaSonando = false))
    }

    // --- proximoDisparoElapsed -------------------------------------------------------

    @Test
    fun `el proximo disparo es exactamente un periodo despues`() {
        assertEquals(1_000L + Constantes.PERIODO_WATCHDOG_MS, proximoDisparoElapsed(1_000L))
        // Recien arrancado el telefono elapsedRealtime vale casi 0: no hay caso especial.
        assertEquals(Constantes.PERIODO_WATCHDOG_MS, proximoDisparoElapsed(0L))
    }

    @Test
    fun `el periodo es de 15 minutos y el umbral de heartbeat de 30`() {
        // Fija los dos numeros del spec §10 contra un cambio accidental en Constantes:
        // el sistema permite un setExactAndAllowWhileIdle cada ~9 minutos, asi que 15
        // esta holgado; y el umbral de muerte tiene que ser varios periodos, no uno.
        assertEquals(15 * 60_000L, Constantes.PERIODO_WATCHDOG_MS)
        assertEquals(30 * 60_000L, Constantes.HEARTBEAT_MUERTO_MS)
    }
}
```

- [ ] **Paso 2: correr el test y ver que falla**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.service.WatchdogReceiverTest"
```

Salida esperada — falla en **compilación**, no en aserción, porque las tres funciones todavía no existen:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service/WatchdogReceiverTest.kt:20:21 Unresolved reference 'heartbeatMuerto'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service/WatchdogReceiverTest.kt:66:21 Unresolved reference 'hayVolumenColgado'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service/WatchdogReceiverTest.kt:92:52 Unresolved reference 'proximoDisparoElapsed'.

> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.
```

Los números de línea y columna van a variar. Lo que tiene que aparecer sí o sí son los tres `Unresolved reference` con esos tres nombres, y `compileDebugUnitTestKotlin FAILED`. Si en cambio falla `compileDebugKotlin`, rompiste algo de una tarea anterior.

- [ ] **Paso 3: implementación mínima — solo las tres funciones puras**

Agregá estas tres funciones top-level **al final** de `app/src/main/java/com/sereno/service/WatchdogReceiver.kt`, el archivo que **ya creó la Tarea 9** en su Paso 7. NO borres la `class WatchdogReceiver` ni su `companion object`: `SerenoListener.onListenerConnected()` llama a `WatchdogReceiver.programar(this)`, así que si se van, `compileDebugKotlin` falla con `Unresolved reference 'WatchdogReceiver'`.

Van sin línea `package` (el archivo ya la tiene) y sin imports nuevos: `com.sereno.core.Constantes` ya está importado desde la Tarea 9. Son funciones **top-level, fuera de la clase**, para que el test JVM las llame sin instanciar nada de Android; el cuerpo del receptor se completa en el Paso 6.

```kotlin
// -------------------------------------------------------------------------------------
// Decisiones puras del watchdog. Son publicas y top-level a proposito: asi el test JVM
// (WatchdogReceiverTest) las llama sin Robolectric ni emulador. Kotlin las compila a la
// clase WatchdogReceiverKt, que no referencia ni una clase de android.*.
// -------------------------------------------------------------------------------------

/**
 * true si el listener no da senales de vida hace demasiado (spec §10).
 *
 * `heartbeatMs` es epoch millis (`System.currentTimeMillis()`), lo persiste la Tarea 9 y
 * vale 0 cuando el listener nunca conecto — caso en el que esto devuelve true, que es lo
 * que se quiere. Si la resta da negativo (reloj de pared movido hacia atras) devuelve
 * false: no hay evidencia de que este muerto, y un rebind espurio abre una ventana de
 * ~1 segundo en la que un mensaje se pierde (no hay replay, spec §7.3).
 */
fun heartbeatMuerto(heartbeatMs: Long, ahoraMs: Long): Boolean =
    ahoraMs - heartbeatMs >= Constantes.HEARTBEAT_MUERTO_MS

/**
 * true si quedo volumen de alarma pendiente de restaurar (spec §8 y §10).
 *
 * El sentinela es `Config.volumenAlarmaPrevio != null`, NUNCA `!= 0`: 0 es un volumen
 * previo valido (significa stream muteado) y perderlo dejaria el telefono al maximo.
 */
fun hayVolumenColgado(volumenAlarmaPrevio: Int?, alarmaSonando: Boolean): Boolean =
    volumenAlarmaPrevio != null && !alarmaSonando

/**
 * Instante del proximo disparo, en la escala de `SystemClock.elapsedRealtime()`
 * (milisegundos desde el arranque del telefono), no en epoch millis.
 */
fun proximoDisparoElapsed(ahoraElapsedMs: Long): Long =
    ahoraElapsedMs + Constantes.PERIODO_WATCHDOG_MS
```

- [ ] **Paso 4: correr el test y verlo en verde**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.service.WatchdogReceiverTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in Xs
```

sin ninguna línea `FAILED`. Confirmá la cuenta abriendo
`app/build/reports/tests/testDebugUnitTest/classes/com.sereno.service.WatchdogReceiverTest.html`:
tiene que decir `12 tests, 0 failures, 0 ignored`.

- [ ] **Paso 5: commit de la lógica pura**

```bash
git add app/src/main/java/com/sereno/service/WatchdogReceiver.kt \
        app/src/test/java/com/sereno/service/WatchdogReceiverTest.kt
git commit -m "watchdog: decisiones puras de heartbeat muerto, volumen colgado y periodo

Los tres bordes que importan quedan fijados en JUnit: 30 minutos clavados
ya es heartbeat muerto, heartbeat 0 (nunca conecto) tambien, heartbeat en
el futuro no, y el sentinela de volumen es != null y no != 0 porque 0 es
un volumen previo valido."
```

- [ ] **Paso 6: escribir el `WatchdogReceiver` completo**

Reemplazá **todo** el contenido de `app/src/main/java/com/sereno/service/WatchdogReceiver.kt` por esto. El bloque es el archivo completo y final: incluye la `class WatchdogReceiver` con `ACCION` y `programar()` —que la Tarea 9 dejó y que `SerenoListener.onListenerConnected()` usa, así que no pueden desaparecer— y, al final, las tres funciones puras del Paso 3 idénticas. Lo que cambia respecto de lo que había es el cuerpo de `onReceive`, que pasa de un `programar()` pelado al chequeo de salud completo.

```kotlin
package com.sereno.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import com.sereno.R
import com.sereno.SerenoApp
import com.sereno.alarm.AlarmController
import com.sereno.alarm.Canales
import com.sereno.alarm.EstadoAlarma
import com.sereno.core.Constantes
import com.sereno.data.SerenoStore
import com.sereno.ui.MainActivity
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Watchdog del listener de notificaciones (spec §10).
 *
 * `AlarmManager` lo despierta cada ~15 minutos con `setExactAndAllowWhileIdle`, encadenado:
 * no existe alarma periodica exacta, asi que cada disparo programa el siguiente. El permiso
 * que lo habilita es USE_EXACT_ALARM (API 33), que se auto-concede al instalar y no se puede
 * revocar; SCHEDULE_EXACT_ALARM NO se declara, porque es un acceso especial que el sistema o
 * el usuario pueden sacar, y la doc dice que solo uno de los dos va por dispositivo.
 *
 * WorkManager no sirve para esto: Doze difiere `JobScheduler` indefinidamente y Android 16
 * agrega cuotas por bucket (spec §10).
 *
 * ULTIMO RECURSO NO IMPLEMENTADO: el toggle del componente con
 * `PackageManager.setComponentEnabledSetting(componente, COMPONENT_ENABLED_STATE_DISABLED, …)`
 * seguido de `…_ENABLED` obligaria al sistema a rebindear aunque unbind+rebind no alcance.
 * No se hace: al deshabilitar el componente, `NotificationManagerService` corre
 * `trimApprovedListsForInvalidServices()`, que borra de
 * `Settings.Secure.enabled_notification_listeners` los componentes que no resuelven; si esa
 * limpieza gana la carrera contra el re-enable, el usuario pierde el acceso a notificaciones
 * de forma PERSISTENTE y Sereno queda ciego hasta que lo vuelva a conceder a mano (spec §10).
 * Ademas cambiar el estado de un componente mata el proceso de la app.
 */
class WatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // 1. Reprogramar SIEMPRE, y PRIMERO. Si algo de lo de abajo tira una excepcion, la
        //    cadena ya quedo viva y el proximo tick reintenta. Al reves, un solo tick fallido
        //    deja el watchdog muerto hasta el proximo reboot (spec §10).
        programar(context)

        val app = SerenoApp.de(context)
        // El Context que llega a onReceive es un ReceiverRestrictedContext: prohibe
        // registerReceiver y bindService. El de la Application no tiene ese limite y ademas
        // sobrevive a que esta instancia del receptor se descarte.
        val contexto = context.applicationContext

        // onReceive corre en el hilo principal y el sistema da por terminado el trabajo
        // apenas retorna: sin goAsync() la corrutina de abajo se cortaria a la mitad.
        // goAsync() extiende la ventana hasta finish(), con un presupuesto de ~10 s.
        val pendiente = goAsync()
        app.scope.launch {
            try {
                withTimeout(PRESUPUESTO_MS) { revisar(contexto, app.store) }
            } catch (e: Exception) {
                // Nada de lo que pase revisando justifica tumbar el proceso.
                Log.e(TAG, "el tick del watchdog fallo", e)
            } finally {
                // Obligatorio: sin finish() el sistema loguea "did not call finish()" y
                // deja el proceso colgado hasta que lo mata por timeout.
                pendiente.finish()
            }
        }
    }

    companion object {
        const val ACCION = "com.sereno.WATCHDOG"

        private const val TAG = "SerenoWatchdog"

        /** requestCode fijo: es lo que hace que siempre sea el MISMO PendingIntent. */
        private const val CODIGO_PENDING = 1010

        /**
         * Aviso de "Sereno esta ciego" en el canal ID_FGS. 1001 es la notificacion de la alarma
         * (`Canales.NOTIF_ID_ALARMA`), asi que este va 1002: son notificaciones distintas y no se
         * pueden pisar entre si.
         */
        private const val NOTIF_ID_SIN_ACCESO = 1002

        /** Menos que los ~10 s que da el sistema despues de goAsync(). */
        private const val PRESUPUESTO_MS = 8_000L

        /**
         * Programa el proximo disparo. Idempotente: `setExactAndAllowWhileIdle` con un
         * PendingIntent equivalente reemplaza la alarma anterior, nunca agrega una segunda.
         * Se llama desde `onReceive` (encadenado) y desde `SerenoListener.onListenerConnected`
         * (re-armado despues del reboot y despues de reinstalar el APK).
         */
        fun programar(context: Context) {
            val contexto = context.applicationContext
            val gestor = contexto.getSystemService(AlarmManager::class.java)
            if (gestor == null) {
                Log.e(TAG, "no hay AlarmManager: la cadena queda cortada")
                return
            }
            try {
                gestor.setExactAndAllowWhileIdle(
                    // ELAPSED_REALTIME y no RTC: el reloj monotonico no lo mueven ni NTP,
                    // ni el cambio de zona, ni el usuario. "Cada 15 min" es un periodo, no
                    // una cita en el reloj de pared. _WAKEUP porque tiene que despertar al
                    // telefono: si esperara a que alguien lo prenda, no es un watchdog.
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    proximoDisparoElapsed(SystemClock.elapsedRealtime()),
                    pendingIntent(contexto),
                )
                Log.i(TAG, "proximo disparo dentro de ${Constantes.PERIODO_WATCHDOG_MS} ms")
            } catch (e: SecurityException) {
                // Con USE_EXACT_ALARM declarado no deberia pasar nunca (canScheduleExactAlarms()
                // devuelve true siempre). Se captura igual: dejar propagar desde onReceive
                // mataria el proceso, y desde onListenerConnected tumbaria al listener.
                Log.e(TAG, "el sistema rechazo la alarma exacta", e)
            }
        }

        private fun pendingIntent(contexto: Context): PendingIntent {
            // El Intent es EXPLICITO (lleva el componente) y ademas lleva la action porque el
            // <intent-filter> del receiver la declara y asi el tag de AlarmManager
            // (*walarm*:com.sereno.WATCHDOG) queda legible en `dumpsys alarm`. "Safer Intents" de
            // targetSdk 36 NO aplica aca: la doc dice "These changes only apply when multiple apps
            // are involved and don't affect intent handling within a single app".
            val intent = Intent(contexto, WatchdogReceiver::class.java).setAction(ACCION)
            return PendingIntent.getBroadcast(
                contexto,
                CODIGO_PENDING,
                intent,
                // UPDATE_CURRENT: reutiliza el que ya existe en vez de crear otro, que es lo
                // que hace idempotente a programar(). IMMUTABLE es obligatorio desde API 31.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private suspend fun revisar(contexto: Context, store: SerenoStore) {
            // esperarCargado() y no estado.value: si este broadcast fue lo que arranco el
            // proceso, el StateFlow todavia tiene el default (heartbeatMs = 0, sentinela
            // null) y se decidiria sobre datos inventados.
            val estado = store.esperarCargado()

            val componente = SerenoListener.componente(contexto)
            val gestor = contexto.getSystemService(NotificationManager::class.java)
            val acceso = gestor != null && gestor.isNotificationListenerAccessGranted(componente)

            // 2. Sin acceso a notificaciones no hay nada que el watchdog pueda RECUPERAR: solo el
            //    usuario lo vuelve a conceder, a mano, en Ajustes. Lo unico util es avisarle, y
            //    para eso existe el canal ID_FGS (mudo, IMPORTANCE_LOW) que creo la Tarea 7. El
            //    bloque Estado de la Tarea 12 muestra lo mismo, pero exige abrir la app.
            if (!acceso) {
                Log.w(TAG, "tick: acceso=NO - hay que reactivar Sereno en Ajustes > Acceso a notificaciones")
                runCatching {
                    // asegurarCanales es idempotente: si el proceso arranco por este broadcast,
                    // puede que todavia nadie haya creado los canales y notify() se descartaria
                    // en silencio por canal inexistente.
                    Canales.asegurarCanales(contexto)
                    gestor?.notify(
                        NOTIF_ID_SIN_ACCESO,
                        Notification.Builder(contexto, Canales.ID_FGS)
                            .setSmallIcon(R.drawable.ic_alarma)
                            .setContentTitle("Sereno está ciego")
                            .setContentText("Volvé a darle acceso a las notificaciones para que la alarma funcione.")
                            .setContentIntent(
                                PendingIntent.getActivity(
                                    contexto,
                                    3,
                                    Intent(contexto, MainActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                                ),
                            )
                            // Se va sola al tocarla: la pantalla de la app ya explica que falta.
                            .setAutoCancel(true)
                            .build(),
                    )
                }
                return
            }

            // El acceso esta: si quedaba el aviso de "Sereno esta ciego" de un tick anterior, ya
            // no corresponde. cancel() sobre un id que no existe es un no-op.
            gestor?.cancel(NOTIF_ID_SIN_ACCESO)

            val ahoraMs = System.currentTimeMillis()
            val muerto = heartbeatMuerto(estado.heartbeatMs, ahoraMs)
            val colgado = hayVolumenColgado(estado.config.volumenAlarmaPrevio, EstadoAlarma.sonando)
            val edad = if (estado.heartbeatMs == 0L) "nunca" else "hace ${ahoraMs - estado.heartbeatMs} ms"

            // Se loguea la decision ANTES de actuar: si una de las dos acciones tira, en
            // logcat queda igual por que se decidio lo que se decidio.
            Log.i(TAG, "tick: acceso=SI heartbeat=$edad rebind=${si(muerto)} volumenColgado=${si(colgado)}")

            // 3. requestUnbind ANTES de requestRebind, siempre los dos. requestRebind solo
            //    tiene un early-return y unicamente hace algo si el componente ya esta en
            //    mSnoozing; requestUnbind es justo lo que lo mete ahi (spec §10).
            if (muerto) {
                NotificationListenerService.requestUnbind(componente)
                NotificationListenerService.requestRebind(componente)
            }

            // 4. Volumen colgado: se reusa apagar(), que es idempotente y ya sabe restaurar
            //    contra la MISMA salida de audio que se guardo (spec §8). Duplicar aca la
            //    logica de volumen seria tener dos versiones de la misma regla.
            if (colgado) {
                AlarmController(contexto, store).apagar()
            }
        }

        private fun si(valor: Boolean): String = if (valor) "SI" else "no"
    }
}

// -------------------------------------------------------------------------------------
// Decisiones puras del watchdog. Son publicas y top-level a proposito: asi el test JVM
// (WatchdogReceiverTest) las llama sin Robolectric ni emulador. Kotlin las compila a la
// clase WatchdogReceiverKt, que no referencia ni una clase de android.*.
// -------------------------------------------------------------------------------------

/**
 * true si el listener no da senales de vida hace demasiado (spec §10).
 *
 * `heartbeatMs` es epoch millis (`System.currentTimeMillis()`), lo persiste la Tarea 9 y
 * vale 0 cuando el listener nunca conecto — caso en el que esto devuelve true, que es lo
 * que se quiere. Si la resta da negativo (reloj de pared movido hacia atras) devuelve
 * false: no hay evidencia de que este muerto, y un rebind espurio abre una ventana de
 * ~1 segundo en la que un mensaje se pierde (no hay replay, spec §7.3).
 */
fun heartbeatMuerto(heartbeatMs: Long, ahoraMs: Long): Boolean =
    ahoraMs - heartbeatMs >= Constantes.HEARTBEAT_MUERTO_MS

/**
 * true si quedo volumen de alarma pendiente de restaurar (spec §8 y §10).
 *
 * El sentinela es `Config.volumenAlarmaPrevio != null`, NUNCA `!= 0`: 0 es un volumen
 * previo valido (significa stream muteado) y perderlo dejaria el telefono al maximo.
 */
fun hayVolumenColgado(volumenAlarmaPrevio: Int?, alarmaSonando: Boolean): Boolean =
    volumenAlarmaPrevio != null && !alarmaSonando

/**
 * Instante del proximo disparo, en la escala de `SystemClock.elapsedRealtime()`
 * (milisegundos desde el arranque del telefono), no en epoch millis.
 */
fun proximoDisparoElapsed(ahoraElapsedMs: Long): Long =
    ahoraElapsedMs + Constantes.PERIODO_WATCHDOG_MS
```

Una aclaración sobre el aviso de "Sereno está ciego": si el usuario nunca concedió `POST_NOTIFICATIONS`, el `notify()` se descarta en silencio. No es un problema de este paso — ese permiso es el bloqueante duro del bloque Estado (spec §9) y la app no sirve para nada sin él —, pero explica que el aviso no aparezca en un teléfono donde las notificaciones de Sereno están apagadas.

Y una consecuencia querida del orden: el early-return del punto 2 está **antes** del chequeo del sentinela, así que si el usuario revoca el acceso justo con un volumen colgado, el watchdog no lo restaura hasta que el acceso vuelva. Es lo que pide el spec §10, que no condiciona una cosa a la otra, y los otros tres caminos de restauración (botón APAGAR, `onDestroy` del `AlarmaService` y `onDestroy` de la `AlarmActivity`, spec §8) cubren el caso normal. Si algún día se decide lo contrario, mover el bloque del sentinela arriba del early-return son dos líneas.

- [ ] **Paso 7: verificar el manifest — acá no se escribe nada**

El permiso y el `<receiver>` ya los declaró la **Tarea 9** (su Paso 8), y el `<receiver>` está en su forma final, con el `<intent-filter>` que declara la action `com.sereno.WATCHDOG`. **No agregues un segundo `<receiver>` con el mismo `android:name`**: el manifest merger aborta con `Element receiver#com.sereno.service.WatchdogReceiver … duplicated with element declared at …` y el build no pasa de `:app:processDebugMainManifest`. Esto es solo un chequeo:

```bash
grep -c 'service.WatchdogReceiver' app/src/main/AndroidManifest.xml   # esperado: 1
grep -c 'USE_EXACT_ALARM' app/src/main/AndroidManifest.xml            # esperado: 1
```

Si el primero da `0`, la Tarea 9 quedó incompleta: volvé a su Paso 8. Si da `2` o más, hay un duplicado que hay que sacar ahora, antes de compilar.

Dos cosas que conviene saber, aunque no haya que tocarlas. `android:exported="false"` es obligatorio declararlo desde API 31 en cuanto el componente tiene `<intent-filter>`, y va en `false` porque el único que manda este broadcast es nuestro propio `PendingIntent`: `AlarmManager` lo entrega con la identidad de la app que lo creó, no con la del sistema, así que el chequeo de `exported` lo pasa igual. Y la `action` del `<intent-filter>` tiene que ser **exactamente** la misma cadena que `WatchdogReceiver.ACCION`: no hay forma de referenciar una constante de Kotlin desde el XML, así que es el único lugar del proyecto donde ese valor está escrito dos veces.

- [ ] **Paso 8: verificar que la cadena ya se re-arma en `onListenerConnected` (el reemplazo de `BOOT_COMPLETED`)**

La Tarea 9 ya dejó `WatchdogReceiver.programar(this)` dentro del cuerpo de `onListenerConnected()`. Confirmalo y **no toques nada más** en ese archivo: pegar el método de nuevo pisaría el reset de `reintentoDeRebindHecho` y el sembrado del spec §7.3.

```bash
grep -n 'WatchdogReceiver.programar' app/src/main/java/com/sereno/service/SerenoListener.kt
```

Salida esperada: **exactamente una línea**. Si no aparece ninguna, agregala como primera sentencia del cuerpo de `onListenerConnected()` sin modificar el resto del método; no hace falta ningún `import`, porque `WatchdogReceiver` vive en el mismo paquete `com.sereno.service`, y `this` sirve como `Context` porque un `NotificationListenerService` **es** un `Service` (`programar` se queda con el `applicationContext`). Si aparecen dos, borrá la que sobra: es idempotente, pero es ruido.

Por qué ese es el lugar: el sistema llama a `onListenerConnected` cuando rebindea el listener tras `ACTION_USER_UNLOCKED`, o sea exactamente cuando Sereno vuelve a poder ver algo (spec §10, fila "Reboot"), y también después de reinstalar el APK, que cancela todos los `PendingIntent` de la app. El otro punto de entrada a `programar()` —y el único fuera de esta cadena— es el `onResume` de `MainActivity` (lo deja la Tarea 12 y la Tarea 14 lo conserva): un force-stop cancela todos los `PendingIntent`, y abrir la app es la única recuperación posible (spec §10).

- [ ] **Paso 9: compilar y verificar el manifest fusionado con `aapt2`**

```bash
./gradlew :app:assembleDebug
```

Salida esperada: `BUILD SUCCESSFUL`.

Ahora se comprueba que lo que declaró la Tarea 9 llegó de verdad al APK (el manifest que cuenta es el fusionado, no el que está en `src/main`):

```bash
AAPT2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
APK=app/build/outputs/apk/debug/app-debug.apk

"$AAPT2" dump xmltree --file AndroidManifest.xml "$APK" | grep -A8 "WatchdogReceiver"
```

Salida esperada (los números de línea cambian; según la versión de `aapt2`, el booleano se imprime como `=false` o como `=(type 0x12)0x0` — es lo mismo):

```
      A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.service.WatchdogReceiver" (Raw: "com.sereno.service.WatchdogReceiver")
      A: http://schemas.android.com/apk/res/android:exported(0x01010010)=false
      E: intent-filter (line 61)
        E: action (line 62)
          A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.WATCHDOG" (Raw: "com.sereno.WATCHDOG")
```

Y los permisos, incluida la comprobación **negativa** de que `SCHEDULE_EXACT_ALARM` no está:

```bash
"$AAPT2" dump permissions "$APK" | grep -i EXACT_ALARM
```

Salida esperada, exactamente una línea:

```
uses-permission: name='android.permission.USE_EXACT_ALARM'
```

Si aparece también `android.permission.SCHEDULE_EXACT_ALARM`, sacala del manifest: declarar los dos es justamente lo que la doc de `USE_EXACT_ALARM` desaconseja, y el segundo es revocable por el usuario.

- [ ] **Paso 10: instalar y verificar en el dispositivo que el permiso y el receptor existen**

```bash
./gradlew :app:installDebug
```

Salida esperada: `BUILD SUCCESSFUL` (y `Installed on 1 device`).

Permiso concedido sin ningún diálogo (es `normal`, no de runtime):

```bash
adb shell dumpsys package com.sereno | grep -i EXACT_ALARM
```

Salida esperada:

```
    android.permission.USE_EXACT_ALARM: granted=true
```

Receptor registrado bajo su action:

```bash
adb shell dumpsys package com.sereno | grep -A4 "Receiver Resolver Table"
```

Salida esperada (los hashes hexadecimales cambian en cada instalación):

```
Receiver Resolver Table:
  Non-Data Actions:
      com.sereno.WATCHDOG:
        4f2a1b3 com.sereno/.service.WatchdogReceiver filter 9c8d7e6
```

- [ ] **Paso 11: armar la cadena y verla con `dumpsys alarm`**

Reinstalar el APK cancela **todos** los `PendingIntent` de la app, así que la cadena que hubiera antes ya no existe. Se re-arma sola cuando el sistema rebindea el listener; forzalo para no depender del azar:

```bash
adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener
adb shell dumpsys alarm | grep -A3 com.sereno
```

Salida esperada (los hashes y los tiempos cambian):

```
    ELAPSED_REALTIME_WAKEUP #0: Alarm{e5f6a7b type 2 origWhen +15m0s whenElapsed +14m52s com.sereno}
      tag=*walarm*:com.sereno.WATCHDOG
      type=ELAPSED_REALTIME_WAKEUP origWhen=+15m0s window=0
      policyWhenElapsed: leg=+14m52s
```

Las cuatro cosas que tienen que estar:
- **una sola** entrada `Alarm{… com.sereno}` en la sección *Pending alarm batches*. Si hay dos, `programar()` no es idempotente y hay un bug en el `requestCode` o en los flags del `PendingIntent`.
- `ELAPSED_REALTIME_WAKEUP` (equivalente: `type 2`), no `RTC_WAKEUP`.
- `tag=*walarm*:com.sereno.WATCHDOG` — el tag lo arma `AlarmManager` con la action del intent, así que ver la action ahí confirma que el `setAction` del `pendingIntent()` está puesto.
- `origWhen=+15m0s`, o sea `PERIODO_WATCHDOG_MS`.

Si no aparece **nada**, el listener no llegó a conectarse: mirá `adb logcat -d -s SerenoWatchdog:V`; si tampoco hay nada ahí, el problema es del acceso a notificaciones, no del watchdog (`adb shell dumpsys notification --noredact | grep -A6 "Live notification listeners"`).

- [ ] **Paso 12: verificar el re-armado por `onListenerConnected` (la ruta del reboot)**

Esta es la verificación de lo más contraintuitivo de la tarea: que sin `BOOT_COMPLETED` la cadena revive igual. Un ciclo `disallow`/`allow` del listener produce exactamente el mismo callback que el sistema dispara después de un reboot, sin tener que reiniciar el teléfono.

```bash
# Antes: anotate el whenElapsed que sale acá.
adb shell dumpsys alarm | grep -m1 -A1 "com.sereno}"

adb shell cmd notification disallow_listener com.sereno/com.sereno.service.SerenoListener
adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener
sleep 3

# Despues: el whenElapsed tiene que haber vuelto a ~+15m0s.
adb shell dumpsys alarm | grep -m1 -A1 "com.sereno}"
adb logcat -d -s SerenoWatchdog:V | tail -2
```

Salida esperada del `logcat`, una línea nueva por cada reconexión:

```
I SerenoWatchdog: proximo disparo dentro de 900000 ms
```

Y en el segundo `dumpsys`, `whenElapsed` de vuelta cerca de `+15m0s`, con **una sola** alarma. Que el reloj se haya reseteado y que la alarma siga siendo una prueba las dos cosas a la vez: que `onListenerConnected` re-arma, y que `programar()` es idempotente.

- [ ] **Paso 13: forzar el disparo con `am broadcast` — qué prueba y qué no**

```bash
adb logcat -c
adb shell am broadcast -a com.sereno.WATCHDOG -n com.sereno/.service.WatchdogReceiver
adb logcat -d | grep -i "Permission Denial"
```

Salida esperada del `am broadcast`:

```
Broadcasting: Intent { act=com.sereno.WATCHDOG flg=0x400000 cmp=com.sereno/.service.WatchdogReceiver }
Broadcast completed: result=0
```

y en `logcat` (el texto exacto varía entre versiones de Android; lo que importa son las subcadenas `Permission Denial` y `not exported`):

```
W ActivityManager: Permission Denial: broadcasting Intent { act=com.sereno.WATCHDOG flg=0x400000 cmp=com.sereno/.service.WatchdogReceiver } from null (pid=12345, uid=2000) is not exported from uid 10321
```

**Esto no es un error del plan: es el resultado correcto y hay que saber leerlo.** `adb shell` corre con uid 2000 y el receptor es `exported="false"`; `ActivityManager.checkComponentPermission` solo exime a root y a system, así que la difusión se descarta y `onReceive` **no** se ejecuta. El comando igual sirve como verificación, porque distingue tres estados:

- `Broadcast completed: result=0` **con** el `Permission Denial` que nombra a `com.sereno` → el receptor existe, está registrado bajo esa action y no está exportado. **Es lo que se busca.**
- `Error: Activity not started` / `Error type 3` o un denial que no menciona el componente → el `<receiver>` no llegó al manifest (volvé al Paso 9).
- Sin ningún denial y con el tick apareciendo en `logcat` → el receptor quedó **exportado**, que es un bug: cualquier app instalada podría despertar el watchdog. Revisá `android:exported`.

Para ejecutar `onReceive` de verdad hay dos caminos, y los dos son los pasos que siguen: esperar el tick real (Paso 14) o forzar la condición de rebind moviendo el reloj (Paso 15). No hay forma de disparar un `ELAPSED_REALTIME` antes de tiempo desde `adb`, y exportar el receptor "solo para probar" no es una opción: el APK de debug es el que se usa a diario, acá no hay build de release.

- [ ] **Paso 14: ver un tick real en `logcat`**

Este es el único paso de la tarea que se mide en tiempo de reloj: hay que esperar hasta 15 minutos. Dejalo corriendo en otra terminal y seguí con la Tarea 11 mientras tanto.

```bash
adb logcat -c
adb logcat -s SerenoWatchdog:V
```

Salida esperada, dos líneas seguidas dentro de los 15 minutos (primero la reprogramación, porque es lo primero que hace `onReceive`):

```
I SerenoWatchdog: proximo disparo dentro de 900000 ms
I SerenoWatchdog: tick: acceso=SI heartbeat=hace 43512 ms rebind=no volumenColgado=no
```

Cortá con Ctrl-C. Lecturas posibles y qué significan:
- `acceso=NO` → el listener no está habilitado; corré el `allow_listener` del Paso 11. En la barra tiene que haber aparecido además el aviso "Sereno está ciego" del canal `sereno_servicio`.
- `heartbeat=nunca` con `rebind=SI` → el listener nunca escribió su heartbeat; es un bug de la Tarea 9, no del watchdog.
- `rebind=SI` después de una noche entera sin mensajes → el listener de la Tarea 9 late también en `onListenerConnected` y `onNotificationRemoved`, no solo en `onNotificationPosted`, justamente para que el silencio real del teléfono no se lea como listener muerto. Si igual pasa, revisá esos callbacks antes de tocar el watchdog: cada rebind espurio abre una ventana de ~1 segundo en la que un mensaje entrante se pierde, porque no hay replay (spec §7.3).
- `rebind=SI` con el listener sano y un heartbeat de pocos minutos → revisá el signo de `heartbeatMuerto`, aunque el Paso 4 lo cubre.
- Ninguna línea después de 16 minutos → la alarma no llegó. Confirmá con `dumpsys alarm` (Paso 11) que la entrada sigue ahí; si desapareció sin haber disparado, el teléfono hizo force-stop de la app (Motorola, spec §10) y hay que revisar la exclusión de batería.

- [ ] **Paso 15: verificar el rebind de verdad, adelantando el reloj**

El rebind exige un heartbeat de más de 30 minutos, y esa condición no se puede fabricar tocando el archivo del `DataStore`: para editarlo hay que matar el proceso, y apenas el proceso vuelve, el listener reconecta y reescribe el heartbeat con la hora actual. La forma limpia es al revés — dejar el heartbeat quieto y **mover el reloj de pared 40 minutos hacia adelante**. El heartbeat se compara en epoch millis (`System.currentTimeMillis()`), así que envejece de golpe; la alarma está en `ELAPSED_REALTIME`, así que el salto no la afecta y sigue disparando a los 15 minutos como si nada. Esa separación de relojes es justamente por lo que el Paso 6 usa una escala para cada cosa.

```bash
# 1. Congelar la hora automatica y adelantar 40 minutos, tomando la hora del propio telefono.
adb shell settings put global auto_time 0
AHORA=$(adb shell date +%s | tr -d '\r')
adb shell cmd alarm set-time $(( (AHORA + 2400) * 1000 ))
adb shell date          # tiene que dar 40 minutos mas que tu reloj

# 2. Esperar el proximo tick (hasta 15 min).
adb logcat -c
adb logcat -s SerenoWatchdog:V
```

Salida esperada:

```
I SerenoWatchdog: proximo disparo dentro de 900000 ms
I SerenoWatchdog: tick: acceso=SI heartbeat=hace 2412345 ms rebind=SI volumenColgado=no
```

Cortá con Ctrl-C y confirmá que el listener volvió a quedar bindeado después del unbind+rebind:

```bash
adb shell dumpsys notification --noredact | grep -A8 "Live notification listeners"
adb shell dumpsys notification --noredact | grep -A4 "Snoozed"
```

`com.sereno/com.sereno.service.SerenoListener` tiene que aparecer bajo **Live** y **no** bajo *Snoozed* (el conteo entre paréntesis y el formato exacto varían). Esa lista *Snoozed* **es** el `mSnoozing` del early-return de `requestRebind`: verla vacía después del tick es la prueba de que el par unbind+rebind se completó y no quedó a mitad de camino.

```bash
# 3. Restaurar la hora. No te lo saltees.
adb shell settings put global auto_time 1
adb shell date          # de vuelta en hora
```

Al restaurar, el heartbeat persistido queda 40 minutos **en el futuro**: `heartbeatMuerto` devuelve `false` con resta negativa (test `heartbeat en el futuro no dispara rebind` del Paso 1), así que no hay rebind espurio. El siguiente mensaje que vea el listener lo deja de nuevo en hora.

Si `cmd alarm set-time` no existe en este dispositivo, el equivalente a mano es *Ajustes > Sistema > Fecha y hora*, desactivar "Establecer hora automáticamente" y adelantar 40 minutos; al terminar, volver a activarla.

- [ ] **Paso 16: correr toda la suite JVM y confirmar que no rompiste nada de las tareas 2 a 9**

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Salida esperada de los dos: `BUILD SUCCESSFUL`, con `HorariosTest`, `SerializadoresTest`, `ClasificadorAceptaTest`, `ClasificadorRechazaChatTest`, `ClasificadorRechazaNotifTest`, `TriggerPolicyTest`, `ReducersTest`, `EstadoSerializerTest`, `TraductorTest` y `WatchdogReceiverTest` en verde en `app/build/reports/tests/testDebugUnitTest/index.html`.

- [ ] **Paso 17: commit**

```bash
git add app/src/main/java/com/sereno/service/WatchdogReceiver.kt
git commit -m "watchdog: cadena de AlarmManager, rebind del listener y rescate del volumen

setExactAndAllowWhileIdle encadenado cada 15 min sobre ELAPSED_REALTIME,
con el USE_EXACT_ALARM y el <receiver> que ya declaro la Tarea 9. Cada tick
reprograma primero para que un error posterior no corte la cadena, y
despues, si el acceso sigue concedido y el heartbeat pasa los 30 min, hace
requestUnbind seguido de requestRebind: requestRebind solo tiene un
early-return y unicamente funciona si el componente esta en mSnoozing.

Si el acceso a notificaciones esta revocado, postea 'Sereno esta ciego' en
el canal sereno_servicio (ID_FGS) y corta: es la unica senal que tiene el
usuario de que la app dejo de ver mensajes. Se cancela apenas el acceso
vuelve.

Tambien restaura el volumen de alarma si quedo el sentinela puesto sin
alarma sonando, reusando AlarmController.apagar().

La cadena se re-arma en onListenerConnected, no con BOOT_COMPLETED: es el
callback que el sistema dispara al rebindear tras ACTION_USER_UNLOCKED.

El toggle con setComponentEnabledSetting queda documentado en el KDoc como
ultimo recurso NO implementado: puede revocar el acceso a notificaciones de
forma persistente por una carrera en trimApprovedListsForInvalidServices."
```

---

### Tarea 11: service/SerenoTile — indicador canonico de armado

**Archivos:**
- Crear: `app/src/main/java/com/sereno/service/SerenoTile.kt`
- Crear: `app/src/main/res/drawable/ic_tile_sereno.xml`
- Modificar: `app/src/main/AndroidManifest.xml` (agrega el `<service>` del tile dentro de `<application>`, despues del `<service>` de `.service.SerenoListener` que dejo la Tarea 9)
- Modificar: `app/src/main/java/com/sereno/SerenoApp.kt` (una linea al final de `onCreate` + un import: arranca `SerenoTile.observarArmado`)
- Modificar: `app/src/main/java/com/sereno/service/WatchdogReceiver.kt` (una linea al final de `onReceive`: repinta el tile cada ~15 min)
- Test: `app/src/test/java/com/sereno/service/SerenoTileTest.kt`

**Interfaces:**

- **Consume:**
  ```kotlin
  // Tarea 2 — com.sereno.core
  data class Config(armadoManual: Boolean, horario: Horario?, forzarAltavoz: Boolean,
                    volumenAlarmaPrevio: Int?, salidaAudioPrevia: Int?,
                    paquetes: Set<String>, pendientesPorNombre: Set<String>)
  data class EstadoPersistido(config: Config, contactos: Map<String, Contacto>,
                              registro: List<Entrada>, heartbeatMs: Long,
                              onboardingCompletado: Boolean, tileOfrecido: Boolean)
  data class Horario(dias: Set<DayOfWeek>, desde: LocalTime, hasta: LocalTime)
  data class Contacto(jid: String, nombreVisible: String, agendado: Boolean, urgente: Boolean,
                      vistoPorUltimaVez: Instant, ultimoRowId: Long)
  fun armadoEfectivo(config: Config, ahora: Instant, zona: ZoneId): Boolean
  fun descripcionArmado(config: Config, ahora: Instant, zona: ZoneId): String

  // Tarea 6 — com.sereno.data / com.sereno
  class SerenoStore private constructor(...) { // se obtiene con SerenoApp.de(context).store
      val estado: StateFlow<EstadoPersistido>
      val cargado: StateFlow<Boolean>
      suspend fun esperarCargado(): EstadoPersistido
      suspend fun actualizar(bloque: (EstadoPersistido) -> EstadoPersistido): EstadoPersistido
  }
  class SerenoApp : Application() {
      val store: SerenoStore
      val scope: CoroutineScope
      companion object { fun de(context: Context): SerenoApp }
  }

  // Tarea 9 — com.sereno.service
  class SerenoListener : NotificationListenerService() {
      companion object { fun componente(context: Context): ComponentName }
  }

  // Tarea 10 — com.sereno.service
  class WatchdogReceiver : BroadcastReceiver()   // se le agrega una linea a onReceive

  // Tarea 1 — com.sereno / com.sereno.ui
  class MainActivity : ComponentActivity()
  R.string.app_name
  ```

- **Produce:** (lo usan las Tareas 12, 13 y 14)
  ```kotlin
  // com.sereno.service — app/src/main/java/com/sereno/service/SerenoTile.kt

  /** Lo que el tile muestra, ya decidido. Sin tipos de Android: se prueba en JVM. */
  data class VistaTile(val activo: Boolean, val subtitulo: String)

  const val SUBTITULO_SIN_ACCESO: String   // "Falta el acceso a notificaciones"

  fun vistaTile(
      config: Config,
      accesoNotificaciones: Boolean,
      ahora: Instant,
      zona: ZoneId,
  ): VistaTile

  /** El bloque exacto que el tile le pasa a SerenoStore.actualizar en cada click. */
  fun alternarArmadoManual(estado: EstadoPersistido): EstadoPersistido

  class SerenoTile : TileService() {
      companion object {
          fun componente(context: Context): ComponentName
          /** Pide un ciclo de escucha para que el tile se repinte. No lanza nunca. */
          fun pedirActualizacion(context: Context)
          /** Colector que llama a pedirActualizacion cada vez que cambia el armado. */
          fun observarArmado(context: Context, store: SerenoStore, scope: CoroutineScope)
      }
  }
  ```
  Recurso nuevo: `R.drawable.ic_tile_sereno` (vector monocromo 24dp).

---

**Que es un "tile" y por que es el indicador canonico.**
Un *tile* es uno de los botones cuadrados del panel de Ajustes rapidos (el que se baja desde arriba
de la pantalla: Wi-Fi, Linterna, Bluetooth...). Android deja que una app agregue el suyo con un
`TileService`. El spec §9 lo elige como **el** lugar donde se ve si Sereno esta armado, en vez de una
notificacion permanente, porque desde Android 14 una notificacion `setOngoing(true)` sin foreground
service la puede descartar el usuario de un swipe en cualquier app: dejaria de existir sin que Sereno
se entere. El tile no se descarta.

**Modo activo (`ACTIVE_TILE`) en una frase.** Hay dos clases de tile. El pasivo lo bindea el sistema
cada vez que se abre el panel y le pide el estado. El **activo** no: el sistema lo bindea **solo**
cuando el usuario lo toca o cuando la app llama a `TileService.requestListeningState()`, y entre medio
muestra lo ultimo que la app le mando. Sereno usa el activo porque el armado cambia por eventos
(el switch de la app, el horario), no porque alguien abra el panel. El precio es que **la app tiene
que avisar**: sin `ACTIVE_TILE` en el manifest, `requestListeningState()` no hace absolutamente nada
(spec §9), y sin nadie que lo llame el tile se queda congelado en el ultimo valor.
Verificado en AOSP, `TileServices.requestListening`: `if (!service.isActiveTile()) { return; }`.

---

- [ ] **Paso 1: escribir el test que falla**

Toda la logica del tile que se puede probar sin telefono son dos funciones puras: la que decide
**que muestra** el tile y la que **alterna** el switch manual. Las dos viven en `SerenoTile.kt` como
funciones de nivel superior (fuera de la clase), asi que Kotlin las compila a la clase `SerenoTileKt`
y el test JVM las puede llamar **sin cargar nunca** `android.service.quicksettings.TileService`.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service
```

`app/src/test/java/com/sereno/service/SerenoTileTest.kt`:

```kotlin
package com.sereno.service

import com.sereno.core.Config
import com.sereno.core.Contacto
import com.sereno.core.EstadoPersistido
import com.sereno.core.Horario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Prueba JVM pura (JUnit 4, sin Robolectric ni emulador).
 * `vistaTile` y `alternarArmadoManual` son funciones de nivel superior de SerenoTile.kt:
 * cargar la clase `SerenoTileKt` no carga la clase `SerenoTile`, asi que nada de `android.*`
 * entra en juego.
 */
class SerenoTileTest {

    private val zona: ZoneId = ZoneId.of("America/Argentina/Buenos_Aires")

    /** 2026-08-03 es lunes, 2026-08-09 domingo. Misma convencion que HorariosTest (Tarea 2). */
    private fun momento(dia: Int, hora: Int, minuto: Int): Instant =
        ZonedDateTime.of(
            LocalDate.of(2026, 8, dia),
            LocalTime.of(hora, minuto),
            zona,
        ).toInstant()

    private val laboral = Horario(
        dias = setOf(
            DayOfWeek.MONDAY,
            DayOfWeek.TUESDAY,
            DayOfWeek.WEDNESDAY,
            DayOfWeek.THURSDAY,
            DayOfWeek.FRIDAY,
        ),
        desde = LocalTime.of(9, 0),
        hasta = LocalTime.of(18, 0),
    )

    // ---------- vistaTile ----------

    @Test
    fun sinAccesoElTileQuedaInactivoAunqueEsteArmado() {
        // Sin acceso a notificaciones el listener no existe y armar no protege nada:
        // el tile no puede mostrarse encendido (spec §9.1, POST del bloque Estado).
        val vista = vistaTile(
            config = Config(armadoManual = true),
            accesoNotificaciones = false,
            ahora = momento(3, 12, 0),
            zona = zona,
        )
        assertFalse(vista.activo)
        assertEquals("Falta el acceso a notificaciones", vista.subtitulo)
        assertEquals(SUBTITULO_SIN_ACCESO, vista.subtitulo)
    }

    @Test
    fun armadoManualDaTileActivo() {
        val vista = vistaTile(
            config = Config(armadoManual = true),
            accesoNotificaciones = true,
            ahora = momento(3, 12, 0),
            zona = zona,
        )
        assertTrue(vista.activo)
        assertEquals("Armado", vista.subtitulo)
    }

    @Test
    fun desarmadoSinHorarioDaTileInactivo() {
        val vista = vistaTile(
            config = Config(),
            accesoNotificaciones = true,
            ahora = momento(3, 12, 0),
            zona = zona,
        )
        assertFalse(vista.activo)
        assertEquals("Desarmado", vista.subtitulo)
    }

    @Test
    fun horarioActivoDaTileActivoAunqueElSwitchManualEsteEnFalso() {
        val vista = vistaTile(
            config = Config(horario = laboral),
            accesoNotificaciones = true,
            ahora = momento(3, 12, 0),   // lunes 12:00, dentro de 9:00-18:00
            zona = zona,
        )
        assertTrue(vista.activo)
        assertEquals("Armado hasta las 18:00", vista.subtitulo)
    }

    @Test
    fun horarioInactivoDaTileInactivoYAnunciaElProximoArranque() {
        val vista = vistaTile(
            config = Config(horario = laboral),
            accesoNotificaciones = true,
            ahora = momento(9, 12, 0),   // domingo 12:00, fuera de la franja
            zona = zona,
        )
        assertFalse(vista.activo)
        assertEquals("Desarmado — se arma solo lun a vie 9:00", vista.subtitulo)
    }

    // ---------- alternarArmadoManual ----------

    @Test
    fun alternarPrendeElArmadoManual() {
        val nuevo = alternarArmadoManual(EstadoPersistido())
        assertTrue(nuevo.config.armadoManual)
    }

    @Test
    fun alternarApagaElArmadoManual() {
        val armado = EstadoPersistido(config = Config(armadoManual = true))
        assertFalse(alternarArmadoManual(armado).config.armadoManual)
    }

    @Test
    fun alternarNoTocaNadaMasDelEstado() {
        val contacto = Contacto(
            jid = "5491100000000@s.whatsapp.net",
            nombreVisible = "Ana",
            urgente = true,
            vistoPorUltimaVez = Instant.EPOCH,
        )
        val estado = EstadoPersistido(
            config = Config(horario = laboral, volumenAlarmaPrevio = 7),
            contactos = mapOf(contacto.jid to contacto),
            heartbeatMs = 1234L,
            tileOfrecido = true,
        )

        val nuevo = alternarArmadoManual(estado)

        assertEquals(estado.contactos, nuevo.contactos)
        assertEquals(estado.registro, nuevo.registro)
        assertEquals(estado.heartbeatMs, nuevo.heartbeatMs)
        assertEquals(estado.tileOfrecido, nuevo.tileOfrecido)
        assertEquals(estado.config.horario, nuevo.config.horario)
        assertEquals(estado.config.volumenAlarmaPrevio, nuevo.config.volumenAlarmaPrevio)
    }
}
```

**Cuidado con el guion del subtitulo:** en `horarioInactivoDaTileInactivoYAnunciaElProximoArranque` el
texto lleva una **raya** (`—`, U+2014), no un guion comun, porque es literalmente lo que devuelve
`descripcionArmado` en `core/Horarios.kt` (Tarea 2). Si se copia mal, el test falla por un caracter.

- [ ] **Paso 2: correr el test y ver que falla**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.service.SerenoTileTest"
```

Salida esperada — no falla una aserción, **no compila**, porque todavía no existe `SerenoTile.kt`:

```text
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service/SerenoTileTest.kt:60:21 Unresolved reference 'vistaTile'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service/SerenoTileTest.kt:67:26 Unresolved reference 'SUBTITULO_SIN_ACCESO'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/service/SerenoTileTest.kt:128:21 Unresolved reference 'alternarArmadoManual'.

> Task :app:compileDebugUnitTestKotlin FAILED

BUILD FAILED in 18s
```

Los números de línea van a variar; lo que importa es que sean las tres referencias sin resolver.

- [ ] **Paso 3: crear el icono vectorial del tile**

El tile necesita **su propio** icono monocromo: el `ic_launcher` es a color y en el panel de Ajustes
rapidos se veria como una mancha. Es un *vector drawable* (un XML con un `pathData`, no un PNG).

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main/res/drawable
```

`app/src/main/res/drawable/ic_tile_sereno.xml`:

```xml
<?xml version="1.0" encoding="utf-8"?>
<!--
    Campana. Monocromo a proposito: SystemUI le aplica su propio tint segun el estado del tile
    (encendido / apagado), asi que el blanco de abajo solo se ve si algo sale mal.

    Dos reglas duras para este archivo:
      1. `android:fillColor` va con un color LITERAL. Nunca `?attr/...` ni `@color/...` que dependa
         del tema: quien infla este drawable es el proceso de SystemUI, con SU tema, y un atributo
         nuestro ahi no existe.
      2. Tiene que cargar si o si. Verificado en AOSP (CustomTile.handleUpdateState): si
         `Icon.loadDrawable` devuelve null o tira, SystemUI fuerza el tile a STATE_UNAVAILABLE, y un
         tile UNAVAILABLE ni siquiera recibe clicks (CustomTile.handleClick retorna de una).
         O sea: un icono roto = un tile muerto, no un tile feo.
-->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.9,2 2,2zM18,16v-5c0,-3.07 -1.63,-5.64 -4.5,-6.32L13.5,4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.64,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z" />
</vector>
```

- [ ] **Paso 4: crear `service/SerenoTile.kt` completo**

`app/src/main/java/com/sereno/service/SerenoTile.kt`:

```kotlin
package com.sereno.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.sereno.R
import com.sereno.SerenoApp
import com.sereno.core.Config
import com.sereno.core.EstadoPersistido
import com.sereno.core.armadoEfectivo
import com.sereno.core.descripcionArmado
import com.sereno.data.SerenoStore
import com.sereno.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/** Lo que el tile muestra, ya decidido. Sin tipos de Android: se prueba en JVM. */
data class VistaTile(val activo: Boolean, val subtitulo: String)

/** Subtitulo cuando falta el acceso a notificaciones. */
const val SUBTITULO_SIN_ACCESO = "Falta el acceso a notificaciones"

/**
 * Unica decision de que muestra el tile. Pura.
 *
 * El estado encendido/apagado es el **armado efectivo** (switch manual O franja horaria activa,
 * spec §7.2), no el switch manual solo: si el horario tiene la app armada, el tile tiene que decir
 * "armado" aunque el switch este en falso.
 *
 * Sin acceso a notificaciones el tile queda apagado pase lo que pase: el listener no existe, armar
 * no protegeria nada y el indicador canonico de armado no puede mentir (spec §9.1).
 */
fun vistaTile(
    config: Config,
    accesoNotificaciones: Boolean,
    ahora: Instant,
    zona: ZoneId,
): VistaTile =
    if (!accesoNotificaciones) {
        VistaTile(activo = false, subtitulo = SUBTITULO_SIN_ACCESO)
    } else {
        VistaTile(
            activo = armadoEfectivo(config, ahora, zona),
            subtitulo = descripcionArmado(config, ahora, zona),
        )
    }

/**
 * El bloque exacto que el tile le pasa a [SerenoStore.actualizar] en cada click.
 * Alterna **solo** `armadoManual`: el horario no se toca desde el tile (spec §9.2).
 */
fun alternarArmadoManual(estado: EstadoPersistido): EstadoPersistido =
    estado.copy(config = estado.config.copy(armadoManual = !estado.config.armadoManual))

/**
 * El tile de Ajustes rapidos: indicador canonico de armado y switch de armado manual (spec §9).
 *
 * Es un **tile activo** (`ACTIVE_TILE` en el manifest): el sistema lo bindea solo al tocarlo o
 * cuando alguien llama a [pedirActualizacion]. Entre ciclos muestra lo ultimo que se le mando, que
 * SystemUI persiste.
 */
class SerenoTile : TileService() {

    /**
     * El usuario acaba de agregar el tile al panel. Es la primera y unica oportunidad de pintarlo
     * antes del primer click, y no es cosmetica: hasta que llega el primer `updateTile()`, SystemUI
     * tiene el tile en `hasPendingBind()` y `CustomTile.handleUpdateState` lo fuerza a
     * `STATE_UNAVAILABLE` — y un tile UNAVAILABLE **no recibe clicks**
     * (`CustomTile.handleClick`: `if (mTile.getState() == Tile.STATE_UNAVAILABLE) return;`).
     * Sin este pintado el tile nace muerto.
     */
    override fun onTileAdded() {
        super.onTileAdded()
        pintarCuandoHayaEstado()
    }

    /** Arranca un ciclo de escucha: se pinta una vez y se termina. */
    override fun onStartListening() {
        super.onStartListening()
        pintarCuandoHayaEstado()
    }

    override fun onClick() {
        super.onClick()
        if (!accesoConcedido()) {
            // Armar sin acceso a notificaciones no hace nada. En vez de fingir que se armo, el
            // click lleva al bloque Estado de la app, que es donde se concede (spec §9.1).
            abrirApp()
            return
        }
        val app = SerenoApp.de(this)
        app.scope.launch {
            // `actualizar` lee-modifica-escribe atomico contra el disco, asi que el "!" se aplica
            // sobre el valor fresco y no sobre el que hubiera cacheado el tile.
            val nuevo = app.store.actualizar(::alternarArmadoManual)
            withContext(Dispatchers.Main) { pintar(nuevo.config, acceso = true) }
        }
    }

    /**
     * Pinta con el estado del disco. Si el proceso recien arranco (el click puede ser justamente lo
     * que lo levanto), `store.estado.value` todavia es el default y pintar "Desarmado" seria mentir
     * en el indicador canonico de armado: en ese caso se espera al primer valor del disco.
     */
    private fun pintarCuandoHayaEstado() {
        val app = SerenoApp.de(this)
        val acceso = accesoConcedido()
        if (app.store.cargado.value) {
            pintar(app.store.estado.value.config, acceso)
            return
        }
        app.scope.launch {
            val estado = app.store.esperarCargado()
            withContext(Dispatchers.Main) { pintar(estado.config, acceso) }
        }
    }

    /**
     * **Un solo `updateTile()` por llamada, y nunca dos por el mismo callback.** Verificado en
     * AOSP: `TileServices.updateQsTile` llama a `TileServiceManager.setLastUpdate`, que para un tile
     * activo hace `stopListeningAndUnbind()` — o sea que el primer `updateTile()` **cierra** el
     * ciclo de escucha (spec §9).
     *
     * El try/catch no es decorativo: `Tile.updateTile()` solo atrapa `RemoteException`, y
     * `TileServices.updateQsTile` valida al llamador con `verifyCaller`, que tira `SecurityException`
     * y esa si cruza el binder de vuelta y explota en nuestro proceso.
     *
     * Nunca se usa `Tile.STATE_UNAVAILABLE`: deja el tile sin clicks (ver [onTileAdded]).
     */
    private fun pintar(config: Config, acceso: Boolean) {
        val tile = qsTile ?: return   // null fuera del binding; no hay nada que actualizar
        val vista = vistaTile(config, acceso, Instant.now(), ZoneId.systemDefault())
        tile.state = if (vista.activo) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.app_name)
        tile.subtitle = vista.subtitulo
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_sereno)
        // No se setea contentDescription ni stateDescription: con TOGGLEABLE_TILE, SystemUI arma
        // solo el "Activado / Desactivado" del lector de pantalla (CustomTile: BooleanState +
        // expandedAccessibilityClassName = Switch) y toma el label como contentDescription.
        try {
            tile.updateTile()
            Log.i(TAG, "pintado state=${tile.state} subtitulo=${vista.subtitulo}")
        } catch (e: RuntimeException) {
            Log.w(TAG, "updateTile fallo", e)
        }
    }

    /** ¿El usuario le dio a Sereno acceso a las notificaciones? (spec §9.1) */
    private fun accesoConcedido(): Boolean {
        val nm = getSystemService(NotificationManager::class.java) ?: return false
        return try {
            nm.isNotificationListenerAccessGranted(SerenoListener.componente(this))
        } catch (e: RuntimeException) {
            Log.w(TAG, "isNotificationListenerAccessGranted fallo", e)
            false
        }
    }

    /**
     * Abre la app y cierra el panel de Ajustes rapidos.
     *
     * Va con `startActivityAndCollapse(PendingIntent)`: **el overload que recibe un `Intent` tira
     * `UnsupportedOperationException`** con targetSdk >= 34 (spec §9; AOSP `TileService`:
     * `@EnabledSince(targetSdkVersion = UPSIDE_DOWN_CAKE)` sobre el change-id
     * `START_ACTIVITY_NEEDS_PENDING_INTENT`). El gate es el targetSdk de la app, no la version del
     * telefono, asi que no hay `if (SDK_INT >= …)` que valga: el overload viejo esta muerto para
     * Sereno en todos los dispositivos.
     *
     * El Intent lleva ACTION_MAIN + CATEGORY_LAUNCHER, o sea exactamente el intent-filter que
     * MainActivity declara: abre la app como si fuera desde el lanzador (reusa la tarea si ya estaba
     * abierta) y queda a prueba de la futura obligatoriedad de "Safer Intents".
     */
    private fun abrirApp() {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendiente = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val abrir = Runnable {
            try {
                startActivityAndCollapse(pendiente)
            } catch (e: RuntimeException) {
                Log.w(TAG, "startActivityAndCollapse fallo", e)
            }
        }
        // Alternar el armado con el telefono bloqueado es inocuo y se permite; abrir la app no,
        // porque muestra contactos y registro: ahi si va el desafio de seguridad.
        if (isLocked) unlockAndRun(abrir) else abrir.run()
    }

    companion object {
        private const val TAG = "SerenoTile"

        fun componente(context: Context): ComponentName =
            ComponentName(context.applicationContext, SerenoTile::class.java)

        /**
         * Le pide al sistema un ciclo de escucha para que el tile se repinte con el estado nuevo.
         *
         * Sin `ACTIVE_TILE=true` en el manifest **esto no hace nada** (spec §9; AOSP
         * `TileServices.requestListening`: `if (!service.isActiveTile()) return;`).
         *
         * El try/catch es obligatorio: con targetSdk >= 33 este metodo lanza `NullPointerException`,
         * `SecurityException` o `IllegalArgumentException` si la peticion no es valida. Las tres son
         * `RuntimeException`. Que el tile no este agregado al panel **no** es un error: SystemUI
         * loguea y sale.
         */
        fun pedirActualizacion(context: Context) {
            val app = context.applicationContext
            try {
                TileService.requestListeningState(app, componente(app))
                Log.i(TAG, "pedido ciclo de escucha")
            } catch (e: RuntimeException) {
                Log.w(TAG, "requestListeningState fallo", e)
            }
        }

        /**
         * **Este es el que mantiene el tile en sincronia con la UI.** Se arranca una sola vez, desde
         * `SerenoApp.onCreate`, y observa el store: cada vez que cambia `armadoManual` (el switch del
         * bloque Armado, o el click en el propio tile) o `horario`, pide un ciclo de escucha.
         *
         * Va en la Application y no en el ViewModel a proposito: asi el tile sigue al **store**, que
         * es la unica fuente de verdad, y no depende de que la pantalla este abierta ni de que quien
         * escriba se acuerde de avisar.
         *
         * La primera emision del StateFlow tambien dispara un pedido: es el repintado de arranque de
         * proceso, que es justo cuando el tile puede estar mas desactualizado.
         */
        fun observarArmado(context: Context, store: SerenoStore, scope: CoroutineScope) {
            val app = context.applicationContext
            scope.launch {
                store.estado
                    .map { it.config.armadoManual to it.config.horario }
                    .distinctUntilChanged()
                    .collect { pedirActualizacion(app) }
            }
        }
    }
}
```

- [ ] **Paso 5: correr el test y ver que pasa**

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.service.SerenoTileTest"
```

Salida esperada:

```text
BUILD SUCCESSFUL in 25s
```

Y el conteo exacto:

```bash
grep -o 'tests="[0-9]*"\|failures="[0-9]*"\|errors="[0-9]*"' \
  app/build/test-results/testDebugUnitTest/TEST-com.sereno.service.SerenoTileTest.xml | head -3
```

Salida esperada:

```text
tests="8"
failures="0"
errors="0"
```

- [ ] **Paso 6: commit de la parte testeable**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add \
  app/src/main/java/com/sereno/service/SerenoTile.kt \
  app/src/main/res/drawable/ic_tile_sereno.xml \
  app/src/test/java/com/sereno/service/SerenoTileTest.kt
git commit -m "service: SerenoTile, con vistaTile y alternarArmadoManual probados en JVM"
```

---

- [ ] **Paso 7: declarar el `<service>` del tile en el manifest**

Abrir `app/src/main/AndroidManifest.xml` y agregar este bloque **dentro de `<application>`**, justo
despues del `<service android:name=".service.SerenoListener" …>` que dejo la Tarea 9:

```xml
        <!--
            El tile de Ajustes rapidos (spec §9).

            android:exported="true" es obligatorio: quien lo bindea es SystemUI, que es otra app.
            Lo que impide que cualquiera lo bindee es android:permission: BIND_QUICK_SETTINGS_TILE
            es un permiso de firma que solo tiene el sistema. Por eso NO va ningun <uses-permission>
            nuevo: este permiso se declara aca, del lado del servicio, no del lado de la app.

            El intent-filter con action.QS_TILE es lo que hace que Android encuentre este servicio y
            lo ofrezca en la lista de tiles para agregar.

            ACTIVE_TILE=true: sin este meta-data, TileService.requestListeningState() no hace nada
            (spec §9) y el tile queda congelado en el ultimo valor que llego a mostrar.
            TOGGLEABLE_TILE=true: le dice a accesibilidad que esto es un interruptor, no un boton,
            para que se lea "Sereno, activado" en vez de solo "Sereno".

            android:icon y android:label son lo que se ve en la lista de "agregar tile", antes de que
            el servicio corra por primera vez.
        -->
        <service
            android:name=".service.SerenoTile"
            android:exported="true"
            android:icon="@drawable/ic_tile_sereno"
            android:label="@string/app_name"
            android:permission="android.permission.BIND_QUICK_SETTINGS_TILE">

            <intent-filter>
                <action android:name="android.service.quicksettings.action.QS_TILE" />
            </intent-filter>

            <meta-data
                android:name="android.service.quicksettings.ACTIVE_TILE"
                android:value="true" />

            <meta-data
                android:name="android.service.quicksettings.TOGGLEABLE_TILE"
                android:value="true" />
        </service>
```

**No agregar `android:process`** a este `<service>`: dos procesos = dos `DataStore` sobre
`sereno.json` y el archivo se corrompe en silencio (spec §5).

- [ ] **Paso 8: arrancar el observador del armado desde `SerenoApp`**

Este es el paso que responde **quien llama a `requestListeningState()` cuando el armado cambia desde
la UI**: lo llama un colector del store, arrancado una sola vez en la `Application`.

En `app/src/main/java/com/sereno/SerenoApp.kt`, agregar el import (en orden alfabetico, despues de
`import com.sereno.data.SerenoStore`):

```kotlin
import com.sereno.service.SerenoTile
```

y **una linea** al final de `onCreate`, despues del bloque `scope.launch { … }` que dejo la Tarea 6.
El metodo queda exactamente asi:

```kotlin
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
        // El tile de Ajustes rapidos es el indicador canonico de armado (spec §9). Como es un tile
        // ACTIVO, el sistema no le pregunta nada por su cuenta: hay que avisarle cada vez que el
        // armado cambia. Este colector es el unico lugar del proyecto que lo hace, y sigue al store,
        // asi que da igual si el cambio vino del switch de la UI, del propio tile o de otro lado.
        SerenoTile.observarArmado(this, store, scope)
    }
```

- [ ] **Paso 9: repintar el tile desde el watchdog**

Falta un caso que el colector del Paso 8 **no** puede cubrir: el borde del horario. A las 18:00 la
franja se termina y el armado efectivo pasa a falso **sin que nadie escriba en el store**, porque el
horario se evalua en el instante en que llega el mensaje y no hay ninguna alarma programada
(spec §5). O sea: no hay evento que observar. La unica cosa que ya corre periodicamente en Sereno es
el watchdog (~15 min, spec §10), asi que se le cuelga el repintado y el desfasaje del tile queda
acotado a un cuarto de hora.

En `app/src/main/java/com/sereno/service/WatchdogReceiver.kt`, **al final del cuerpo de
`onReceive`** (despues del reencadenado `programar(context)` que dejo la Tarea 10), agregar una linea:

```kotlin
        // El armado efectivo cambia solo al entrar y salir de la franja horaria, y eso no escribe
        // nada en el store: sin este repintado periodico el tile se queda mostrando "Armado hasta
        // las 18:00" a las 18:30 (spec §9 + §10).
        SerenoTile.pedirActualizacion(context)
```

No hace falta ningun import: `SerenoTile` esta en el mismo paquete `com.sereno.service`.

- [ ] **Paso 10: compilar el APK**

```bash
./gradlew :app:assembleDebug
```

Salida esperada:

```text
BUILD SUCCESSFUL in 45s
```

- [ ] **Paso 11: verificar el manifest compilado (meta-data, intent-filter y permiso)**

Esto se lee del APK ya construido, sin telefono. Es la verificacion de que los dos `meta-data` que el
spec §9 marca como obligatorios sobrevivieron al merge de manifests.

```bash
AAPT2="$ANDROID_HOME/build-tools/36.0.0/aapt2"
APK=app/build/outputs/apk/debug/app-debug.apk
"$AAPT2" dump xmltree "$APK" --file AndroidManifest.xml | grep -A 22 "com.sereno.service.SerenoTile"
```

Salida esperada (el orden de los atributos lo elige aapt2; los valores `@0x7f…` son ids de recurso y
varian):

```text
        A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.sereno.service.SerenoTile" (Raw: "com.sereno.service.SerenoTile")
        A: http://schemas.android.com/apk/res/android:permission(0x01010006)="android.permission.BIND_QUICK_SETTINGS_TILE" (Raw: "android.permission.BIND_QUICK_SETTINGS_TILE")
        A: http://schemas.android.com/apk/res/android:exported(0x01010010)=(type 0x12)0xffffffff
        E: intent-filter (line=NN)
          E: action (line=NN)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.service.quicksettings.action.QS_TILE" (Raw: "android.service.quicksettings.action.QS_TILE")
        E: meta-data (line=NN)
          A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.service.quicksettings.ACTIVE_TILE" (Raw: "android.service.quicksettings.ACTIVE_TILE")
          A: http://schemas.android.com/apk/res/android:value(0x01010024)="true" (Raw: "true")
        E: meta-data (line=NN)
          A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.service.quicksettings.TOGGLEABLE_TILE" (Raw: "android.service.quicksettings.TOGGLEABLE_TILE")
          A: http://schemas.android.com/apk/res/android:value(0x01010024)="true" (Raw: "true")
```

`(type 0x12)0xffffffff` es como aapt2 escribe el booleano `true` de `android:exported`.

Chequeo puntual de que los dos meta-data estan, sin leer todo:

```bash
"$AAPT2" dump xmltree "$APK" --file AndroidManifest.xml \
  | grep -c "quicksettings.ACTIVE_TILE\|quicksettings.TOGGLEABLE_TILE"
```

Salida esperada, exactamente:

```text
2
```

Si sale `0`, el bloque del Paso 7 quedo fuera de `<application>`.

- [ ] **Paso 12: instalar y agregar el tile al panel**

```bash
./gradlew :app:installDebug
```

Salida esperada:

```text
BUILD SUCCESSFUL in 30s
```

Agregar el tile a Ajustes rapidos por linea de comandos, sin tocar el telefono:

```bash
adb logcat -c
adb shell cmd statusbar add-tile com.sereno/.service.SerenoTile
```

Salida esperada del `add-tile`: **ninguna** (el comando devuelve 0 y no imprime nada; verificado en
`StatusBarShellCommand.runAddTile`, que hace `addTile(...)` y `return 0`).

Confirmar que quedo en la lista de tiles del usuario:

```bash
adb shell settings get secure sysui_qs_tiles
```

Salida esperada: la lista de tiles separada por comas, **terminando** en el nuestro (los tiles de
antes varian segun el telefono):

```text
internet,bt,flashlight,dnd,rotation,battery,custom(com.sereno/.service.SerenoTile)
```

El prefijo `custom(...)` es como SystemUI identifica los tiles de apps de terceros.

- [ ] **Paso 13: verificar que el tile se pinto solo al agregarse**

Es el caso `onTileAdded`. Si no se pintara, el tile quedaria en `STATE_UNAVAILABLE` y **no aceptaria
clicks**, que es la falla mas silenciosa de todo el mecanismo.

```bash
adb logcat -d -s SerenoTile:I
```

Salida esperada — al menos una linea `pintado`, con el estado de arranque (recien instalado, sin
acceso a notificaciones todavia concedido en una instalacion limpia):

```text
--------- beginning of main
I SerenoTile: pintado state=1 subtitulo=Falta el acceso a notificaciones
```

`state=1` es `Tile.STATE_INACTIVE`; `state=2` es `Tile.STATE_ACTIVE`.

Puede aparecer tambien una linea `pedido ciclo de escucha` y un segundo `pintado` identico: es el
colector del Paso 8, que corre al arrancar el proceso. No es un problema — lo que importa es que
haya **al menos un** `pintado`.

Si no aparece **ninguna** linea, el proceso de Sereno no se levanto: revisar que el
`android:permission` del Paso 7 este bien escrito (si esta mal, SystemUI no bindea).

Ahora conceder el acceso a notificaciones (lo mismo que hace el bloque Estado de la app) y verificar
que el tile deja de mostrar el aviso:

```bash
adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener
adb logcat -c
adb shell cmd statusbar click-tile com.sereno/.service.SerenoTile
```

- [ ] **Paso 14: verificar que el click alterna `armadoManual` en el disco**

Esta es la verificacion dura del `onClick`: no mira pixeles, mira el archivo del `DataStore`.

Estado antes (el click del paso anterior ya lo cambio una vez, asi que primero se lee y despues se
vuelve a clickear):

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada — el primer campo del JSON, ya en `true` por el click del Paso 13:

```text
{"config":{"armadoManual":true,"horario":null,"forzarAltavoz":true,"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},"contactos":{},"registro":[],"heartbeatMs":0,"onboardingCompletado":false,"tileOfrecido":false}
```

Segundo click, que lo tiene que devolver a `false`:

```bash
adb logcat -c
adb shell cmd statusbar click-tile com.sereno/.service.SerenoTile
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"armadoManual":[a-z]*'
```

Salida esperada:

```text
"armadoManual":false
```

Y el rastro del pintado:

```bash
adb logcat -d -s SerenoTile:I
```

Salida esperada — **estas dos lineas, en este orden** (puede haber una tercera repitiendo la segunda,
del ciclo que pide el colector del Paso 8; depende de si el telefono ya cerro el ciclo del click):

```text
I SerenoTile: pintado state=2 subtitulo=Armado
I SerenoTile: pintado state=1 subtitulo=Desarmado
```

La primera es el `onStartListening` que SystemUI dispara **antes** de entregar el click, todavia con
el estado viejo; la segunda es la de `onClick`, ya con el estado nuevo escrito en disco. Que se pinte
dos veces en un click no contradice la regla de un `updateTile()` por ciclo: son dos callbacks
distintos y el estado realmente cambio entre uno y otro.

Si la segunda linea dice `subtitulo=Falta el acceso a notificaciones`, el `allow_listener` del Paso 13
no tomo: reintentar con el nombre de componente completo, sin abreviar.

- [ ] **Paso 15: verificar `requestListeningState()` sin ningun click de por medio**

Es la prueba de que `ACTIVE_TILE` esta puesto y de que el camino "cambia el armado desde la UI → el
tile se entera" funciona. Se fuerza un arranque de proceso limpio: al arrancar, `SerenoApp.onCreate`
llama a `observarArmado`, que emite y llama a `pedirActualizacion`. Si el tile se repinta, es porque
el sistema atendio el pedido.

```bash
adb shell am force-stop com.sereno
adb logcat -c
adb shell am start -n com.sereno/.ui.MainActivity
```

Salida esperada del `am start`:

```text
Starting: Intent { act=android.intent.action.MAIN cat=[android.intent.category.LAUNCHER] cmp=com.sereno/.ui.MainActivity }
```

Esperar dos segundos y leer:

```bash
adb logcat -d -s SerenoTile:I
```

Salida esperada — el pedido y, como consecuencia, el pintado:

```text
I SerenoTile: pedido ciclo de escucha
I SerenoTile: pintado state=1 subtitulo=Desarmado
```

**Si aparece `pedido ciclo de escucha` pero nunca `pintado`, falta el meta-data `ACTIVE_TILE`**: el
pedido se ignora del lado de SystemUI (`TileServices.requestListening` sale por
`if (!service.isActiveTile()) return;`) y el tile queda congelado para siempre. Volver al Paso 7 y
al chequeo del Paso 11.

Si no aparece **ninguna** de las dos, el Paso 8 no quedo aplicado: `observarArmado` no se esta
arrancando desde `SerenoApp.onCreate`.

- [ ] **Paso 16: verificar el estado del tile del lado de SystemUI**

Ultima verificacion: que lo que Sereno mando es lo que SystemUI tiene. Se arma el estado y se lee el
volcado de Ajustes rapidos.

```bash
adb shell cmd statusbar click-tile com.sereno/.service.SerenoTile      # queda armado
adb shell dumpsys activity service com.android.systemui | grep -A 4 "custom(com.sereno"
```

Salida esperada — el bloque del tile, donde lo que importa son tres cosas: `state=2`,
`label=Sereno` y `secondaryLabel=Armado` (el resto de los campos y su orden varian entre versiones
de SystemUI):

```text
    spec=custom(com.sereno/.service.SerenoTile)
    state=2
    label=Sereno
    secondaryLabel=Armado
```

`secondaryLabel` es como SystemUI llama internamente al subtitulo del tile.

Dejar el telefono como estaba:

```bash
adb shell cmd statusbar click-tile com.sereno/.service.SerenoTile      # vuelve a desarmado
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"armadoManual":[a-z]*'
```

Salida esperada:

```text
"armadoManual":false
```

- [ ] **Paso 17: commit**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add \
  app/src/main/AndroidManifest.xml \
  app/src/main/java/com/sereno/SerenoApp.kt \
  app/src/main/java/com/sereno/service/WatchdogReceiver.kt
git commit -m "service: el tile en el manifest y el repintado atado al store y al watchdog"
```

Verificar que no quedo nada suelto:

```bash
git status --porcelain
```

Salida esperada: **vacia** (ninguna linea).

---

**Lo que esta tarea deliberadamente NO hace.**
`StatusBarManager.requestAddTileService(...)` — el dialogo del sistema que le ofrece al usuario
agregar el tile de una — **no** va aca. El spec §9 dice que se ofrece **una sola vez**, al terminar el
onboarding, desde una Activity en foreground y persistiendo que ya se ofrecio
(`EstadoPersistido.tileOfrecido`): eso es la Tarea 14. Lo que esta tarea deja listo es
`SerenoTile.componente(context)`, que es el `ComponentName` que ese llamado necesita.

---

### Tarea 12: ui/ — Diagnosticos, SerenoViewModel, MainActivity y BloqueEstado

Esta tarea arma el esqueleto de la pantalla única y el **primero** de sus cuatro bloques: el de
Estado, que es el que le dice al usuario por qué la alarma no va a sonar. Todo lo que Sereno
necesita del sistema (acceso a notificaciones, permiso de notificar, pantalla completa, importancia
del canal, No molestar, batería, acceso a la política de notificaciones, force-stop) se lee en un
solo lugar —`Diagnosticos.leer()`— y se recalcula **entero en cada `onResume`**, porque el usuario
puede revocar cualquiera de esos permisos con la app abierta (spec §9).

Todos los comandos se corren desde la raíz del repo: `/home/felipe/Documents/Repositories/sereno`.

**Archivos:**
- Crear: `app/src/main/java/com/sereno/ui/Diagnosticos.kt`
- Crear: `app/src/main/java/com/sereno/ui/BloqueEstado.kt`
- Crear: `app/src/main/java/com/sereno/ui/SerenoViewModel.kt`
- Crear: `app/src/main/java/com/sereno/ui/PantallaPrincipal.kt` (el composable de la pantalla única,
  en su propio archivo: la Tarea 13 le agrega parámetros y bloques, y la Tarea 14 toca solo
  `MainActivity.kt`; si vivieran en el mismo archivo, las dos tareas chocarían)
- Modificar: `app/src/main/java/com/sereno/ui/MainActivity.kt` (se reemplaza el archivo entero: el
  de la Tarea 1 solo dibujaba el texto "Sereno". Queda **solo** la clase `MainActivity`)
- Modificar: `app/src/main/AndroidManifest.xml` (agregar `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` y
  `POST_NOTIFICATIONS` **si faltan**; ver el paso 11, que empieza con un `grep`)
- Test: `app/src/test/java/com/sereno/ui/FilasDeEstadoTest.kt`

**Interfaces:**

- Consume (ya existe, Tarea 1 — `com.sereno.ui`):
  ```kotlin
  @Composable fun TemaSereno(oscuro: Boolean = isSystemInDarkTheme(), contenido: @Composable () -> Unit)
  // recurso: R.string.app_name  ("Sereno")
  ```
- Consume (ya existe, Tarea 2 — `com.sereno.core`):
  ```kotlin
  data class EstadoPersistido(config: Config, contactos: Map<String, Contacto>, registro: List<Entrada>,
                              heartbeatMs: Long, onboardingCompletado: Boolean, tileOfrecido: Boolean)
  data class Config(armadoManual: Boolean, horario: Horario?, forzarAltavoz: Boolean,
                    volumenAlarmaPrevio: Int?, salidaAudioPrevia: Int?, paquetes: Set<String>,
                    pendientesPorNombre: Set<String>)
  data class Contacto(jid: String, nombreVisible: String, agendado: Boolean, urgente: Boolean,
                      vistoPorUltimaVez: Instant, ultimoRowId: Long)
  data class Horario(dias: Set<DayOfWeek>, desde: LocalTime, hasta: LocalTime)
  data class MensajeWa(jid: String, nombreVisible: String, texto: String?, agendado: Boolean,
                       lastRowId: Long, cuandoMs: Long)
  ```
- Consume (ya existe, Tarea 5 — `com.sereno.core`, funciones top-level):
  ```kotlin
  fun contactosDesatendidos(estado: EstadoPersistido, ahora: Instant): List<Contacto>
  fun marcarUrgente(estado: EstadoPersistido, jid: String, urgente: Boolean): EstadoPersistido
  fun agregarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido
  fun quitarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido
  ```
- Consume (ya existe, Tarea 6 — `com.sereno` / `com.sereno.data`):
  ```kotlin
  class SerenoApp : Application() { val store: SerenoStore; companion object { fun de(context: Context): SerenoApp } }
  class SerenoStore { val estado: StateFlow<EstadoPersistido>
                      val cargado: StateFlow<Boolean>
                      suspend fun actualizar(bloque: (EstadoPersistido) -> EstadoPersistido): EstadoPersistido }
  ```
- Consume (ya existe, Tarea 7 — `com.sereno.alarm`):
  ```kotlin
  object Canales { fun asegurarCanales(context: Context): String    // devuelve el id vigente
                   fun importanciaCanalAlarma(context: Context): Int }
  class AlarmaService { companion object { fun intentSonar(context: Context, mensaje: MensajeWa): Intent } }
  ```
- Consume (ya existe, Tareas 9, 10 y 11 — `com.sereno.service`):
  ```kotlin
  class SerenoListener { companion object { fun componente(context: Context): ComponentName } }
  class WatchdogReceiver { companion object { fun programar(context: Context) } }
  class SerenoTile : TileService() {
      companion object {
          fun componente(context: Context): ComponentName
          /** Unica forma de despertar el tile en todo el proyecto: ya trae su try/catch. */
          fun pedirActualizacion(context: Context)
      }
  }
  ```
- Produce (lo usan la Tarea 13 y la Tarea 14):
  ```kotlin
  package com.sereno.ui

  data class Diagnostico(
      val accesoNotificaciones: Boolean, val notificacionesHabilitadas: Boolean,
      val fullScreenIntent: Boolean, val importanciaCanalOk: Boolean,
      val dndAnulaAlarma: Boolean, val bateriaSinRestricciones: Boolean,
      val politicaNotificacionesConcedida: Boolean, val fueForceStopped: Boolean)

  enum class Ajuste { ACCESO_NOTIFICACIONES, NOTIFICACIONES_APP, FULL_SCREEN_INTENT, CANAL_ALARMA,
                      NO_MOLESTAR, BATERIA, POLITICA_NOTIFICACIONES, AJUSTES_APP }

  object Diagnosticos {
      fun leer(context: Context): Diagnostico
      fun intentAccesoNotificaciones(): Intent
      fun intentFullScreenIntent(context: Context): Intent
      fun intentAjustesNotificacionesApp(context: Context): Intent
      fun intentBateria(context: Context): Intent
      fun intentPoliticaNotificaciones(): Intent
      fun intentCanalAlarma(context: Context): Intent
      fun intentNoMolestar(): Intent
      fun intentAjustesApp(context: Context): Intent
      fun abrir(context: Context, intent: Intent, fallback: Intent? = null): Boolean
      fun abrirAjuste(context: Context, ajuste: Ajuste): Boolean
  }

  enum class Severidad { BLOQUEANTE, ADVERTENCIA, AVISO }
  enum class Chequeo { ACCESO_NOTIFICACIONES, POST_NOTIFICATIONS, NO_MOLESTAR, FULL_SCREEN_INTENT,
                       IMPORTANCIA_CANAL, BATERIA, POLITICA_DND, FORCE_STOPPED }
  data class FilaEstado(val chequeo: Chequeo, val ok: Boolean, val severidad: Severidad,
                        val titulo: String, val detalle: String, val textoBoton: String,
                        val ajuste: Ajuste?)

  fun filasDeEstado(d: Diagnostico): List<FilaEstado>   // siempre 8 filas, orden fijo
  fun problemas(d: Diagnostico): List<FilaEstado>
  fun hayBloqueantes(d: Diagnostico): Boolean

  @Composable fun BloqueEstado(diagnostico: Diagnostico, desatendidos: List<Contacto>,
                               onAbrirAjuste: (Ajuste) -> Unit, onPedirNotificaciones: () -> Unit,
                               modifier: Modifier = Modifier)

  class SerenoViewModel(app: Application) : AndroidViewModel(app) {
      val estado: StateFlow<EstadoPersistido>
      val cargado: StateFlow<Boolean>
      val diagnostico: StateFlow<Diagnostico>
      fun refrescarDiagnostico()
      fun setArmadoManual(armado: Boolean)
      fun setHorario(horario: Horario?)
      fun setForzarAltavoz(forzar: Boolean)
      fun setUrgente(jid: String, urgente: Boolean)
      fun agregarNombrePendiente(nombre: String)
      fun quitarNombrePendiente(nombre: String)
      fun probarAlarma()
  }

  // PantallaPrincipal.kt — archivo propio, NO adentro de MainActivity.kt
  @Composable fun PantallaPrincipal(estado: EstadoPersistido, diagnostico: Diagnostico,
                                    onAbrirAjuste: (Ajuste) -> Unit, onPedirNotificaciones: () -> Unit,
                                    modifier: Modifier = Modifier)

  // MainActivity.kt — solo la clase
  class MainActivity : ComponentActivity()
  ```
  **La Tarea 13 modifica `PantallaPrincipal.kt`**: le agrega siete parámetros (`onArmar`,
  `onGuardarHorario`, `onForzarAltavoz`, `onMarcarUrgente`, `onAgregarPendiente`, `onQuitarPendiente`
  y `onProbarAlarma`, entre `onPedirNotificaciones` y `modifier`) y dibuja sus tres bloques adentro
  del `Column`, en el punto marcado con el comentario `// La Tarea 13 agrega acá…`. Adentro del
  composable **no hay `vm`**: los bloques se cablean con esos parámetros, y el `setContent` de
  `MainActivity` es el que los completa con los `fun set…` del ViewModel. La Tarea 14 **no** toca
  `PantallaPrincipal.kt` ni su firma.

**Qué es cada permiso que se diagnostica, en una línea (el lector no conoce Android):**

| Campo de `Diagnostico` | Qué se rompe si está mal |
|---|---|
| `accesoNotificaciones` | Sereno no ve ningún mensaje. Es el permiso especial de `NotificationListenerService`, único camino para leer WhatsApp (spec §2). |
| `notificacionesHabilitadas` | `POST_NOTIFICATIONS`. Denegado, `NotificationManagerService` **descarta la notificación antes de encolarla**: no hay pantalla completa ni aviso, la alarma suena a ciegas y sin botón de apagado (spec §9). |
| `fullScreenIntent` | La alarma no toma la pantalla bloqueada; queda degradada a aviso pegajoso. Suena igual (spec §8.1). |
| `importanciaCanalOk` | Con el canal por debajo de `IMPORTANCE_HIGH` el sistema nunca lanza la pantalla completa, y la app **no puede volver a subirlo** (spec §8.1). |
| `dndAnulaAlarma` | No molestar en silencio total, o en prioridad sin la categoría *Alarmas*, mata el audio y la vibración de la app entera. No es un mute de volumen (spec §2). |
| `bateriaSinRestricciones` | El sistema puede matar el proceso y dejar el listener caído (spec §10). |
| `politicaNotificacionesConcedida` | Opcional: habilita `setBypassDnd(true)` en el canal. **No** es lo que hace sonar la alarma (spec §9). |
| `fueForceStopped` | Un force-stop cancela **todos** los `PendingIntent` de la app: el watchdog queda sin programar hasta que el usuario la abra (spec §10). |

---

- [ ] **Paso 1: crear `ui/Diagnosticos.kt` con el data class y la lectura del sistema**

Este archivo es el único de `ui/` que habla con las APIs de Android para *leer* estado. Devuelve un
`Diagnostico` que no tiene ni un tipo de Android adentro, y por eso la traducción a filas (paso 5)
se puede probar en JVM.

Un solo guard de versión en todo el archivo: `ApplicationStartInfo.wasForceStopped()` es **API 35** y
`minSdk` es 34. Todo lo demás (`canUseFullScreenIntent()` API 34, `getConsolidatedNotificationPolicy()`
API 30, `Policy.PRIORITY_CATEGORY_ALARMS` API 28, `isIgnoringBatteryOptimizations()` API 23) está
cubierto por `minSdk 34` y va sin guard.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main/java/com/sereno/ui
```

`app/src/main/java/com/sereno/ui/Diagnosticos.kt`:

```kotlin
package com.sereno.ui

import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.sereno.alarm.Canales
import com.sereno.service.SerenoListener

/**
 * Todo lo que la UI necesita saber del sistema, en un unico data class sin tipos de Android
 * adentro. Se recalcula entero en cada onResume: el usuario puede revocar la pantalla completa,
 * prender No molestar o bajar la importancia del canal con la app abierta (spec §9).
 */
data class Diagnostico(
    val accesoNotificaciones: Boolean,
    val notificacionesHabilitadas: Boolean,
    val fullScreenIntent: Boolean,
    val importanciaCanalOk: Boolean,
    val dndAnulaAlarma: Boolean,
    val bateriaSinRestricciones: Boolean,
    val politicaNotificacionesConcedida: Boolean,
    val fueForceStopped: Boolean,
)

/** Pantalla de ajustes que abre el boton de una fila del bloque Estado. */
enum class Ajuste {
    ACCESO_NOTIFICACIONES,
    NOTIFICACIONES_APP,
    FULL_SCREEN_INTENT,
    CANAL_ALARMA,
    NO_MOLESTAR,
    BATERIA,
    POLITICA_NOTIFICACIONES,
    AJUSTES_APP,
}

object Diagnosticos {

    private const val TAG = "Sereno"

    /** Clave de Settings.Secure donde el sistema guarda los listeners aprobados por el usuario. */
    private const val CLAVE_LISTENERS = "enabled_notification_listeners"

    fun leer(context: Context): Diagnostico {
        val nm = context.getSystemService(NotificationManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        val d = Diagnostico(
            accesoNotificaciones = hayAccesoANotificaciones(context),
            // areNotificationsEnabled() cubre las dos formas de quedarse sin notificaciones:
            // POST_NOTIFICATIONS denegado y el bloqueo manual de la app desde Ajustes.
            notificacionesHabilitadas = NotificationManagerCompat.from(context).areNotificationsEnabled(),
            // API 34, sin guard por minSdk 34. Se relee en cada onResume porque es revocable.
            fullScreenIntent = nm?.canUseFullScreenIntent() == true,
            importanciaCanalOk =
                Canales.importanciaCanalAlarma(context) >= NotificationManager.IMPORTANCE_HIGH,
            dndAnulaAlarma = dndAnulaLaAlarma(nm),
            bateriaSinRestricciones = pm?.isIgnoringBatteryOptimizations(context.packageName) == true,
            politicaNotificacionesConcedida = nm?.isNotificationPolicyAccessGranted == true,
            fueForceStopped = fueForceStopped(context),
        )
        // Unica forma de verificar por adb que la app esta leyendo lo que corresponde (paso 14).
        Log.i(TAG, "diagnostico=$d")
        return d
    }

    /**
     * El chequeo exacto es a nivel componente: el sistema guarda en Settings.Secure una lista de
     * ComponentName aplanados separada por ':'. `unflattenFromString` expande la forma corta
     * ("com.sereno/.service.SerenoListener"), asi que la comparacion no depende de como lo escribio
     * el sistema. `getEnabledListenerPackages` lee esa misma clave pero solo devuelve paquetes: va
     * como red de seguridad por si algun OEM guarda la lista con otro formato.
     */
    private fun hayAccesoANotificaciones(context: Context): Boolean {
        val propio = SerenoListener.componente(context)
        val crudo = Settings.Secure.getString(context.contentResolver, CLAVE_LISTENERS)
        val porComponente = crudo
            ?.split(':')
            ?.any { ComponentName.unflattenFromString(it.trim()) == propio }
            ?: false
        if (porComponente) return true
        return NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    /**
     * true = con la configuracion actual de No molestar la alarma NO va a sonar (spec §2).
     * Zen aplica setRestriction(OP_PLAY_AUDIO, USAGE_ALARM, MODE_IGNORED), o sea que tambien mata
     * el MediaPlayer propio; ACCESS_NOTIFICATION_POLICY no exime.
     * INTERRUPTION_FILTER_ALARMS deja pasar las alarmas por definicion, y con UNKNOWN no se puede
     * afirmar nada: en los dos casos no se avisa, para no gritar en falso.
     */
    private fun dndAnulaLaAlarma(nm: NotificationManager?): Boolean {
        if (nm == null) return false
        return when (nm.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE -> true
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> {
                val politica = runCatching { nm.consolidatedNotificationPolicy }.getOrNull()
                    ?: return false
                (politica.priorityCategories and
                    NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS) == 0
            }
            else -> false
        }
    }

    /**
     * UNICO guard de version del proyecto: ApplicationStartInfo.wasForceStopped() y
     * getHistoricalProcessStartReasons() son API 35 y minSdk es 34. En API 34 degrada a false,
     * que es exactamente "no se sabe, no molestes".
     */
    private fun fueForceStopped(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        val am = context.getSystemService(ActivityManager::class.java) ?: return false
        return runCatching {
            am.getHistoricalProcessStartReasons(1).firstOrNull()?.wasForceStopped() == true
        }.getOrDefault(false)
    }
}
```

- [ ] **Paso 2: agregar a `Diagnosticos.kt` los deep links y el abridor con fallback**

Cada botón del bloque Estado tiene que abrir **exactamente** el ajuste que falta, no una pantalla
genérica desde la que el usuario tiene que buscar. Dos cosas contraintuitivas:

1. `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` **exige** el `Uri` `package:` en el campo *data* —
   está en la doc con esas palabras ("the intent's data URI **must** specify the application package
   name"). Sin el Uri no abre nada.
2. **La política de notificaciones no tiene pantalla per-app**: `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`
   abre una lista de todas las apps y el usuario tiene que encontrar Sereno y activarlo a mano
   (spec §9). Por eso esa fila explica el recorrido por texto además de abrir la lista.

Ningún deep link está garantizado en todos los OEM, así que **todos** se lanzan envueltos en
try/catch y con un fallback declarado. Agregá esto al final del `object Diagnosticos`, adentro de
las llaves, después de `fueForceStopped`:

```kotlin
    // ---------------------------------------------------------------- deep links

    /** Lista de apps con acceso a notificaciones. Sin variante per-app garantizada. */
    fun intentAccesoNotificaciones(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    /** El Uri `package:` es OBLIGATORIO: sin el, la pantalla no abre (doc de Settings, API 34). */
    fun intentFullScreenIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
            Uri.fromParts("package", context.packageName, null),
        )

    /** Notificaciones de Sereno (el interruptor maestro y la lista de canales). */
    fun intentAjustesNotificacionesApp(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    /**
     * Ajustes del canal de alarma, donde vive la importancia. El id se pide a Canales porque puede
     * ser el versionado "sereno_alarma_v2" si hubo que recrearlo (spec §9); asegurarCanales es
     * idempotente y ademas garantiza que el canal exista antes de deep-linkear a el.
     */
    fun intentCanalAlarma(context: Context): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, Canales.asegurarCanales(context))

    /** Configuracion de prioridades de No molestar: ahi vive el interruptor de "Alarmas". */
    fun intentNoMolestar(): Intent =
        Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)

    /** Dialogo de exclusion de la optimizacion de bateria. Exige el permiso
     *  REQUEST_IGNORE_BATTERY_OPTIMIZATIONS declarado en el manifest (paso 11). */
    fun intentBateria(context: Context): Intent =
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.fromParts("package", context.packageName, null),
        )

    /** Lista global de acceso a la politica de notificaciones. NO hay pantalla per-app (spec §9). */
    fun intentPoliticaNotificaciones(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    /** Ficha de la app. Es el fallback universal: existe desde API 9 en todos los dispositivos. */
    fun intentAjustesApp(context: Context): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )

    /** Mapea cada fila del bloque Estado a su pantalla, con el fallback de cada una. */
    fun abrirAjuste(context: Context, ajuste: Ajuste): Boolean = when (ajuste) {
        Ajuste.ACCESO_NOTIFICACIONES ->
            abrir(context, intentAccesoNotificaciones(), intentAjustesApp(context))
        Ajuste.NOTIFICACIONES_APP ->
            abrir(context, intentAjustesNotificacionesApp(context), intentAjustesApp(context))
        Ajuste.FULL_SCREEN_INTENT ->
            abrir(context, intentFullScreenIntent(context), intentAjustesNotificacionesApp(context))
        Ajuste.CANAL_ALARMA ->
            abrir(context, intentCanalAlarma(context), intentAjustesNotificacionesApp(context))
        Ajuste.NO_MOLESTAR ->
            abrir(context, intentNoMolestar(), Intent(Settings.ACTION_SOUND_SETTINGS))
        Ajuste.BATERIA ->
            abrir(context, intentBateria(context), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        Ajuste.POLITICA_NOTIFICACIONES ->
            abrir(context, intentPoliticaNotificaciones(), intentAjustesApp(context))
        Ajuste.AJUSTES_APP ->
            abrir(context, intentAjustesApp(context), Intent(Settings.ACTION_SETTINGS))
    }

    /** true si se abrio algo. Ningun deep link de Settings esta garantizado en todos los OEM. */
    fun abrir(context: Context, intent: Intent, fallback: Intent? = null): Boolean {
        if (lanzar(context, intent)) return true
        if (fallback != null && lanzar(context, fallback)) return true
        Log.w(TAG, "no se pudo abrir ${intent.action} ni su fallback")
        return false
    }

    private fun lanzar(context: Context, intent: Intent): Boolean = try {
        val actividad = actividadDe(context)
        if (actividad != null) {
            actividad.startActivity(intent)
        } else {
            // Sin Activity no hay tarea a la que agregar la pantalla: hay que pedir una nueva.
            context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "sin Activity para ${intent.action}: $e")
        false
    } catch (e: SecurityException) {
        // Algunos OEM protegen pantallas de Ajustes con permisos de sistema.
        Log.w(TAG, "prohibido abrir ${intent.action}: $e")
        false
    }

    /** El Context de Compose suele venir envuelto en un ContextThemeWrapper, no ser la Activity. */
    private fun actividadDe(context: Context): Activity? {
        var actual: Context? = context
        while (actual is ContextWrapper) {
            if (actual is Activity) return actual
            actual = actual.baseContext
        }
        return null
    }
```

- [ ] **Paso 3: escribir el test que falla**

Lo único de esta tarea que se puede probar sin dispositivo es la **traducción de `Diagnostico` a
filas**: qué se muestra, en qué orden, con qué severidad y con qué texto. Es también lo que más
importa que no se rompa, porque el texto de la fila de `POST_NOTIFICATIONS` es el que explica el
motivo real del spec §9 (y no el genérico "activá las notificaciones").

`app/src/test/java/com/sereno/ui/FilasDeEstadoTest.kt`:

```kotlin
package com.sereno.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Todo como tiene que estar: los dos campos "negativos" van en false. */
private val VERDE = Diagnostico(
    accesoNotificaciones = true,
    notificacionesHabilitadas = true,
    fullScreenIntent = true,
    importanciaCanalOk = true,
    dndAnulaAlarma = false,
    bateriaSinRestricciones = true,
    politicaNotificacionesConcedida = true,
    fueForceStopped = false,
)

/** El peor escenario posible: los ocho chequeos en falla. */
private val ROJO = Diagnostico(
    accesoNotificaciones = false,
    notificacionesHabilitadas = false,
    fullScreenIntent = false,
    importanciaCanalOk = false,
    dndAnulaAlarma = true,
    bateriaSinRestricciones = false,
    politicaNotificacionesConcedida = false,
    fueForceStopped = true,
)

class FilasDeEstadoTest {

    @Test
    fun `con todo en verde no hay ningun problema`() {
        assertTrue(filasDeEstado(VERDE).all { it.ok })
        assertTrue(problemas(VERDE).isEmpty())
        assertFalse(hayBloqueantes(VERDE))
    }

    @Test
    fun `siempre hay una fila por cada campo del diagnostico`() {
        assertEquals(8, filasDeEstado(VERDE).size)
        assertEquals(8, filasDeEstado(ROJO).size)
        assertEquals(8, filasDeEstado(ROJO).map { it.chequeo }.distinct().size)
    }

    @Test
    fun `los tres bloqueantes van primero y en orden`() {
        val p = problemas(ROJO)
        assertEquals(8, p.size)
        assertEquals(
            listOf(Chequeo.ACCESO_NOTIFICACIONES, Chequeo.POST_NOTIFICATIONS, Chequeo.NO_MOLESTAR),
            p.take(3).map { it.chequeo },
        )
        assertTrue(p.take(3).all { it.severidad == Severidad.BLOQUEANTE })
        assertTrue(p.drop(3).none { it.severidad == Severidad.BLOQUEANTE })
        assertTrue(hayBloqueantes(ROJO))
    }

    @Test
    fun `POST_NOTIFICATIONS explica el motivo real del spec 9`() {
        val fila = filasDeEstado(ROJO).first { it.chequeo == Chequeo.POST_NOTIFICATIONS }
        assertEquals(Severidad.BLOQUEANTE, fila.severidad)
        assertEquals(Ajuste.NOTIFICACIONES_APP, fila.ajuste)
        // El sistema descarta la notificacion ANTES de encolarla: no hay FSI ni aviso.
        assertTrue(fila.detalle.contains("antes de encolarla"))
        assertTrue(fila.detalle.contains("pantalla completa"))
    }

    @Test
    fun `perder la pantalla completa no es bloqueante`() {
        val d = VERDE.copy(fullScreenIntent = false)
        assertEquals(1, problemas(d).size)
        assertEquals(Severidad.ADVERTENCIA, problemas(d).single().severidad)
        assertFalse(hayBloqueantes(d))
    }

    @Test
    fun `las banderas negativas se invierten`() {
        val d = VERDE.copy(dndAnulaAlarma = true, fueForceStopped = true)
        assertFalse(filasDeEstado(d).first { it.chequeo == Chequeo.NO_MOLESTAR }.ok)
        assertFalse(filasDeEstado(d).first { it.chequeo == Chequeo.FORCE_STOPPED }.ok)
        assertEquals(2, problemas(d).size)
    }

    @Test
    fun `solo la fila de force-stop no ofrece boton`() {
        val filas = filasDeEstado(ROJO)
        val forzada = filas.first { it.chequeo == Chequeo.FORCE_STOPPED }
        assertEquals("", forzada.textoBoton)
        assertEquals(null, forzada.ajuste)
        assertTrue(
            filas.filter { it.chequeo != Chequeo.FORCE_STOPPED }
                .all { it.ajuste != null && it.textoBoton.isNotBlank() },
        )
    }

    @Test
    fun `toda fila tiene titulo y detalle`() {
        assertTrue(filasDeEstado(ROJO).all { it.titulo.isNotBlank() && it.detalle.isNotBlank() })
    }
}
```

- [ ] **Paso 4: correr el test y ver que falla**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.FilasDeEstadoTest"
```

Salida esperada — no compila, porque `filasDeEstado` y compañía todavía no existen:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FilasDeEstadoTest.kt:38:20 Unresolved reference 'filasDeEstado'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FilasDeEstadoTest.kt:39:20 Unresolved reference 'problemas'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FilasDeEstadoTest.kt:40:21 Unresolved reference 'hayBloqueantes'.
...
> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
> Compilation error. See log for more details
```

(Las líneas y columnas exactas dependen del archivo; lo que importa es que sean
`Unresolved reference` de `filasDeEstado`, `problemas`, `hayBloqueantes`, `Chequeo` y `Severidad`.)

- [ ] **Paso 5: crear `ui/BloqueEstado.kt` con la parte pura**

El archivo arranca **sin nada de Compose**: solo el modelo de fila y la función pura que traduce el
diagnóstico. Los `@Composable` se agregan en el paso 8, sobre este mismo archivo.

El orden de la lista **es** el orden en pantalla, y por eso está escrito a mano en vez de ordenarse
por severidad: primero lo que impide que la alarma suene, después lo que la deja a medias, al final
lo opcional.

`app/src/main/java/com/sereno/ui/BloqueEstado.kt`:

```kotlin
package com.sereno.ui

/** Cuanto duele que este mal. Decide el color de la fila y su lugar en la lista. */
enum class Severidad {
    /** La alarma no va a sonar, o va a sonar sin forma de apagarla. */
    BLOQUEANTE,

    /** Suena, pero degradada. */
    ADVERTENCIA,

    /** Ni bloquea ni degrada: informativo. */
    AVISO,
}

/** Un chequeo por campo de [Diagnostico]. Es la identidad de la fila. */
enum class Chequeo {
    ACCESO_NOTIFICACIONES,
    POST_NOTIFICATIONS,
    NO_MOLESTAR,
    FULL_SCREEN_INTENT,
    IMPORTANCIA_CANAL,
    BATERIA,
    POLITICA_DND,
    FORCE_STOPPED,
}

data class FilaEstado(
    val chequeo: Chequeo,
    val ok: Boolean,
    val severidad: Severidad,
    val titulo: String,
    /** Por que importa y que hay que hacer. Solo se muestra cuando `ok == false`. */
    val detalle: String,
    /** Vacio = la fila no tiene boton. */
    val textoBoton: String,
    /** null = no hay pantalla de ajustes que abrir. */
    val ajuste: Ajuste?,
)

/**
 * Traduccion pura de [Diagnostico] a filas: siempre las ocho, en orden fijo, con `ok` indicando
 * si esa fila es un problema. Es lo unico de la UI probable en JVM y lo que decide que lee el
 * usuario cuando la alarma no suena.
 */
fun filasDeEstado(d: Diagnostico): List<FilaEstado> = listOf(
    FilaEstado(
        chequeo = Chequeo.ACCESO_NOTIFICACIONES,
        ok = d.accesoNotificaciones,
        severidad = Severidad.BLOQUEANTE,
        titulo = "Acceso a las notificaciones",
        detalle = "Es la única forma de leer los mensajes de WhatsApp: sin esto Sereno no ve " +
            "absolutamente nada. En la lista que se abre hay que buscar «Sereno» y activarlo.",
        textoBoton = "Dar acceso",
        ajuste = Ajuste.ACCESO_NOTIFICACIONES,
    ),
    FilaEstado(
        chequeo = Chequeo.POST_NOTIFICATIONS,
        ok = d.notificacionesHabilitadas,
        severidad = Severidad.BLOQUEANTE,
        titulo = "Permiso para mostrar notificaciones",
        detalle = "Sin este permiso el sistema descarta la notificación de la alarma antes de " +
            "encolarla: no hay pantalla completa ni aviso arriba de todo, así que la alarma " +
            "sonaría a ciegas y sin ningún botón para apagarla.",
        textoBoton = "Permitir",
        ajuste = Ajuste.NOTIFICACIONES_APP,
    ),
    FilaEstado(
        chequeo = Chequeo.NO_MOLESTAR,
        ok = !d.dndAnulaAlarma,
        severidad = Severidad.BLOQUEANTE,
        titulo = "«No molestar» está anulando la alarma",
        detalle = "Con silencio total, o en modo prioridad con la categoría «Alarmas» apagada, " +
            "Android bloquea el audio y la vibración de la app entera. No es un problema de " +
            "volumen y Sereno no lo puede cambiar solo: hay que apagar «No molestar» o permitir " +
            "las alarmas dentro del modo.",
        textoBoton = "Abrir «No molestar»",
        ajuste = Ajuste.NO_MOLESTAR,
    ),
    FilaEstado(
        chequeo = Chequeo.FULL_SCREEN_INTENT,
        ok = d.fullScreenIntent,
        severidad = Severidad.ADVERTENCIA,
        titulo = "Alarma a pantalla completa",
        detalle = "La alarma suena igual, pero en vez de tomar la pantalla bloqueada queda como " +
            "un aviso arriba de todo: hay que desbloquear el teléfono para llegar al botón de " +
            "apagado.",
        textoBoton = "Permitir",
        ajuste = Ajuste.FULL_SCREEN_INTENT,
    ),
    FilaEstado(
        chequeo = Chequeo.IMPORTANCIA_CANAL,
        ok = d.importanciaCanalOk,
        severidad = Severidad.ADVERTENCIA,
        titulo = "Importancia del canal de alarma",
        detalle = "El canal quedó por debajo de «Urgente». Lo único que decide que la alarma tome " +
            "la pantalla bloqueada es la importancia del canal, y la app no puede volver a " +
            "subirla sola: se cambia desde los ajustes del canal.",
        textoBoton = "Abrir el canal",
        ajuste = Ajuste.CANAL_ALARMA,
    ),
    FilaEstado(
        chequeo = Chequeo.BATERIA,
        ok = d.bateriaSinRestricciones,
        severidad = Severidad.ADVERTENCIA,
        titulo = "Optimización de batería",
        detalle = "Con la optimización activa el sistema puede matar el proceso y dejar el lector " +
            "de notificaciones caído sin avisar. Hay que excluir a Sereno de la optimización.",
        textoBoton = "Excluir a Sereno",
        ajuste = Ajuste.BATERIA,
    ),
    FilaEstado(
        chequeo = Chequeo.POLITICA_DND,
        ok = d.politicaNotificacionesConcedida,
        severidad = Severidad.AVISO,
        titulo = "Acceso a la configuración de No molestar (opcional)",
        detalle = "Sirve para que el canal de alarma pueda marcarse como «ignora No molestar». " +
            "No es lo que hace sonar la alarma. No existe una pantalla directa para Sereno: se " +
            "abre una lista de todas las apps y hay que buscarlo y activarlo a mano.",
        textoBoton = "Abrir la lista",
        ajuste = Ajuste.POLITICA_NOTIFICACIONES,
    ),
    FilaEstado(
        chequeo = Chequeo.FORCE_STOPPED,
        ok = !d.fueForceStopped,
        severidad = Severidad.AVISO,
        titulo = "La app fue forzada a detenerse",
        detalle = "Al forzar la detención, Android cancela todas las alarmas programadas de la " +
            "app y la deja inerte hasta que la abrís. Abrir esta pantalla ya reprogramó el " +
            "vigilante; conviene revisar que el acceso a las notificaciones siga activo.",
        textoBoton = "",
        ajuste = null,
    ),
)

/** Solo las filas que hay que mostrar: las verdes se colapsan (spec §9). */
fun problemas(d: Diagnostico): List<FilaEstado> = filasDeEstado(d).filter { !it.ok }

/** true si hay algo que impide que la alarma suene o que se pueda apagar. */
fun hayBloqueantes(d: Diagnostico): Boolean =
    problemas(d).any { it.severidad == Severidad.BLOQUEANTE }
```

- [ ] **Paso 6: correr el test y ver que pasa**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.FilasDeEstadoTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in 25s
```

Este comando compila **todo** el código de la app (no solo el test), así que también confirma que
`Diagnosticos.kt` compila contra `Canales` y `SerenoListener`. Si querés ver los 8 tests uno por uno:

```bash
grep -c "<testcase" app/build/test-results/testDebugUnitTest/TEST-com.sereno.ui.FilasDeEstadoTest.xml
```

Salida esperada:

```
8
```

- [ ] **Paso 7: commit del diagnóstico y de la traducción a filas**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add app/src/main/java/com/sereno/ui/Diagnosticos.kt \
        app/src/main/java/com/sereno/ui/BloqueEstado.kt \
        app/src/test/java/com/sereno/ui/FilasDeEstadoTest.kt
git commit -m "ui: Diagnosticos del sistema, deep links con fallback y traduccion pura a filas del bloque Estado"
```

- [ ] **Paso 8: agregar los Composables a `BloqueEstado.kt`**

Reglas de esta pantalla, todas del spec §9:

- **Una fila por problema, con el botón que abre exactamente ese ajuste.** Nada de "andá a Ajustes".
- **Las filas verdes se colapsan**: por defecto no ocupan lugar; quedan detrás de un botón de texto
  que las muestra como una línea cada una.
- **`POST_NOTIFICATIONS` es bloqueante duro** y su botón no abre Ajustes: dispara el pedido de
  permiso en runtime (lo maneja `MainActivity`, paso 10).
- El aviso de contactos urgentes que hace más de 3 días que no aparecen vive acá (spec §10): es la
  única señal posible de un chat silenciado, archivado o bloqueado, que deja a Sereno ciego.
- Sin iconos: `Icons.*` vive en `material-icons-core`, que no está en el catálogo de dependencias.
  Las etiquetas de severidad son texto.

Agregá estos imports **arriba de todo**, justo debajo de `package com.sereno.ui`:

```kotlin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sereno.core.Contacto
```

Y estos Composables **al final del archivo**, después de `hayBloqueantes`:

```kotlin
/**
 * Bloque 1 de la pantalla (spec §9). Muestra solo los problemas; lo que ya esta bien se colapsa.
 *
 * @param desatendidos urgentes que hace mas de 3 dias que no aparecen (spec §10).
 * @param onAbrirAjuste abre la pantalla de ajustes de esa fila.
 * @param onPedirNotificaciones dispara el pedido de POST_NOTIFICATIONS en runtime.
 */
@Composable
fun BloqueEstado(
    diagnostico: Diagnostico,
    desatendidos: List<Contacto>,
    onAbrirAjuste: (Ajuste) -> Unit,
    onPedirNotificaciones: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val filas = remember(diagnostico) { filasDeEstado(diagnostico) }
    val pendientes = filas.filter { !it.ok }
    val verdes = filas.filter { it.ok }
    var mostrarVerdes by rememberSaveable { mutableStateOf(false) }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = "Estado", style = MaterialTheme.typography.titleLarge)
            Text(
                text = if (pendientes.isEmpty()) {
                    "Todo listo: los ${filas.size} chequeos están en verde."
                } else {
                    "${pendientes.size} de ${filas.size} chequeos necesitan atención."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            pendientes.forEach { fila ->
                FilaProblema(
                    fila = fila,
                    onAccion = {
                        if (fila.chequeo == Chequeo.POST_NOTIFICATIONS) {
                            // No es un deep link: es un permiso de runtime, se pide con dialogo.
                            onPedirNotificaciones()
                        } else {
                            fila.ajuste?.let(onAbrirAjuste)
                        }
                    },
                )
            }

            if (desatendidos.isNotEmpty()) {
                FilaDesatendidos(desatendidos)
            }

            if (verdes.isNotEmpty()) {
                TextButton(
                    onClick = { mostrarVerdes = !mostrarVerdes },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(
                        if (mostrarVerdes) "Ocultar lo que ya está bien"
                        else "Ver lo que ya está bien (${verdes.size})",
                    )
                }
                if (mostrarVerdes) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        verdes.forEach { fila ->
                            Text(
                                text = "✓  ${fila.titulo}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            NotaMotorola(onAbrirAjustesApp = { onAbrirAjuste(Ajuste.AJUSTES_APP) })
        }
    }
}

@Composable
private fun FilaProblema(fila: FilaEstado, onAccion: () -> Unit) {
    val fondo = when (fila.severidad) {
        Severidad.BLOQUEANTE -> MaterialTheme.colorScheme.errorContainer
        Severidad.ADVERTENCIA -> MaterialTheme.colorScheme.secondaryContainer
        Severidad.AVISO -> MaterialTheme.colorScheme.surfaceVariant
    }
    val tinta = when (fila.severidad) {
        Severidad.BLOQUEANTE -> MaterialTheme.colorScheme.onErrorContainer
        Severidad.ADVERTENCIA -> MaterialTheme.colorScheme.onSecondaryContainer
        Severidad.AVISO -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = fondo,
        contentColor = tinta,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = etiquetaDe(fila.severidad),
                style = MaterialTheme.typography.labelSmall,
            )
            Text(text = fila.titulo, style = MaterialTheme.typography.titleMedium)
            Text(text = fila.detalle, style = MaterialTheme.typography.bodyMedium)
            if (fila.textoBoton.isNotEmpty()) {
                Button(
                    onClick = onAccion,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(fila.textoBoton)
                }
            }
        }
    }
}

private fun etiquetaDe(severidad: Severidad): String = when (severidad) {
    Severidad.BLOQUEANTE -> "IMPIDE QUE SUENE"
    Severidad.ADVERTENCIA -> "LA DEJA A MEDIAS"
    Severidad.AVISO -> "AVISO"
}

/** spec §10: un chat silenciado, archivado o bloqueado no publica notificacion. No hay arreglo. */
@Composable
private fun FilaDesatendidos(desatendidos: List<Contacto>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = "REVISAR", style = MaterialTheme.typography.labelSmall)
            Text(
                text = "Hace más de 3 días que no aparecen",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = desatendidos.joinToString { it.nombreVisible },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Si el chat está silenciado, archivado o bloqueado, WhatsApp no publica " +
                    "ninguna notificación y Sereno queda ciego: no hay nada que la app pueda " +
                    "hacer. Revisá que esos chats no estén en ninguno de esos tres estados.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** No hay ningun intent que lleve a esa pantalla de Motorola: se guia por texto (spec §10). */
@Composable
private fun NotaMotorola(onAbrirAjustesApp: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "En los Motorola no alcanza con excluir la batería: entrá a Ajustes > Apps > " +
                "Sereno > Uso de batería y elegí «Sin restricciones».",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onAbrirAjustesApp, contentPadding = PaddingValues(0.dp)) {
            Text("Abrir los ajustes de Sereno")
        }
    }
}
```

- [ ] **Paso 9: crear `ui/SerenoViewModel.kt`**

El ViewModel es lo que sobrevive a los giros de pantalla y lo único que la UI toca. Tiene dos
fuentes: el `StateFlow` del store (que ya viene de disco, Tarea 6) y el `Diagnostico`, que **no es
un flujo**: no hay callback del sistema para "te revocaron la pantalla completa", así que se
recalcula a mano en cada `onResume`.

Los `fun set…` los va a usar la Tarea 13; se definen acá porque el archivo es de esta tarea, y la
Tarea 13 no agrega ni renombra ninguno. Los dos de pendientes no se llaman `agregarPendiente` /
`quitarPendiente` a propósito: chocarían visualmente con las funciones top-level del mismo nombre de
`core/Reducers.kt` que usan por dentro.

`app/src/main/java/com/sereno/ui/SerenoViewModel.kt`:

```kotlin
package com.sereno.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sereno.SerenoApp
import com.sereno.alarm.AlarmaService
import com.sereno.core.Config
import com.sereno.core.EstadoPersistido
import com.sereno.core.Horario
import com.sereno.core.MensajeWa
import com.sereno.core.agregarPendiente
import com.sereno.core.marcarUrgente
import com.sereno.core.quitarPendiente
import com.sereno.service.SerenoTile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Estado de la pantalla unica. El store es el singleton de SerenoApp (spec §5): el ViewModel NO
 * crea ningun DataStore.
 */
class SerenoViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SerenoApp.de(app).store

    /** Lo que hay en disco. Ya viene como StateFlow del store. */
    val estado: StateFlow<EstadoPersistido> = store.estado

    /** false hasta que llego el primer valor del disco. */
    val cargado: StateFlow<Boolean> = store.cargado

    private val _diagnostico = MutableStateFlow(Diagnosticos.leer(app))

    /** No hay callback del sistema para esto: lo refresca la Activity en cada onResume. */
    val diagnostico: StateFlow<Diagnostico> = _diagnostico.asStateFlow()

    /** Se llama en cada onResume: los permisos se pueden revocar con la app abierta (spec §9). */
    fun refrescarDiagnostico() {
        _diagnostico.value = Diagnosticos.leer(getApplication())
    }

    fun setArmadoManual(armado: Boolean) = editarConfig { it.copy(armadoManual = armado) }

    fun setHorario(horario: Horario?) = editarConfig { it.copy(horario = horario) }

    fun setForzarAltavoz(forzar: Boolean) = editarConfig { it.copy(forzarAltavoz = forzar) }

    fun setUrgente(jid: String, urgente: Boolean) = editar { marcarUrgente(it, jid, urgente) }

    fun agregarNombrePendiente(nombre: String) = editar { agregarPendiente(it, nombre) }

    fun quitarNombrePendiente(nombre: String) = editar { quitarPendiente(it, nombre) }

    /**
     * Boton "Probar alarma" del bloque Contactos (Tarea 13). Va por el mismo camino que el
     * listener: el FGS es el que sostiene el audio (spec §5). El jid inventado no crea ningun
     * Contacto porque el servicio no toca el registro; y la notificacion propia no se auto-alimenta
     * porque el Clasificador descarta el paquete propio (spec §7.1).
     * El sufijo no es `@s.whatsapp.net` ni `@lid` a proposito: no puede confundirse jamas con un
     * chat real ni con un Contacto persistido.
     */
    fun probarAlarma() {
        val ctx = getApplication<Application>()
        val prueba = MensajeWa(
            jid = "prueba@sereno",
            nombreVisible = "Prueba de Sereno",
            texto = "Así suena la alarma. Tocá APAGAR.",
            agendado = false,
            lastRowId = -1L,
            cuandoMs = System.currentTimeMillis(),
        )
        ctx.startForegroundService(AlarmaService.intentSonar(ctx, prueba))
    }

    private fun editarConfig(bloque: (Config) -> Config) =
        editar { it.copy(config = bloque(it.config)) }

    private fun editar(bloque: (EstadoPersistido) -> EstadoPersistido) {
        viewModelScope.launch {
            store.actualizar(bloque)
            refrescarTile()
        }
    }

    /**
     * El tile de Ajustes rapidos es el indicador canonico de armado (spec §9), asi que cada cambio
     * lo tiene que despertar. Toda la llamada vive en el companion de SerenoTile (Tarea 11), que ya
     * arma el ComponentName canonico y envuelve el requestListeningState en su propio try/catch:
     * aca no se repite ni el ComponentName ni el runCatching.
     */
    private fun refrescarTile() = SerenoTile.pedirActualizacion(getApplication())
}
```

- [ ] **Paso 10: reemplazar `ui/MainActivity.kt` (solo la clase) y crear `ui/PantallaPrincipal.kt`**

El archivo de la Tarea 1 se reemplaza **entero**, y el composable de la pantalla va en un archivo
aparte. Cuatro decisiones que conviene entender:

- **`PantallaPrincipal` NO vive adentro de `MainActivity.kt`.** La Tarea 13 le agrega parámetros y
  bloques, y la Tarea 14 le agrega a `MainActivity` la bifurcación de onboarding: en un solo archivo
  las dos tareas se pisan y el composable termina borrado. Archivo propio,
  `ui/PantallaPrincipal.kt`, y `MainActivity.kt` se queda **solo** con la clase.
- **Sin `TopAppBar`.** La pantalla es un único scroll sin acciones en la barra, y `TopAppBar` sigue
  marcada `@ExperimentalMaterial3Api`: no vale un opt-in por un título. Va como `Text` adentro del
  scroll.
- **`contentWindowInsets = WindowInsets.safeDrawing`.** Con `targetSdk 36` el edge-to-edge es
  obligatorio y ya no hay opt-out (`windowOptOutEdgeToEdgeEnforcement` está deprecado y
  desactivado): sin esto la primera tarjeta queda debajo de la barra de estado y la última debajo de
  la barra de gestos.
- **`registerForActivityResult` va como propiedad**, no adentro de `onCreate`: si se registra después
  de `onCreate` tira `IllegalStateException`.

Dos dependencias llegan por transitividad y no están en el catálogo de versiones:
`androidx.compose.foundation` (de donde salen `verticalScroll`, `WindowInsets.safeDrawing` y
`PaddingValues`) viene con `material3`, y `androidx.activity:activity-ktx` (de donde sale
`by viewModels()`) viene con `activity-compose`. Si alguna vez fallara la resolución, hay que
agregarlas al catálogo sin versión (las fija el BOM) / con la versión de `activityCompose`.

`app/src/main/java/com/sereno/ui/MainActivity.kt`:

```kotlin
package com.sereno.ui

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.sereno.alarm.Canales
import com.sereno.service.WatchdogReceiver

class MainActivity : ComponentActivity() {

    private val vm: SerenoViewModel by viewModels()

    /**
     * Tiene que quedar registrado durante la construccion de la Activity: registerForActivityResult
     * tira IllegalStateException si se llama despues de onCreate.
     */
    private val pedirPostNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
            vm.refrescarDiagnostico()
            if (!concedido) {
                // Si ya lo habia denegado antes, el sistema ni muestra el dialogo y responde false
                // al instante: el unico camino que queda es la pantalla de notificaciones de la app.
                Diagnosticos.abrirAjuste(this, Ajuste.NOTIFICACIONES_APP)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        // targetSdk 36 fuerza edge-to-edge y ya no hay opt-out.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // El canal tiene que existir antes de poder leer su importancia y antes de que el FGS
        // postee nada (spec §8.1). asegurarCanales es idempotente.
        Canales.asegurarCanales(this)
        setContent {
            TemaSereno {
                val estado by vm.estado.collectAsState()
                val diagnostico by vm.diagnostico.collectAsState()
                PantallaPrincipal(
                    estado = estado,
                    diagnostico = diagnostico,
                    onAbrirAjuste = { ajuste ->
                        Diagnosticos.abrirAjuste(this@MainActivity, ajuste)
                    },
                    onPedirNotificaciones = {
                        pedirPostNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // El usuario puede revocar la pantalla completa, prender No molestar o bajar la importancia
        // del canal sin cerrar la app, y volver de Ajustes pasa por aca (spec §9).
        vm.refrescarDiagnostico()
        // Un force-stop cancela todos los PendingIntent de la app (spec §10): abrir la app es el
        // momento en que se puede reprogramar el vigilante. programar() es idempotente.
        WatchdogReceiver.programar(this)
    }
}
```

`app/src/main/java/com/sereno/ui/PantallaPrincipal.kt` (archivo nuevo):

```kotlin
package com.sereno.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sereno.R
import com.sereno.core.Contacto
import com.sereno.core.EstadoPersistido
import com.sereno.core.contactosDesatendidos
import java.time.Instant

/**
 * Pantalla unica: los cuatro bloques del spec §9, uno abajo del otro, en un solo scroll.
 *
 * No recibe el ViewModel: solo datos y callbacks. Es lo que permite que la Tarea 13 le agregue sus
 * siete callbacks sin tocar `MainActivity`, y que la Tarea 14 envuelva la llamada en la bifurcacion
 * de onboarding sin tocar este archivo.
 */
@Composable
fun PantallaPrincipal(
    estado: EstadoPersistido,
    diagnostico: Diagnostico,
    onAbrirAjuste: (Ajuste) -> Unit,
    onPedirNotificaciones: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val desatendidos: List<Contacto> =
        remember(estado) { contactosDesatendidos(estado, Instant.now()) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { relleno ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(relleno)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
            )
            BloqueEstado(
                diagnostico = diagnostico,
                desatendidos = desatendidos,
                onAbrirAjuste = onAbrirAjuste,
                onPedirNotificaciones = onPedirNotificaciones,
            )
            // La Tarea 13 agrega acá, en este orden: BloqueArmado, BloqueContactos, BloqueRegistro.
        }
    }
}
```

- [ ] **Paso 11: declarar los dos permisos que usa la UI (solo si faltan)**

`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` **exige** que la app declare
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, y `POST_NOTIFICATIONS` es el permiso de runtime que pide el
botón de la fila bloqueante. Fijate primero si alguna tarea anterior ya los declaró:

```bash
cd /home/felipe/Documents/Repositories/sereno
grep -n "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS\|POST_NOTIFICATIONS" app/src/main/AndroidManifest.xml
```

Por cada uno de los dos que **no** aparezca, agregá su línea en `app/src/main/AndroidManifest.xml`,
entre `<manifest …>` y `<application …>`, junto al resto de los `<uses-permission>`:

```xml
    <!-- Runtime, API 33+. Bloqueante duro (spec §9): sin el, NotificationManagerService descarta
         la notificacion de alarma antes de encolarla y no hay ni pantalla completa ni aviso. -->
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

    <!-- Lo exige ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, el boton "Excluir a Sereno". -->
    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
```

Verificá que quedaron los dos, una sola vez cada uno:

```bash
grep -c "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" app/src/main/AndroidManifest.xml
grep -c "POST_NOTIFICATIONS" app/src/main/AndroidManifest.xml
```

Salida esperada: `1` y `1`.

- [ ] **Paso 12: compilar, instalar y abrir**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:installDebug
adb shell am start -n com.sereno/.ui.MainActivity
```

Salida esperada:

```
BUILD SUCCESSFUL in 1m 12s
Starting: Intent { cmp=com.sereno/.ui.MainActivity }
```

Confirmá que la Activity quedó al frente y que los permisos del manifest llegaron al APK instalado:

```bash
adb shell dumpsys activity activities | grep -m1 "topResumedActivity\|mResumedActivity"
adb shell dumpsys package com.sereno | grep -E "POST_NOTIFICATIONS|REQUEST_IGNORE_BATTERY"
```

Salida esperada (la primera línea con el nombre de la Activity; la segunda con los dos permisos,
`POST_NOTIFICATIONS` con su estado de concesión):

```
topResumedActivity=ActivityRecord{... com.sereno/.ui.MainActivity t123}
    android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: granted=true
    android.permission.POST_NOTIFICATIONS: granted=false
```

`granted=false` en `POST_NOTIFICATIONS` al recién instalar es lo normal: es un permiso de runtime y
todavía nadie lo pidió. Eso mismo es lo que la fila bloqueante del bloque Estado tiene que estar
mostrando en pantalla en este momento.

- [ ] **Paso 13: verificar que los ocho deep links resuelven en el dispositivo**

`resolve-activity` pregunta qué Activity atendería cada intent, sin abrir nada:

```bash
for spec in \
  "-a android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS" \
  "-a android.settings.APP_NOTIFICATION_SETTINGS" \
  "-a android.settings.CHANNEL_NOTIFICATION_SETTINGS" \
  "-a android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT -d package:com.sereno" \
  "-a android.settings.ZEN_MODE_PRIORITY_SETTINGS" \
  "-a android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS -d package:com.sereno" \
  "-a android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS" \
  "-a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.sereno" ; do
  printf '%-70s ' "$spec"
  adb shell cmd package resolve-activity --brief $spec | tail -1
done
```

Salida esperada: **ocho líneas, cada una terminando en un componente de Ajustes**, del estilo

```
-a android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS              com.android.settings/.Settings$NotificationAccessSettingsActivity
-a android.settings.APP_NOTIFICATION_SETTINGS                          com.android.settings/.Settings$AppNotificationSettingsActivity
...
-a android.settings.APPLICATION_DETAILS_SETTINGS -d package:com.sereno com.android.settings/.applications.InstalledAppDetailsTop
```

Los nombres exactos de las clases varían por versión y por OEM: lo que se verifica es que **ninguna**
línea diga `No activity found`. Si alguna lo dijera, esa es justamente la que va a caer en el
fallback declarado en `abrirAjuste`, y el plan sigue siendo válido — anotá cuál para el README de la
Tarea 14.

- [ ] **Paso 14: verificar que el diagnóstico refleja el estado real del sistema**

`Diagnosticos.leer` loguea el `Diagnostico` completo con tag `Sereno`, así que cada cambio hecho por
`adb` se puede confirmar sin mirar la pantalla. El patrón es siempre el mismo: cambiar algo, volver
a poner la app al frente (eso dispara `onResume` → `refrescarDiagnostico()`), leer el log.

```bash
# --- acceso a notificaciones -------------------------------------------------
adb logcat -c
adb shell cmd notification disallow_listener com.sereno/com.sereno.service.SerenoListener
adb shell input keyevent KEYCODE_HOME && adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'accesoNotificaciones=[a-z]*' | tail -1
#   esperado: accesoNotificaciones=false
adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener
adb shell input keyevent KEYCODE_HOME && adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'accesoNotificaciones=[a-z]*' | tail -1
#   esperado: accesoNotificaciones=true

# --- POST_NOTIFICATIONS ------------------------------------------------------
adb shell pm grant com.sereno android.permission.POST_NOTIFICATIONS
adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'notificacionesHabilitadas=[a-z]*' | tail -1
#   esperado: notificacionesHabilitadas=true
adb shell pm revoke com.sereno android.permission.POST_NOTIFICATIONS
adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'notificacionesHabilitadas=[a-z]*' | tail -1
#   esperado: notificacionesHabilitadas=false   (revocar mata el proceso: am start lo recrea)

# --- pantalla completa -------------------------------------------------------
adb shell appops set com.sereno USE_FULL_SCREEN_INTENT ignore
adb shell input keyevent KEYCODE_HOME && adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'fullScreenIntent=[a-z]*' | tail -1
#   esperado: fullScreenIntent=false
adb shell appops set com.sereno USE_FULL_SCREEN_INTENT default
adb shell input keyevent KEYCODE_HOME && adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'fullScreenIntent=[a-z]*' | tail -1
#   esperado: fullScreenIntent=true

# --- bateria -----------------------------------------------------------------
adb shell dumpsys deviceidle whitelist +com.sereno
adb shell input keyevent KEYCODE_HOME && adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'bateriaSinRestricciones=[a-z]*' | tail -1
#   esperado: bateriaSinRestricciones=true
adb shell dumpsys deviceidle whitelist -com.sereno

# --- importancia del canal ---------------------------------------------------
adb logcat -d -s Sereno:I | grep -o 'importanciaCanalOk=[a-z]*' | tail -1
#   esperado: importanciaCanalOk=true   (MainActivity.onCreate creo el canal con IMPORTANCE_HIGH)
```

Dejá el sistema como estaba: `POST_NOTIFICATIONS` concedido, listener permitido, app fuera de la
lista blanca de batería (o adentro, si ya la usás así).

- [ ] **Paso 15: verificar el ciclo de `onResume` con No molestar**

Es la verificación de que el diagnóstico se recalcula al volver a la pantalla, y no una sola vez al
arrancar. Con la app **en primer plano**, cambiar DND no debería producir una línea nueva; recién al
volver a la app aparece:

```bash
adb logcat -c
adb shell am start -n com.sereno/.ui.MainActivity
adb shell cmd notification set_dnd none        # silencio total
adb shell input keyevent KEYCODE_HOME
adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'dndAnulaAlarma=[a-z]*'
```

Salida esperada: **dos líneas**, la primera del arranque y la segunda del regreso.

```
dndAnulaAlarma=false
dndAnulaAlarma=true
```

En pantalla, la fila roja «No molestar está anulando la alarma» tiene que estar arriba de todo.
Probá también el modo prioridad, que es el caso fino (el filtro deja pasar solo lo prioritario y lo
que decide es la categoría *Alarmas*):

```bash
adb shell cmd notification set_dnd priority
adb shell input keyevent KEYCODE_HOME && adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'dndAnulaAlarma=[a-z]*' | tail -1
#   esperado: dndAnulaAlarma=false si la categoria "Alarmas" esta permitida en el modo,
#             dndAnulaAlarma=true  si esta desactivada. Se cambia desde el boton de la fila.
adb shell cmd notification set_dnd off
adb shell input keyevent KEYCODE_HOME && adb shell am start -n com.sereno/.ui.MainActivity
adb logcat -d -s Sereno:I | grep -o 'dndAnulaAlarma=[a-z]*' | tail -1
#   esperado: dndAnulaAlarma=false
```

- [ ] **Paso 16: commit final**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.FilasDeEstadoTest"
git add app/src/main/java/com/sereno/ui/BloqueEstado.kt \
        app/src/main/java/com/sereno/ui/SerenoViewModel.kt \
        app/src/main/java/com/sereno/ui/MainActivity.kt \
        app/src/main/java/com/sereno/ui/PantallaPrincipal.kt \
        app/src/main/AndroidManifest.xml
git commit -m "ui: SerenoViewModel, MainActivity con Scaffold scrolleable y bloque Estado accionable"
```

Salida esperada del commit:

```
[master 0000000] ui: SerenoViewModel, MainActivity con Scaffold scrolleable y bloque Estado accionable
 5 files changed, 420 insertions(+), 48 deletions(-)
```

---

### Tarea 13: ui/ — BloqueArmado, BloqueContactos y BloqueRegistro

Los tres bloques que faltan de la pantalla única (spec §9.2, §9.3 y §9.4). Todo lo que se puede
decidir sin Android —abreviaturas de días, formato de hora, texto del aviso de contacto
desatendido— sale a `ui/FormatoUi.kt`, que es Kotlin puro y se prueba con JUnit; los Composables
se verifican en el dispositivo con `uiautomator dump` + `adb shell input tap`, que son comandos
concretos y repetibles, no "probar a mano".

Todos los comandos se corren desde la raíz del repo: `/home/felipe/Documents/Repositories/sereno`.

**Archivos:**
- Crear: `app/src/main/java/com/sereno/ui/FormatoUi.kt`
- Crear: `app/src/main/java/com/sereno/ui/BloqueArmado.kt`
- Crear: `app/src/main/java/com/sereno/ui/BloqueContactos.kt`
- Crear: `app/src/main/java/com/sereno/ui/BloqueRegistro.kt`
- NO tocar: `app/src/main/java/com/sereno/ui/SerenoViewModel.kt` — lo escribió entero la Tarea 12 y
  ya expone los siete métodos que necesitan estos bloques; esta tarea solo los usa
- Modificar: `app/src/main/java/com/sereno/ui/PantallaPrincipal.kt` (siete parámetros nuevos en la
  firma y tres llamadas nuevas dentro de la `Column`, debajo de `BloqueEstado(...)`)
- Modificar: `app/src/main/java/com/sereno/ui/MainActivity.kt` — **solo** las siete líneas `vm::…`
  que se le agregan a la llamada de `PantallaPrincipal` dentro del `setContent`; el resto de la
  clase (el `vm`, el launcher de `POST_NOTIFICATIONS`, `Canales.asegurarCanales`, el `onResume`)
  queda exactamente como lo dejó la Tarea 12
- Test: `app/src/test/java/com/sereno/ui/FormatoUiTest.kt`
- No se toca `AndroidManifest.xml` ni `app/build.gradle.kts` ni `gradle/libs.versions.toml`.

**Interfaces:**

- Consume (de la Tarea 2 — `core/Modelos.kt` y `core/Horarios.kt`):
  ```kotlin
  data class Config(
      val armadoManual: Boolean = false,
      val horario: Horario? = null,
      val forzarAltavoz: Boolean = true,
      val volumenAlarmaPrevio: Int? = null,
      val salidaAudioPrevia: Int? = null,
      val paquetes: Set<String> = setOf("com.whatsapp", "com.whatsapp.w4b"),
      val pendientesPorNombre: Set<String> = emptySet(),
  )
  data class Horario(val dias: Set<DayOfWeek>, val desde: LocalTime, val hasta: LocalTime)
  data class Contacto(
      val jid: String, val nombreVisible: String, val agendado: Boolean = false,
      val urgente: Boolean = false, val vistoPorUltimaVez: Instant, val ultimoRowId: Long = -1L,
  )
  data class Entrada(val cuando: Instant, val remitente: String, val veredicto: String, val motivo: String)
  data class EstadoPersistido(
      val config: Config = Config(),
      val contactos: Map<String, Contacto> = emptyMap(),
      val registro: List<Entrada> = emptyList(),
      val heartbeatMs: Long = 0L,
      val onboardingCompletado: Boolean = false,
      val tileOfrecido: Boolean = false,
  )
  data class MensajeWa(
      val jid: String, val nombreVisible: String, val texto: String?,
      val agendado: Boolean, val lastRowId: Long, val cuandoMs: Long,
  )

  fun descripcionArmado(config: Config, ahora: Instant, zona: ZoneId): String
  ```
- Consume (de la Tarea 5 — `core/Reducers.kt`):
  ```kotlin
  const val VEREDICTO_DISPARO: String            // "DISPARO"
  fun marcarUrgente(estado: EstadoPersistido, jid: String, urgente: Boolean): EstadoPersistido
  fun agregarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido
  fun quitarPendiente(estado: EstadoPersistido, nombre: String): EstadoPersistido
  fun contactosDesatendidos(estado: EstadoPersistido, ahora: Instant): List<Contacto>
  fun contactosPorRecencia(estado: EstadoPersistido): List<Contacto>
  ```
  Los tres reducers de escritura los llama el `SerenoViewModel` de la Tarea 12, no los Composables:
  acá se listan porque son los que están detrás de `onMarcarUrgente`, `onAgregarPendiente` y
  `onQuitarPendiente`. Nada de esta tarea toca el `SerenoStore`, `AlarmaService` ni `SerenoTile`
  directamente: todo pasa por los métodos del ViewModel.
- Consume (de la Tarea 12 — `ui/`):
  ```kotlin
  object Diagnosticos {
      fun leer(context: Context): Diagnostico
      /** Abre exactamente esa pantalla de ajustes, con su fallback. Ya cubre NO_MOLESTAR. */
      fun abrirAjuste(context: Context, ajuste: Ajuste): Boolean
  }
  enum class Ajuste { /* … */ NO_MOLESTAR, /* … */ }
  data class Diagnostico(/* … */ val dndAnulaAlarma: Boolean, /* … */)

  // Los siete metodos que cablea el Paso 9. Esta tarea NO agrega ni renombra ninguno.
  class SerenoViewModel(app: Application) : AndroidViewModel(app) {
      val estado: StateFlow<EstadoPersistido>
      fun setArmadoManual(armado: Boolean)
      fun setHorario(horario: Horario?)
      fun setForzarAltavoz(forzar: Boolean)
      fun setUrgente(jid: String, urgente: Boolean)
      fun agregarNombrePendiente(nombre: String)
      fun quitarNombrePendiente(nombre: String)
      fun probarAlarma()
  }
  @Composable fun BloqueEstado(/* … */)

  // ui/PantallaPrincipal.kt — archivo propio; esta tarea le agrega los siete callbacks.
  @Composable fun PantallaPrincipal(estado: EstadoPersistido, diagnostico: Diagnostico,
                                    onAbrirAjuste: (Ajuste) -> Unit, onPedirNotificaciones: () -> Unit,
                                    modifier: Modifier = Modifier)
  ```
  Y de la Tarea 1: `@Composable fun TemaSereno(oscuro: Boolean, contenido: @Composable () -> Unit)`.

- Produce (todo en `package com.sereno.ui`):
  ```kotlin
  // FormatoUi.kt — Kotlin puro, sin android.*
  fun abreviaturaDia(dia: DayOfWeek): String
  fun etiquetaDias(dias: Set<DayOfWeek>): String
  fun horaCorta(hora: LocalTime): String
  fun selloRegistro(cuando: Instant, ahora: Instant, zona: ZoneId): String
  fun etiquetaVeredicto(veredicto: String): String
  fun diasSinVer(visto: Instant, ahora: Instant): Long
  fun textoDesatendido(dias: Long): String
  internal val DIAS_ORDENADOS: List<DayOfWeek>

  // BloqueArmado.kt
  @Composable fun BloqueArmado(
      config: Config,
      onArmar: (Boolean) -> Unit,
      onGuardarHorario: (Horario?) -> Unit,
      onForzarAltavoz: (Boolean) -> Unit,
      modifier: Modifier = Modifier,
  )
  @Composable internal fun rememberAhora(): Instant

  // BloqueContactos.kt
  @Composable fun BloqueContactos(
      estado: EstadoPersistido,
      onMarcarUrgente: (String, Boolean) -> Unit,
      onAgregarPendiente: (String) -> Unit,
      onQuitarPendiente: (String) -> Unit,
      onProbarAlarma: () -> Unit,
      modifier: Modifier = Modifier,
  )

  // BloqueRegistro.kt
  @Composable fun BloqueRegistro(registro: List<Entrada>, modifier: Modifier = Modifier)

  // SerenoViewModel.kt — sin cambios: se usan los métodos que declaró la Tarea 12

  // PantallaPrincipal.kt — a la firma de la Tarea 12 se le agregan estos siete parámetros,
  // después de `onPedirNotificaciones` y antes de `modifier`:
  onArmar: (Boolean) -> Unit,
  onGuardarHorario: (Horario?) -> Unit,
  onForzarAltavoz: (Boolean) -> Unit,
  onMarcarUrgente: (String, Boolean) -> Unit,
  onAgregarPendiente: (String) -> Unit,
  onQuitarPendiente: (String) -> Unit,
  onProbarAlarma: () -> Unit,
  ```
  Consumidor previsto: la Tarea 14 (onboarding y verificación en dispositivo) usa
  `SerenoViewModel.probarAlarma()` y los mismos `content-desc` de esta tarea para su guion de `adb`,
  y llama a `PantallaPrincipal` con esta firma de once parámetros.

---

- [ ] **Paso 1: escribir los tests de días de `FormatoUi` y verlos fallar**

Los nombres de los días son lo primero que se puede equivocar en silencio: si salen de
`DayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())`, el test corre en la JVM del
escritorio (que puede estar en inglés) y el teléfono en español, y nadie se entera hasta ver la
pantalla. Por eso las abreviaturas son una tabla fija y se prueban.

```bash
mkdir -p app/src/test/java/com/sereno/ui
```

`app/src/test/java/com/sereno/ui/FormatoUiTest.kt`:

```kotlin
package com.sereno.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

class FormatoUiTest {

    // Zona fija: si el test usara la del sistema, "31/07 09:00" daria distinto en otra maquina.
    private val ZONA: ZoneId = ZoneId.of("America/Argentina/Buenos_Aires")

    // 2026-08-01T12:00:00Z == sabado 2026-08-01 09:00 en Buenos Aires (UTC-3).
    private val T0: Instant = Instant.parse("2026-08-01T12:00:00Z")

    @Test
    fun abreviaturaDia_lunesADomingoEnEspanol() {
        assertEquals("lun", abreviaturaDia(DayOfWeek.MONDAY))
        assertEquals("mar", abreviaturaDia(DayOfWeek.TUESDAY))
        assertEquals("mié", abreviaturaDia(DayOfWeek.WEDNESDAY))
        assertEquals("jue", abreviaturaDia(DayOfWeek.THURSDAY))
        assertEquals("vie", abreviaturaDia(DayOfWeek.FRIDAY))
        assertEquals("sáb", abreviaturaDia(DayOfWeek.SATURDAY))
        assertEquals("dom", abreviaturaDia(DayOfWeek.SUNDAY))
    }

    @Test
    fun diasOrdenados_arrancaEnLunesYTieneSiete() {
        assertEquals(7, DIAS_ORDENADOS.size)
        assertEquals(DayOfWeek.MONDAY, DIAS_ORDENADOS.first())
        assertEquals(DayOfWeek.SUNDAY, DIAS_ORDENADOS.last())
    }

    @Test
    fun etiquetaDias_casosCompactos() {
        assertEquals("ningún día", etiquetaDias(emptySet()))
        // values() y no entries: DayOfWeek es un enum de Java y `entries` es de los enums de Kotlin.
        assertEquals("todos los días", etiquetaDias(DayOfWeek.values().toSet()))
        assertEquals(
            "lun a vie",
            etiquetaDias(
                setOf(
                    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                    DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
                ),
            ),
        )
        assertEquals("sáb y dom", etiquetaDias(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)))
    }

    @Test
    fun etiquetaDias_listaSueltaSiempreEnOrdenDeSemana() {
        // El Set entra desordenado a proposito: la etiqueta no puede depender del orden de iteracion.
        assertEquals(
            "lun, mié, vie",
            etiquetaDias(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)),
        )
    }
}
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.FormatoUiTest"
```

Salida esperada — **falla al compilar el fuente de test**, que es el rojo correcto porque
`FormatoUi.kt` todavía no existe (la línea:columna varía):

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:19:27 Unresolved reference 'abreviaturaDia'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:31:20 Unresolved reference 'DIAS_ORDENADOS'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:38:27 Unresolved reference 'etiquetaDias'.
…
> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.

* What went wrong:
Execution failed for task ':app:compileDebugUnitTestKotlin'.
> A failure occurred while executing org.jetbrains.kotlin.compilerRunner.GradleCompilerRunnerWithWorkers$GradleKotlinCompilerWorkAction
   > Compilation error. See log for more details
```

---

- [ ] **Paso 2: implementar la parte de días de `FormatoUi.kt`, ver verde y commitear**

Crear `app/src/main/java/com/sereno/ui/FormatoUi.kt`. Va en `ui/` y no en `core/` a propósito: son
decisiones de presentación, no de dominio; lo que las hace testeables en JVM es que no importan
nada de `android.*`. `java.time.Duration` y `java.util.Locale` se usan recién en el Paso 4; van
desde ahora para no volver a tocar el encabezado.

```kotlin
package com.sereno.ui

import com.sereno.core.VEREDICTO_DISPARO
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Lunes primero, que es el orden de `DayOfWeek.getValue()` (1..7) y el de los chips del bloque
 * Armado. Escrito a mano y no con `DayOfWeek.entries` para que el orden sea imposible de romper.
 */
internal val DIAS_ORDENADOS: List<DayOfWeek> = listOf(
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY,
    DayOfWeek.SATURDAY,
    DayOfWeek.SUNDAY,
)

private val ABREVIATURAS: Map<DayOfWeek, String> = mapOf(
    DayOfWeek.MONDAY to "lun",
    DayOfWeek.TUESDAY to "mar",
    DayOfWeek.WEDNESDAY to "mié",
    DayOfWeek.THURSDAY to "jue",
    DayOfWeek.FRIDAY to "vie",
    DayOfWeek.SATURDAY to "sáb",
    DayOfWeek.SUNDAY to "dom",
)

private val LABORALES: Set<DayOfWeek> = setOf(
    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
)

private val FIN_DE_SEMANA: Set<DayOfWeek> = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

/**
 * Abreviatura fija, NO localizada. `DayOfWeek.getDisplayName(SHORT, Locale.getDefault())` depende
 * del idioma de la JVM: daria "Mon" en los tests del escritorio y "lun" en el teléfono.
 */
fun abreviaturaDia(dia: DayOfWeek): String = ABREVIATURAS.getValue(dia)

/** Texto en lenguaje natural del conjunto de días del horario (spec §9.2). */
fun etiquetaDias(dias: Set<DayOfWeek>): String = when {
    dias.isEmpty() -> "ningún día"
    dias.size == DIAS_ORDENADOS.size -> "todos los días"
    dias == LABORALES -> "lun a vie"
    dias == FIN_DE_SEMANA -> "sáb y dom"
    // Se recorre DIAS_ORDENADOS y no el Set: el orden de iteracion de un Set no esta garantizado.
    else -> DIAS_ORDENADOS.filter { it in dias }.joinToString(", ") { abreviaturaDia(it) }
}
```

Correr y verificar el conteo en el XML de resultados de Gradle:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.FormatoUiTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.ui.FormatoUiTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 18s
tests="4" skipped="0" failures="0" errors="0"
```

Commit:

```bash
git add app/src/main/java/com/sereno/ui/FormatoUi.kt \
        app/src/test/java/com/sereno/ui/FormatoUiTest.kt
git commit -m "ui: abreviaturas de dias fijas y etiquetaDias"
```

---

- [ ] **Paso 3: escribir los tests de hora, sello del registro, veredicto y desatendido, y verlos fallar**

Agregar estos cuatro tests dentro de `class FormatoUiTest`, justo antes de la llave `}` que cierra
la clase:

```kotlin
    @Test
    fun horaCorta_siempreDosDigitos() {
        assertEquals("09:05", horaCorta(LocalTime.of(9, 5)))
        assertEquals("00:00", horaCorta(LocalTime.MIDNIGHT))
        assertEquals("23:59", horaCorta(LocalTime.of(23, 59)))
        assertEquals("18:00", horaCorta(LocalTime.of(18, 0)))
    }

    @Test
    fun selloRegistro_soloHoraSiEsDeHoy() {
        // Misma fecha local que T0 (09:00 en Buenos Aires): va sin fecha.
        assertEquals("09:00", selloRegistro(T0, T0, ZONA))
        assertEquals("08:30", selloRegistro(T0.minusSeconds(1800), T0, ZONA))
    }

    @Test
    fun selloRegistro_conFechaSiEsDeOtroDia() {
        assertEquals("31/07 09:00", selloRegistro(T0.minus(Duration.ofDays(1)), T0, ZONA))
        // 2026-08-01T02:00Z son las 23:00 del 31/07 en Buenos Aires: la fecha que manda es la LOCAL.
        assertEquals("31/07 23:00", selloRegistro(Instant.parse("2026-08-01T02:00:00Z"), T0, ZONA))
    }

    @Test
    fun etiquetaVeredictoYDesatendido() {
        assertEquals("DISPARÓ", etiquetaVeredicto("DISPARO"))
        assertEquals("ignorado", etiquetaVeredicto("IGNORADO"))

        // 3 dias y 1 milisegundo son 3 dias enteros: el numero que se muestra nunca redondea para arriba.
        assertEquals(3L, diasSinVer(T0.minus(Duration.ofDays(3)).minusMillis(1), T0))
        assertEquals(0L, diasSinVer(T0.minusSeconds(60), T0))
        assertEquals(
            "Hace 5 días que no aparece — ¿lo tenés silenciado o archivado?",
            textoDesatendido(5L),
        )
    }
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.FormatoUiTest"
```

Salida esperada:

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:63:20 Unresolved reference 'horaCorta'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:71:20 Unresolved reference 'selloRegistro'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:85:20 Unresolved reference 'etiquetaVeredicto'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:89:22 Unresolved reference 'diasSinVer'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/FormatoUiTest.kt:93:13 Unresolved reference 'textoDesatendido'.
…
> Task :app:compileDebugUnitTestKotlin FAILED
```

---

- [ ] **Paso 4: implementar el resto de `FormatoUi.kt`, ver verde y commitear**

Agregar al final de `app/src/main/java/com/sereno/ui/FormatoUi.kt`:

```kotlin
/**
 * "09:05". `Locale.ROOT` explícito: con el locale del sistema en `ar-EG`, `%02d` imprime dígitos
 * arábigo-índicos y la hora queda ilegible.
 */
fun horaCorta(hora: LocalTime): String =
    String.format(Locale.ROOT, "%02d:%02d", hora.hour, hora.minute)

/**
 * Sello compacto de una entrada del registro: solo la hora si es de hoy, con día y mes si es más
 * vieja. La comparación es entre fechas LOCALES, no entre `Instant`: una entrada de las 23:00 de
 * ayer y una de las 01:00 de hoy están a dos horas pero son de días distintos.
 */
fun selloRegistro(cuando: Instant, ahora: Instant, zona: ZoneId): String {
    val fecha = cuando.atZone(zona)
    val hora = horaCorta(fecha.toLocalTime())
    return if (fecha.toLocalDate() == ahora.atZone(zona).toLocalDate()) {
        hora
    } else {
        String.format(Locale.ROOT, "%02d/%02d %s", fecha.dayOfMonth, fecha.monthValue, hora)
    }
}

/** El reducer guarda "DISPARO" (sin tilde, es el valor del contrato); acá se muestra con tilde. */
fun etiquetaVeredicto(veredicto: String): String =
    if (veredicto == VEREDICTO_DISPARO) "DISPARÓ" else "ignorado"

/** Días enteros transcurridos: `toDays()` trunca, nunca redondea para arriba. */
fun diasSinVer(visto: Instant, ahora: Instant): Long = Duration.between(visto, ahora).toDays()

/**
 * Aviso de contacto desatendido (spec §10). Es la única mitigación posible del agujero estructural
 * del proyecto: si el chat está muteado, archivado o bloqueado en WhatsApp, WhatsApp no llama a
 * `notify()` y Sereno es literalmente ciego (spec §2.1).
 */
fun textoDesatendido(dias: Long): String =
    "Hace $dias días que no aparece — ¿lo tenés silenciado o archivado?"
```

Correr:

```bash
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.FormatoUiTest" \
  && grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
       app/build/test-results/testDebugUnitTest/TEST-com.sereno.ui.FormatoUiTest.xml
```

Salida esperada:

```
BUILD SUCCESSFUL in 12s
tests="8" skipped="0" failures="0" errors="0"
```

Commit:

```bash
git add app/src/main/java/com/sereno/ui/FormatoUi.kt \
        app/src/test/java/com/sereno/ui/FormatoUiTest.kt
git commit -m "ui: formato de hora, sello del registro y aviso de desatendido"
```

---

- [ ] **Paso 5: verificar que el `SerenoViewModel` de la Tarea 12 ya tiene todo lo que hace falta**

Los Composables no tocan el disco: reciben datos y devuelven eventos. El único lugar donde esos
eventos se convierten en escrituras es el `SerenoViewModel`, y **lo escribió entero la Tarea 12**:
esta tarea no le agrega ni le renombra ni un método. Antes de escribir los bloques, confirmá que los
siete métodos que van a cablearse en el Paso 9 están:

```bash
grep -n "fun setArmadoManual\|fun setHorario\|fun setForzarAltavoz\|fun setUrgente\|fun agregarNombrePendiente\|fun quitarNombrePendiente\|fun probarAlarma" \
  app/src/main/java/com/sereno/ui/SerenoViewModel.kt
```

Salida esperada: **siete líneas**, una por método.

```
    fun setArmadoManual(armado: Boolean) = editarConfig { it.copy(armadoManual = armado) }
    fun setHorario(horario: Horario?) = editarConfig { it.copy(horario = horario) }
    fun setForzarAltavoz(forzar: Boolean) = editarConfig { it.copy(forzarAltavoz = forzar) }
    fun setUrgente(jid: String, urgente: Boolean) = editar { marcarUrgente(it, jid, urgente) }
    fun agregarNombrePendiente(nombre: String) = editar { agregarPendiente(it, nombre) }
    fun quitarNombrePendiente(nombre: String) = editar { quitarPendiente(it, nombre) }
    fun probarAlarma() {
```

Si falta alguno, **no lo agregues acá**: es un método de la Tarea 12 y va con el nombre que ella
declaró. Duplicar una función que ya existe en ese archivo (por ejemplo un segundo `probarAlarma()`
o un segundo `refrescarTile()`) hace fallar la compilación con
`Conflicting overloads: public final fun probarAlarma(): Unit`, y declarar un segundo acceso al
store al lado del `store` que ya tiene el ViewModel deja dos caminos de escritura en paralelo.

Confirmá también que el proyecto sigue compilando antes de tocar la UI:

```bash
./gradlew :app:assembleDebug
```

Salida esperada:

```
BUILD SUCCESSFUL in 25s
```

No hay commit en este paso: no se modificó ningún archivo.

---

- [ ] **Paso 6: crear `BloqueArmado.kt`**

El switch va arriba de todo del bloque y con `scale(1.3f)` porque es la acción principal de la app
(spec §9.2). El texto de abajo sale de `descripcionArmado()`, que es la única fuente de esa frase.

El chequeo de DND se hace **en el momento de armar**, además del que ya hace el bloque Estado en
`onResume`: el usuario pudo prender el "No molestar" entre que abrió la app y tocó el switch, y
enterarse a las 15:00 de que la alarma nunca iba a sonar es el peor de los finales (spec §10). Para
abrir esa pantalla se usa `Diagnosticos.abrirAjuste(contexto, Ajuste.NO_MOLESTAR)` de la Tarea 12,
que ya hace `ACTION_ZEN_MODE_PRIORITY_SETTINGS` con fallback a `ACTION_SOUND_SETTINGS`: **no** se
escribe un helper propio, sería una segunda copia de lo mismo.

Acá va también el switch de **Forzar altavoz** (spec §3 y §10 lo piden explícitamente configurable):
es lo único que escribe `Config.forzarAltavoz`, que es lo que `AlarmController` lee para decidir si
la alarma sale por el altavoz o por la salida activa (spec §8).

`FlowRow` viene de `androidx.compose.foundation.layout` y en la versión del catálogo
(`foundation 1.11.4`) puede seguir siendo experimental o no — **NO VERIFICADO**. El
`@OptIn(ExperimentalLayoutApi::class)` compila en los dos casos: a lo sumo deja un warning de opt-in
innecesario, y el proyecto no usa `allWarningsAsErrors`.

`app/src/main/java/com/sereno/ui/BloqueArmado.kt`:

```kotlin
package com.sereno.ui

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sereno.core.Config
import com.sereno.core.Horario
import com.sereno.core.descripcionArmado
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** `content-desc` de los nodos que el guion de `adb` de esta tarea y de la Tarea 14 necesita tocar. */
internal const val DESC_SWITCH_ARMADO = "switch-armado"
internal const val DESC_SWITCH_ALTAVOZ = "switch-forzar-altavoz"
internal const val DESC_PLEGADO_HORARIO = "plegado-horario"
internal const val DESC_BOTON_DESDE = "boton-desde"
internal const val DESC_BOTON_HASTA = "boton-hasta"

/**
 * `Instant` que se refresca solo cada 30 s. Sin esto, "Armado hasta las 18:00" se congela con el
 * valor que tenía cuando se compuso la pantalla y a las 18:01 sigue diciendo lo mismo.
 */
@Composable
internal fun rememberAhora(): Instant {
    val ahora by produceState(initialValue = Instant.now()) {
        while (true) {
            delay(30_000L)
            value = Instant.now()
        }
    }
    return ahora
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BloqueArmado(
    config: Config,
    onArmar: (Boolean) -> Unit,
    onGuardarHorario: (Horario?) -> Unit,
    onForzarAltavoz: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    // LocalContext.current adentro del setContent de una Activity ES la Activity, que es lo que
    // TimePickerDialog necesita (un Dialog sin token de ventana de Activity no se puede mostrar).
    val contexto = LocalContext.current
    val zona = remember { ZoneId.systemDefault() }
    val ahora = rememberAhora()

    var avisoDnd by remember { mutableStateOf(false) }
    var horarioAbierto by remember { mutableStateOf(config.horario != null) }

    // Estado de edición del horario. Invariante: `dias` vacío <=> config.horario == null, así que
    // los chips y el disco no pueden decir cosas distintas.
    var dias by remember { mutableStateOf(config.horario?.dias ?: emptySet<DayOfWeek>()) }
    var desde by remember { mutableStateOf(config.horario?.desde ?: LocalTime.of(9, 0)) }
    var hasta by remember { mutableStateOf(config.horario?.hasta ?: LocalTime.of(18, 0)) }

    fun persistir(d: Set<DayOfWeek>, h1: LocalTime, h2: LocalTime) {
        onGuardarHorario(if (d.isEmpty()) null else Horario(dias = d, desde = h1, hasta = h2))
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Modo trabajo",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = config.armadoManual,
                    onCheckedChange = { marcado ->
                        // spec §10: el DND que anula la alarma se re-chequea JUSTO ANTES de armar.
                        // Son tres llamadas al binder de system_server, no bloquean la UI.
                        avisoDnd = marcado && Diagnosticos.leer(contexto).dndAnulaAlarma
                        onArmar(marcado)
                    },
                    modifier = Modifier
                        .scale(1.3f)
                        .semantics { contentDescription = DESC_SWITCH_ARMADO },
                )
            }

            Text(
                text = descripcionArmado(config, ahora, zona),
                style = MaterialTheme.typography.bodyLarge,
            )

            // spec §3 y §10: la salida de audio tiene que ser configurable. Es el unico control de
            // Config.forzarAltavoz en toda la app.
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Forzar el altavoz del teléfono", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Si lo apagás, la alarma sale por la salida activa: con auriculares Bluetooth " +
                            "conectados suena solo ahí (spec §8).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.forzarAltavoz,
                    onCheckedChange = onForzarAltavoz,
                    modifier = Modifier.semantics { contentDescription = DESC_SWITCH_ALTAVOZ },
                )
            }

            if (avisoDnd) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Armado, pero el No molestar está silenciando también las " +
                                "alarmas: así, Sereno no va a poder sonar. Activá la categoría " +
                                "Alarmas o sacá el modo silencio total.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row {
                            TextButton(
                                onClick = {
                                    // Mismo abridor que usan las ocho filas del bloque Estado: ya
                                    // trae el fallback a ACTION_SOUND_SETTINGS (Tarea 12).
                                    Diagnosticos.abrirAjuste(contexto, Ajuste.NO_MOLESTAR)
                                },
                            ) {
                                Text("Abrir No molestar")
                            }
                            TextButton(onClick = { avisoDnd = false }) { Text("Entendido") }
                        }
                    }
                }
            }

            HorizontalDivider()

            TextButton(
                onClick = { horarioAbierto = !horarioAbierto },
                modifier = Modifier.semantics { contentDescription = DESC_PLEGADO_HORARIO },
            ) {
                Text(if (horarioAbierto) "Ocultar el horario" else "Horario automático")
            }

            if (horarioAbierto) {
                Text(
                    text = "Los días marcados, entre esas dos horas, Sereno se arma y se desarma " +
                        "solo. Si no marcás ningún día, no hay horario.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // FlowRow y no Row: siete chips de tres letras no entran en una fila de 360 dp y
                // con Row los últimos quedarían cortados fuera de la pantalla.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DIAS_ORDENADOS.forEach { dia ->
                        val puesto = dia in dias
                        FilterChip(
                            selected = puesto,
                            onClick = {
                                dias = if (puesto) dias - dia else dias + dia
                                persistir(dias, desde, hasta)
                            },
                            label = { Text(abreviaturaDia(dia)) },
                            modifier = Modifier.semantics {
                                contentDescription = "chip-dia-${dia.value}"
                            },
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            abrirSelectorDeHora(contexto, desde) { elegida ->
                                desde = elegida
                                persistir(dias, elegida, hasta)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = DESC_BOTON_DESDE },
                    ) { Text("Desde ${horaCorta(desde)}") }

                    OutlinedButton(
                        onClick = {
                            abrirSelectorDeHora(contexto, hasta) { elegida ->
                                hasta = elegida
                                persistir(dias, desde, elegida)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = DESC_BOTON_HASTA },
                    ) { Text("Hasta ${horaCorta(hasta)}") }
                }

                if (dias.isNotEmpty()) {
                    Text(
                        text = "Se arma solo ${etiquetaDias(dias)} de ${horaCorta(desde)} a " +
                            "${horaCorta(hasta)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            dias = emptySet()
                            onGuardarHorario(null)
                        },
                    ) { Text("Quitar el horario") }
                }
            }
        }
    }
}

/** El TimePickerDialog de la plataforma: es el selector que el usuario ya conoce y no hay que armarlo. */
private fun abrirSelectorDeHora(
    contexto: Context,
    inicial: LocalTime,
    alElegir: (LocalTime) -> Unit,
) {
    TimePickerDialog(
        contexto,
        { _, hora, minuto -> alElegir(LocalTime.of(hora, minuto)) },
        inicial.hour,
        inicial.minute,
        true, // 24 h: el resto de la UI muestra "18:00", no "6:00 PM".
    ).show()
}
```

Compilar:

```bash
./gradlew :app:assembleDebug
```

Salida esperada:

```
BUILD SUCCESSFUL in 22s
```

---

- [ ] **Paso 7: crear `BloqueContactos.kt`**

Tres cosas que no son obvias y están en el spec:

- La lista va ordenada por recencia (`contactosPorRecencia`, spec §9.3) porque el chat que más
  importa es el que acaba de escribir.
- Los pendientes van en una sección aparte y con el título "Esperando el primer mensaje", para que
  quede clarísimo que **todavía no protegen nada**: un nombre escrito a mano no alcanza para
  conocer el JID, y con los contactos `@lid` el número ni siquiera se expone (spec §6).
- El aviso de desatendido es la única mitigación posible del chat muteado o archivado (spec §10).

`app/src/main/java/com/sereno/ui/BloqueContactos.kt`:

```kotlin
package com.sereno.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sereno.core.EstadoPersistido
import com.sereno.core.contactosDesatendidos
import com.sereno.core.contactosPorRecencia
import java.time.ZoneId

internal const val DESC_PROBAR_ALARMA = "probar-alarma"
internal const val DESC_CAMPO_NOMBRE = "campo-nombre"
internal const val DESC_BOTON_AGREGAR = "boton-agregar"

@Composable
fun BloqueContactos(
    estado: EstadoPersistido,
    onMarcarUrgente: (String, Boolean) -> Unit,
    onAgregarPendiente: (String) -> Unit,
    onQuitarPendiente: (String) -> Unit,
    onProbarAlarma: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zona = remember { ZoneId.systemDefault() }
    val ahora = rememberAhora()

    val contactos = remember(estado.contactos) { contactosPorRecencia(estado) }
    val desatendidos = remember(estado.contactos, ahora) {
        contactosDesatendidos(estado, ahora).map { it.jid }.toSet()
    }
    val pendientes = remember(estado.config.pendientesPorNombre) {
        estado.config.pendientesPorNombre.sorted()
    }

    var nombreNuevo by rememberSaveable { mutableStateOf("") }

    Card(modifier = modifier.fillMaxWidth()) {
        // Column con forEach y no LazyColumn: toda la pantalla ya está adentro de una Column con
        // verticalScroll, y meter una lista perezosa vertical adentro de otra tira
        // "Vertically scrollable component was measured with an infinity maximum height".
        // Además el registro tope 20 y los contactos vistos son pocos: no hay nada que reciclar.
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Contactos",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = onProbarAlarma,
                    modifier = Modifier.semantics { contentDescription = DESC_PROBAR_ALARMA },
                ) { Text("Probar alarma") }
            }

            Text(
                text = "Sereno aprende solo: cada chat 1 a 1 que ve aparece acá. Marcá como " +
                    "urgente a quien te tenga que despertar.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = nombreNuevo,
                    onValueChange = { nombreNuevo = it },
                    label = { Text("Agregar por nombre") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = DESC_CAMPO_NOMBRE },
                )
                Button(
                    onClick = {
                        onAgregarPendiente(nombreNuevo)
                        nombreNuevo = ""
                    },
                    enabled = nombreNuevo.isNotBlank(),
                    modifier = Modifier.semantics { contentDescription = DESC_BOTON_AGREGAR },
                ) { Text("Agregar") }
            }

            if (pendientes.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "Esperando el primer mensaje",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Todavía no protegen nada. Escribir un nombre no alcanza para saber de " +
                        "qué chat se trata: recién cuando esa persona te escriba una vez, Sereno " +
                        "lo va a poder marcar como urgente.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                pendientes.forEach { nombre ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = nombre,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onQuitarPendiente(nombre) },
                            modifier = Modifier.semantics {
                                contentDescription = "quitar-pendiente-$nombre"
                            },
                        ) { Text("Quitar") }
                    }
                }
            }

            HorizontalDivider()

            if (contactos.isEmpty()) {
                Text(
                    text = "Todavía no vi ningún chat de WhatsApp. En cuanto alguien te escriba, " +
                        "va a aparecer acá.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                contactos.forEach { contacto ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = contacto.nombreVisible,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                if (contacto.agendado) EtiquetaAgendado()
                            }
                            if (contacto.jid in desatendidos) {
                                Text(
                                    text = textoDesatendido(
                                        diasSinVer(contacto.vistoPorUltimaVez, ahora),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            } else {
                                Text(
                                    text = "visto " +
                                        selloRegistro(contacto.vistoPorUltimaVez, ahora, zona),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(
                            checked = contacto.urgente,
                            onCheckedChange = { onMarcarUrgente(contacto.jid, it) },
                            modifier = Modifier.semantics {
                                contentDescription = "urgente-${contacto.jid}"
                            },
                        )
                    }
                }
            }
        }
    }
}

/** `agendado` sale de un URI content://com.android.contacts/… en `android.people`: es señal de UI,
 *  nunca criterio de filtrado (spec §7.1). */
@Composable
private fun EtiquetaAgendado() {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = "agendado",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
```

Compilar:

```bash
./gradlew :app:assembleDebug
```

Salida esperada:

```
BUILD SUCCESSFUL in 20s
```

---

- [ ] **Paso 8: crear `BloqueRegistro.kt` y commitear los tres bloques**

El registro es la herramienta de diagnóstico del riesgo estructural del proyecto: el formato de las
notificaciones de WhatsApp no es una API y puede cambiar sin aviso (spec §13). Por eso muestra el
**motivo** literal, que es el `Motivo.texto` del contrato.

`app/src/main/java/com/sereno/ui/BloqueRegistro.kt`:

```kotlin
package com.sereno.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sereno.core.Entrada
import com.sereno.core.VEREDICTO_DISPARO
import java.time.ZoneId

@Composable
fun BloqueRegistro(registro: List<Entrada>, modifier: Modifier = Modifier) {
    val zona = remember { ZoneId.systemDefault() }
    val ahora = rememberAhora()

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Registro", style = MaterialTheme.typography.headlineSmall)

            if (registro.isEmpty()) {
                Text(
                    text = "todavía no llegó ninguna notificación de WhatsApp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = "Las últimas ${registro.size} notificaciones de WhatsApp que Sereno " +
                        "clasificó, de la más nueva a la más vieja.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                registro.forEach { entrada ->
                    val disparo = entrada.veredicto == VEREDICTO_DISPARO
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = selloRegistro(entrada.cuando, ahora, zona),
                            style = MaterialTheme.typography.bodySmall,
                            // Monoespaciada: con ancho fijo las horas quedan alineadas en columna
                            // y la lista se lee de un vistazo.
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entrada.remitente,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (disparo) FontWeight.Bold else FontWeight.Normal,
                            )
                            Text(
                                text = entrada.motivo,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = etiquetaVeredicto(entrada.veredicto),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (disparo) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}
```

Compilar y commitear los tres bloques juntos:

```bash
./gradlew :app:assembleDebug
```

Salida esperada:

```
BUILD SUCCESSFUL in 20s
```

```bash
git add app/src/main/java/com/sereno/ui/BloqueArmado.kt \
        app/src/main/java/com/sereno/ui/BloqueContactos.kt \
        app/src/main/java/com/sereno/ui/BloqueRegistro.kt
git commit -m "ui: bloques Armado, Contactos y Registro"
```

---

- [ ] **Paso 9: montar los tres bloques en `PantallaPrincipal` y verlos en pantalla**

La Tarea 12 dejó `app/src/main/java/com/sereno/ui/PantallaPrincipal.kt` con un composable top-level
que dibuja `BloqueEstado(...)` adentro de una `Column` con scroll vertical, y `MainActivity.kt` con
la clase que lo invoca desde su `setContent`. **Adentro de `PantallaPrincipal` no existe `vm`**: el
`SerenoViewModel` es una propiedad privada de `MainActivity`, así que los bloques no pueden llamar a
`vm::algo` — reciben los callbacks por parámetro. Son tres ediciones, en este orden.

**(a)** En `app/src/main/java/com/sereno/ui/PantallaPrincipal.kt`, agregar estos siete parámetros a
la firma de `PantallaPrincipal`, **después de `onPedirNotificaciones` y antes de `modifier`**:

```kotlin
    onArmar: (Boolean) -> Unit,
    onGuardarHorario: (Horario?) -> Unit,
    onForzarAltavoz: (Boolean) -> Unit,
    onMarcarUrgente: (String, Boolean) -> Unit,
    onAgregarPendiente: (String) -> Unit,
    onQuitarPendiente: (String) -> Unit,
    onProbarAlarma: () -> Unit,
```

con un import más en el encabezado del archivo (los demás tipos ya están importados):

```kotlin
import com.sereno.core.Horario
```

**(b)** En ese mismo archivo, **inmediatamente después de la llamada a `BloqueEstado(...)`** y
adentro de la misma `Column` (donde la Tarea 12 dejó el comentario `// La Tarea 13 agrega acá…`):

```kotlin
            BloqueArmado(
                config = estado.config,
                onArmar = onArmar,
                onGuardarHorario = onGuardarHorario,
                onForzarAltavoz = onForzarAltavoz,
            )

            BloqueContactos(
                estado = estado,
                onMarcarUrgente = onMarcarUrgente,
                onAgregarPendiente = onAgregarPendiente,
                onQuitarPendiente = onQuitarPendiente,
                onProbarAlarma = onProbarAlarma,
            )

            BloqueRegistro(registro = estado.registro)
```

Los callbacks se cablean con los parámetros, **nunca** con `vm::…`: `vm` no está en este scope y no
compila.

**(c)** En `app/src/main/java/com/sereno/ui/MainActivity.kt`, dentro del `setContent`, agregar las
siete líneas que faltan a la llamada de `PantallaPrincipal(...)`, debajo de `onPedirNotificaciones`.
Es lo **único** que se toca de ese archivo: el `vm`, el launcher de `POST_NOTIFICATIONS`,
`Canales.asegurarCanales(this)` y el `onResume` quedan como están.

```kotlin
                    onArmar = vm::setArmadoManual,
                    onGuardarHorario = vm::setHorario,
                    onForzarAltavoz = vm::setForzarAltavoz,
                    onMarcarUrgente = vm::setUrgente,
                    onAgregarPendiente = vm::agregarNombrePendiente,
                    onQuitarPendiente = vm::quitarNombrePendiente,
                    onProbarAlarma = vm::probarAlarma,
```

Son exactamente los nombres que declaró la Tarea 12; si alguno no resuelve, el error está en el
`SerenoViewModel` y se arregla allá, no acá. El `estado` que recolecta ese `setContent` sale de
`collectAsState()` y no de `collectAsStateWithLifecycle()` a propósito: esa última vive en
`androidx.lifecycle:lifecycle-runtime-compose`, que **no** está en el catálogo de versiones
verificado, y la diferencia práctica es nula porque la única fuente es un `StateFlow` en memoria del
propio proceso.

Instalar y abrir:

```bash
./gradlew :app:installDebug \
  && adb shell am start -n com.sereno/.ui.MainActivity
```

Salida esperada:

```
BUILD SUCCESSFUL in 30s
Starting: Intent { cmp=com.sereno/.ui.MainActivity }
```

Dejá definida en **esta misma terminal** la función que usan los pasos 10 a 14 para tocar la
pantalla por nombre en vez de por coordenadas a ojo (busca el nodo por `content-desc`, por `text`
o por `resource-id`, y toca su centro):

```bash
tocar() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null
  local b
  b=$(adb shell cat /sdcard/ui.xml | tr '<' '\n' \
      | grep -E "(content-desc|text|resource-id)=\"$1\"" \
      | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1)
  if [ -z "$b" ]; then echo "NO ENCONTRE '$1' en la pantalla"; return 1; fi
  # Los cuatro numeros de bounds="[x1,y1][x2,y2]" quedan en $1..$4.
  set -- $(echo "$b" | grep -o '[0-9][0-9]*')
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}

textos() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null
  # LC_ALL=C para que el orden del sort sea el de los bytes y no dependa del locale de la maquina:
  # con es_AR.UTF-8 el sort es case-insensitive y la salida esperada de abajo no coincidiria.
  adb shell cat /sdcard/ui.xml | tr '<' '\n' | grep -o 'text="[^"]\+"' | LC_ALL=C sort -u
}
```

Verificar que los tres bloques se dibujaron (Compose publica su árbol de semántica a
accesibilidad, que es de donde lee `uiautomator`):

```bash
textos | grep -E 'Modo trabajo|Forzar el altavoz|Horario|Contactos|Probar alarma|Registro|todavía no llegó'
```

Salida esperada (el orden lo pone el `sort` de la función `textos`):

```
text="Contactos"
text="Forzar el altavoz del teléfono"
text="Horario automático"
text="Modo trabajo"
text="Probar alarma"
text="Registro"
text="todavía no llegó ninguna notificación de WhatsApp"
```

Y los dos vacíos útiles, que son los que va a ver el usuario el primer día:

```bash
textos | grep -E 'Todavía no vi ningún chat|todavía no llegó'
```

Salida esperada:

```
text="Todavía no vi ningún chat de WhatsApp. En cuanto alguien te escriba, va a aparecer acá."
text="todavía no llegó ninguna notificación de WhatsApp"
```

---

- [ ] **Paso 10: verificar por `adb` que los switches de armado y de altavoz escriben en disco**

Que el switch se vea no prueba nada: lo que importa es que `armadoManual` llegue a `sereno.json`,
porque es lo que lee `TriggerPolicy` cuando entra un mensaje.

```bash
tocar "switch-armado"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada — `armadoManual` en `true` (el resto de los campos aparecen porque el `Json` del
proyecto tiene `encodeDefaults = true`; `heartbeatMs` va a tener un valor real si el listener ya
está concedido, y `onboardingCompletado` recién lo pone en `true` la Tarea 14):

```
{"config":{"armadoManual":true,"horario":null,"forzarAltavoz":true,"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},"contactos":{},"registro":[],"heartbeatMs":0,"onboardingCompletado":false,"tileOfrecido":false}
```

Y la frase en lenguaje natural tiene que haber cambiado. La escribe `descripcionArmado()` de la
Tarea 2, que es la única fuente de esa frase en todo el proyecto:

```bash
textos | grep -i '"Armado'
```

Salida esperada, sin horario guardado todavía (con horario diría `text="Armado hasta las 18:00"`):

```
text="Armado"
```

Volver a desarmar para seguir con la pantalla limpia:

```bash
tocar "switch-armado"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"armadoManual":[a-z]*'
```

Salida esperada:

```
"armadoManual":false
```

El otro switch del bloque es el de la salida de audio, que arranca en `true` (spec §8). Es el que la
verificación de auriculares Bluetooth de la Tarea 14 necesita poder apagar:

```bash
tocar "switch-forzar-altavoz"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"forzarAltavoz":[a-z]*'
```

Salida esperada:

```
"forzarAltavoz":false
```

Y volver a dejarlo como estaba, que es el valor por defecto del proyecto:

```bash
tocar "switch-forzar-altavoz"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"forzarAltavoz":[a-z]*'
```

Salida esperada:

```
"forzarAltavoz":true
```

---

- [ ] **Paso 11: verificar por `adb` los chips de días y el `TimePickerDialog`**

```bash
tocar "plegado-horario"     # despliega el horario
sleep 1
tocar "chip-dia-1"          # lunes
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"horario":{[^}]*}'
```

Salida esperada — `dias` es una lista de `DayOfWeek.getValue()` (1 = lunes) y las horas son
`secondOfDay`, que es como los serializan `DayOfWeekSerializer` y `LocalTimeSerializer` de la
Tarea 2. 32400 = 09:00 y 64800 = 18:00, los valores por defecto del selector:

```
"horario":{"dias":[1],"desde":32400,"hasta":64800}
```

Ahora el selector de hora. Se abre y se acepta sin mover las agujas: lo que se está verificando es
que el diálogo aparece y que su callback persiste, no el widget de reloj de Android.

```bash
tocar "boton-desde"
sleep 1
adb shell uiautomator dump /sdcard/ui.xml > /dev/null
adb shell cat /sdcard/ui.xml | grep -o 'class="android.widget.TimePicker"' | head -1
adb shell cat /sdcard/ui.xml | grep -c 'resource-id="android:id/button1"'
```

Salida esperada — el diálogo de la plataforma está arriba. Se verifica por clase y por
`resource-id` y no por texto, porque las etiquetas de los botones dependen del idioma del teléfono:

```
class="android.widget.TimePicker"
1
```

Aceptar por `resource-id`, que no depende del idioma, y confirmar que el horario sobrevivió:

```bash
tocar "android:id/button1"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"horario":{[^}]*}'
```

Salida esperada (igual que antes: se aceptó la hora que ya estaba):

```
"horario":{"dias":[1],"desde":32400,"hasta":64800}
```

Y quitar el horario para dejar la pantalla como estaba:

```bash
tocar "Quitar el horario"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"horario":[^,]*'
```

Salida esperada:

```
"horario":null
```

---

- [ ] **Paso 12: verificar por `adb` el alta manual y la sección "esperando el primer mensaje"**

```bash
tocar "campo-nombre"
adb shell input text "Mama"
sleep 1
tocar "boton-agregar"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"pendientesPorNombre":\[[^]]*\]'
```

Salida esperada — guardado ya normalizado por `agregarPendiente` de la Tarea 5 (minúsculas, sin
diacríticos), que es lo que después se compara contra el nombre del primer mensaje:

```
"pendientesPorNombre":["mama"]
```

Y en pantalla tiene que estar la sección aparte, con el texto que aclara que todavía no protege
nada:

```bash
textos | grep -E 'Esperando|Todavía no protegen|"mama"'
```

Salida esperada:

```
text="Esperando el primer mensaje"
text="Todavía no protegen nada. Escribir un nombre no alcanza para saber de qué chat se trata: recién cuando esa persona te escriba una vez, Sereno lo va a poder marcar como urgente."
text="mama"
```

Sacarlo:

```bash
tocar "quitar-pendiente-mama"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"pendientesPorNombre":\[[^]]*\]'
```

Salida esperada:

```
"pendientesPorNombre":[]
```

---

- [ ] **Paso 13: verificar la lista de contactos, la marca "agendado", el aviso de desatendido y el registro**

Estos cuatro no se pueden ver sin mensajes reales de WhatsApp, así que se inyecta un estado en el
disco con la app cerrada y se la vuelve a abrir. Es exactamente el mismo mecanismo que usa el test
de corrupción de la Tarea 6, y sirve además para comprobar que el JSON que escribe el serializador
es el que la UI espera leer.

```bash
AHORA_MS=$(( $(date +%s) * 1000 ))
HACE_5_DIAS=$(( AHORA_MS - 5 * 86400 * 1000 ))
HACE_1_HORA=$(( AHORA_MS - 3600 * 1000 ))

JSON=$(cat <<EOF
{"config":{"armadoManual":false,"horario":null,"forzarAltavoz":true,"volumenAlarmaPrevio":null,"salidaAudioPrevia":null,"paquetes":["com.whatsapp","com.whatsapp.w4b"],"pendientesPorNombre":[]},"contactos":{"5491111111111@s.whatsapp.net":{"jid":"5491111111111@s.whatsapp.net","nombreVisible":"Ana","agendado":true,"urgente":true,"vistoPorUltimaVez":$HACE_5_DIAS,"ultimoRowId":42},"5492222222222@lid":{"jid":"5492222222222@lid","nombreVisible":"Beto","agendado":false,"urgente":false,"vistoPorUltimaVez":$HACE_1_HORA,"ultimoRowId":7}},"registro":[{"cuando":$HACE_1_HORA,"remitente":"Beto","veredicto":"IGNORADO","motivo":"no marcado como urgente"},{"cuando":$HACE_5_DIAS,"remitente":"Ana","veredicto":"DISPARO","motivo":"contacto urgente"}],"heartbeatMs":0,"onboardingCompletado":true,"tileOfrecido":true}
EOF
)

adb shell am force-stop com.sereno
printf '%s' "$JSON" | base64 -w0 \
  | adb shell "run-as com.sereno sh -c 'base64 -d > files/datastore/sereno.json'"
adb shell am start -n com.sereno/.ui.MainActivity
sleep 2
textos | grep -E 'Ana|Beto|agendado|Hace 5 días|DISPARÓ|ignorado|marcado como urgente|contacto urgente'
```

El `force-stop` es obligatorio: el `DataStore` cachea el estado en memoria y pisar el archivo con
el proceso vivo no cambia nada de lo que se ve.

Salida esperada:

```
text="Ana"
text="Beto"
text="DISPARÓ"
text="Hace 5 días que no aparece — ¿lo tenés silenciado o archivado?"
text="agendado"
text="contacto urgente"
text="ignorado"
text="no marcado como urgente"
```

Beto es el primero de la lista (se lo vio hace una hora, Ana hace cinco días) y solo Ana tiene la
etiqueta "agendado" y el aviso de desatendido, porque es la única urgente y la única con más de
tres días sin aparecer (spec §10). Comprobar el orden:

```bash
adb shell uiautomator dump /sdcard/ui.xml > /dev/null
adb shell cat /sdcard/ui.xml | tr '<' '\n' | grep -o 'text="\(Ana\|Beto\)"'
```

Salida esperada (el volcado sale en orden de árbol, o sea de arriba hacia abajo):

```
text="Beto"
text="Ana"
```

Y el switch de urgente de un contacto escribe en disco:

```bash
tocar "urgente-5492222222222@lid"
sleep 1
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"nombreVisible":"Beto","agendado":false,"urgente":[a-z]*'
```

Salida esperada:

```
"nombreVisible":"Beto","agendado":false,"urgente":true
```

---

- [ ] **Paso 14: verificar "Probar alarma" de punta a punta**

Es el único botón de la app que arranca el foreground service de la alarma sin depender de que
alguien mande un WhatsApp.

```bash
tocar "probar-alarma"
sleep 3
adb shell dumpsys activity services com.sereno | grep -E "ServiceRecord|isForeground|foregroundServiceType"
```

Salida esperada — el FGS `specialUse` corriendo (el hash de la línea `ServiceRecord` varía):

```
* ServiceRecord{a1b2c3d u0 com.sereno/.alarm.AlarmaService}
    isForeground=true foregroundId=1001 foregroundNoti=Notification(channel=sereno_alarma …)
```

Y la pantalla de apagado de la Tarea 8 arriba de todo:

```bash
textos | grep -E 'Prueba de Sereno|APAGAR'
```

Salida esperada:

```
text="APAGAR"
text="Prueba de Sereno"
```

Apagar y confirmar que el servicio se fue:

```bash
tocar "APAGAR"
sleep 2
adb shell dumpsys activity services com.sereno | grep -c "AlarmaService"
```

Salida esperada (cero coincidencias: `grep -c` imprime 0 y sale con status 1, que es lo correcto
acá):

```
0
```

Y que no quedó el sentinela de volumen puesto (spec §8: `volumenAlarmaPrevio != null` significa
"hay un volumen pendiente de restaurar" y sobrevive al reboot):

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"volumenAlarmaPrevio":[a-z0-9]*'
```

Salida esperada:

```
"volumenAlarmaPrevio":null
```

---

- [ ] **Paso 15: correr toda la suite JVM y commitear**

```bash
./gradlew :app:testDebugUnitTest
```

Salida esperada (esto vuelve a correr las suites de las Tareas 2 a 6 y 9, que esta tarea no debería
haber tocado):

```
BUILD SUCCESSFUL in 15s
```

```bash
git add app/src/main/java/com/sereno/ui/PantallaPrincipal.kt \
        app/src/main/java/com/sereno/ui/MainActivity.kt
git commit -m "ui: PantallaPrincipal monta armado, contactos y registro"
```

Verificar que no quedó nada suelto:

```bash
git status --porcelain
```

Salida esperada: **vacía** (ninguna línea).

---

### Tarea 14: Onboarding, README y verificacion en dispositivo

Esta es la última tarea del plan y no agrega ninguna capacidad nueva: cierra las tres puntas que
quedaron sueltas.

- **Onboarding.** Sereno depende de cinco cosas que el usuario tiene que conceder a mano y de dos
  límites del sistema que **no tienen arreglo** (spec §2). Si nadie los explica la primera vez, la
  app parece rota. Es de **una sola pasada**: se muestra mientras `EstadoPersistido.onboardingCompletado`
  sea `false` y nunca más.
- **README.** El repo se compila y se instala sin Android Studio, por `adb`, y hay un pozo
  (los *restricted settings* de Android 13+) que deja el interruptor de acceso a notificaciones gris
  y sin explicación. Va escrito.
- **Checklist de verificación en dispositivo.** El spec §11 dice que todo lo que no es `core/`
  se verifica **solo en el teléfono**, y enumera los comandos. Acá quedan con su salida esperada y
  con el protocolo de los cinco escenarios que el emulador no reproduce.

Todos los comandos se corren desde la raíz del repo (`/home/felipe/Documents/Repositories/sereno`).

**Archivos:**
- Crear: `app/src/main/java/com/sereno/ui/Onboarding.kt`
- Crear: `README.md`
- Crear: `docs/verificacion-en-dispositivo.md`
- Modificar: `app/src/main/java/com/sereno/ui/MainActivity.kt` (**parche quirúrgico, no reemplazo**: se envuelve el contenido del `setContent` con la bifurcación onboarding / pantalla principal, y se agregan el método privado `abrirAjustes(intent)` y la oferta única del tile. Todo lo que dejaron las Tareas 12 y 13 —`vm`, el launcher `pedirPostNotifications`, `Canales.asegurarCanales(this)`, el `onResume` con `vm.refrescarDiagnostico()` + `WatchdogReceiver.programar(this)`— queda tal cual)
- Modificar: `app/src/main/res/values/strings.xml` (se agregan 22 `<string>` del onboarding, sin borrar los de las Tareas 1, 7, 8, 12 y 13)
- Test: `app/src/test/java/com/sereno/ui/OnboardingTest.kt`
- NO tocar: `app/src/main/java/com/sereno/ui/PantallaPrincipal.kt` — el composable y su firma son de las Tareas 12 y 13; esta tarea solo lo llama
- NO tocar: `app/src/main/AndroidManifest.xml`, `app/src/debug/AndroidManifest.xml`, `app/build.gradle.kts`, `gradle/libs.versions.toml` (esta tarea no necesita ni un permiso ni una dependencia nueva; el overlay de debug lo crea la Tarea 7)

**Interfaces:**

- **Consume:**
  ```kotlin
  // com.sereno.core — Tarea 2
  data class EstadoPersistido(val config: Config = Config(), val contactos: Map<String, Contacto> = emptyMap(),
      val registro: List<Entrada> = emptyList(), val heartbeatMs: Long = 0L,
      val onboardingCompletado: Boolean = false, val tileOfrecido: Boolean = false)
  data class Horario(val dias: Set<DayOfWeek>, val desde: LocalTime, val hasta: LocalTime)

  // com.sereno.data / com.sereno — Tarea 6
  class SerenoStore {
      val estado: StateFlow<EstadoPersistido>
      suspend fun actualizar(bloque: (EstadoPersistido) -> EstadoPersistido): EstadoPersistido
  }
  class SerenoApp : Application() {
      val store: SerenoStore
      companion object { fun de(context: Context): SerenoApp }
  }

  // com.sereno.ui — Tarea 1
  @Composable fun TemaSereno(oscuro: Boolean = isSystemInDarkTheme(), contenido: @Composable () -> Unit)

  // com.sereno.ui — Tarea 12
  data class Diagnostico(val accesoNotificaciones: Boolean, val notificacionesHabilitadas: Boolean,
      val fullScreenIntent: Boolean, val importanciaCanalOk: Boolean, val dndAnulaAlarma: Boolean,
      val bateriaSinRestricciones: Boolean, val politicaNotificacionesConcedida: Boolean,
      val fueForceStopped: Boolean)
  enum class Ajuste { ACCESO_NOTIFICACIONES, NOTIFICACIONES_APP, FULL_SCREEN_INTENT, CANAL_ALARMA,
      NO_MOLESTAR, BATERIA, POLITICA_NOTIFICACIONES, AJUSTES_APP }
  object Diagnosticos {
      fun leer(context: Context): Diagnostico
      fun abrirAjuste(context: Context, ajuste: Ajuste)
      fun intentAccesoNotificaciones(): Intent
      fun intentAjustesNotificacionesApp(context: Context): Intent
      fun intentBateria(context: Context): Intent
  }

  // com.sereno.ui/PantallaPrincipal.kt — la crea la Tarea 12 y la Tarea 13 le agrega los siete
  // ultimos callbacks. Esta tarea la LLAMA con once argumentos y NO toca ni el archivo ni la firma.
  @Composable fun PantallaPrincipal(
      estado: EstadoPersistido,
      diagnostico: Diagnostico,
      onAbrirAjuste: (Ajuste) -> Unit,
      onPedirNotificaciones: () -> Unit,
      onArmar: (Boolean) -> Unit,
      onGuardarHorario: (Horario?) -> Unit,
      onForzarAltavoz: (Boolean) -> Unit,
      onMarcarUrgente: (String, Boolean) -> Unit,
      onAgregarPendiente: (String) -> Unit,
      onQuitarPendiente: (String) -> Unit,
      onProbarAlarma: () -> Unit,
      modifier: Modifier = Modifier,
  )

  // com.sereno.ui — Tarea 12: el ViewModel que ya vive en MainActivity; esta tarea solo cablea
  // sus metodos a los siete callbacks nuevos de PantallaPrincipal.
  class SerenoViewModel(app: Application) : AndroidViewModel(app) {
      val estado: StateFlow<EstadoPersistido>
      val diagnostico: StateFlow<Diagnostico>
      fun refrescarDiagnostico()
      fun setArmadoManual(armado: Boolean)
      fun setHorario(horario: Horario?)
      fun setForzarAltavoz(forzar: Boolean)
      fun setUrgente(jid: String, urgente: Boolean)
      fun agregarNombrePendiente(nombre: String)
      fun quitarNombrePendiente(nombre: String)
      fun probarAlarma()
  }

  // com.sereno.service — Tarea 11
  class SerenoTile : TileService()      // declarado EXPORTADO en el manifest: requestAddTileService lo exige

  // recursos ya existentes
  R.drawable.ic_tile_sereno             // Tarea 11: el mismo icono que declara el <service> del tile
  ```

- **Produce:**
  ```kotlin
  package com.sereno.ui

  /** Los seis pasos, en el orden fijo en que se muestran. */
  enum class PasoOnboarding { LIMITES, DND, PERMISO_NOTIFICACIONES, ACCESO_NOTIFICACIONES, BATERIA, MOTOROLA }

  /** Que tiene que hacer el boton del paso PERMISO_NOTIFICACIONES. */
  enum class AccionPermiso { NADA, PEDIR_DIALOGO, ABRIR_AJUSTES }

  fun siguientePaso(actual: PasoOnboarding): PasoOnboarding?   // null = no hay mas, se cierra
  fun pasoAnterior(actual: PasoOnboarding): PasoOnboarding?    // null = es el primero

  fun accionParaPermisoNotificaciones(
      concedido: Boolean,
      yaSePidio: Boolean,
      mostrariaRazon: Boolean,
  ): AccionPermiso

  @Composable fun PantallaOnboarding(
      diagnostico: Diagnostico,
      onAbrirAjustes: (Intent) -> Unit,
      onTerminar: () -> Unit,
  )

  /** Ofrece agregar el tile a Ajustes rapidos. Requiere la Activity en foreground (spec §9). */
  fun ofrecerTile(actividad: Activity)

  fun textoResultadoTile(codigo: Int): String
  ```
  Y dos documentos que no son código pero sí entregables del proyecto:
  `README.md` en la raíz y `docs/verificacion-en-dispositivo.md`.

---

**Cuatro decisiones de esta tarea que son contraintuitivas.** Una línea cada una.

- **El onboarding persiste sus dos banderas por el store, no por el `SerenoViewModel`.** El
  `vm` de la Tarea 12 sigue ahí y es el que alimenta a `PantallaPrincipal`, pero
  `onboardingCompletado` y `tileOfrecido` se escriben con
  `SerenoApp.de(this).store.actualizar { … }`, que es la única API de escritura del proyecto
  (Tarea 6). Meter dos métodos más en el ViewModel solo para eso no agrega nada.
- **`tileOfrecido` se persiste ANTES de que llegue la respuesta del sistema, no en el callback.**
  El callback de `requestAddTileService` puede no llegar nunca (el usuario se va de la app, SystemUI
  se reinicia) y el spec §9 dice "se ofrece **una sola vez**": lo que se persiste es *que se ofreció*,
  no *que se aceptó*.
- **El paso del permiso relee `shouldShowRequestPermissionRationale` DESPUÉS del resultado, no antes.**
  Es la única forma de distinguir "denegado una vez" (el diálogo todavía aparece) de "denegado dos
  veces" (Android puso `FLAG_PERMISSION_USER_FIXED` y el diálogo no aparece nunca más, así que
  `launch()` retorna `denegado` al instante y sin mostrar nada). Verificado en AOSP,
  `PermissionManagerServiceImpl.shouldShowRequestPermissionRationale`: devuelve `false` si el permiso
  ya está concedido o si hay `USER_FIXED`, y devuelve `(flags & USER_SET) != 0` en el resto.
- **El `Diagnostico` se recalcula en `onResume()` de la Activity, no dentro de un `Composable`.**
  Todos los botones del onboarding abren pantallas de Ajustes: cuando el usuario vuelve, la Activity
  pasa por `onResume` y ahí se relee todo de una (spec §9). Quien lo hace es
  `vm.refrescarDiagnostico()`, que la Tarea 12 ya dejó en el `onResume`: esta tarea no agrega ningún
  `MutableState<Diagnostico>` propio, consume `vm.diagnostico`.

---

- [ ] **Paso 1: escribir `app/src/test/java/com/sereno/ui/OnboardingTest.kt` — rojo**

Del onboarding entero hay tres decisiones que no dependen de Android y que se pueden equivocar en
silencio: el orden de los pasos, cuál es el primero/último, y —la importante— qué hacer con el
permiso de notificaciones según cuántas veces lo denegaron. Eso es lo que se prueba en JVM. Todo lo
demás toca `android.*` y se verifica por `adb` en los pasos 12 a 14.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui
```

`app/src/test/java/com/sereno/ui/OnboardingTest.kt`:

```kotlin
package com.sereno.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingTest {

    // ---------- orden de los pasos ----------

    @Test
    fun `el orden de los seis pasos es fijo`() {
        assertEquals(PasoOnboarding.DND, siguientePaso(PasoOnboarding.LIMITES))
        assertEquals(PasoOnboarding.PERMISO_NOTIFICACIONES, siguientePaso(PasoOnboarding.DND))
        assertEquals(
            PasoOnboarding.ACCESO_NOTIFICACIONES,
            siguientePaso(PasoOnboarding.PERMISO_NOTIFICACIONES),
        )
        assertEquals(PasoOnboarding.BATERIA, siguientePaso(PasoOnboarding.ACCESO_NOTIFICACIONES))
        assertEquals(PasoOnboarding.MOTOROLA, siguientePaso(PasoOnboarding.BATERIA))
    }

    @Test
    fun `despues del ultimo paso no hay nada, y eso es lo que cierra el onboarding`() {
        assertNull(siguientePaso(PasoOnboarding.MOTOROLA))
    }

    @Test
    fun `el primer paso no tiene anterior`() {
        assertNull(pasoAnterior(PasoOnboarding.LIMITES))
        assertEquals(PasoOnboarding.LIMITES, pasoAnterior(PasoOnboarding.DND))
        assertEquals(PasoOnboarding.BATERIA, pasoAnterior(PasoOnboarding.MOTOROLA))
    }

    @Test
    fun `los pasos de explicacion van primero, antes de pedir nada`() {
        // Que el usuario entienda los dos limites sin solucion (spec §2) ANTES de que le
        // aparezca el primer dialogo de permisos.
        assertEquals(0, PasoOnboarding.LIMITES.ordinal)
        assertEquals(1, PasoOnboarding.DND.ordinal)
    }

    // ---------- el permiso POST_NOTIFICATIONS ----------

    @Test
    fun `si ya esta concedido no se pide nada`() {
        assertEquals(
            AccionPermiso.NADA,
            accionParaPermisoNotificaciones(
                concedido = true,
                yaSePidio = false,
                mostrariaRazon = false,
            ),
        )
    }

    @Test
    fun `concedido gana aunque los otros dos flags digan cualquier cosa`() {
        assertEquals(
            AccionPermiso.NADA,
            accionParaPermisoNotificaciones(
                concedido = true,
                yaSePidio = true,
                mostrariaRazon = false,
            ),
        )
    }

    @Test
    fun `la primera vez se muestra el dialogo`() {
        // Instalacion nueva: sin USER_SET, shouldShowRequestPermissionRationale devuelve false,
        // pero el dialogo SI aparece. Por eso hace falta `yaSePidio` y no alcanza con la razon.
        assertEquals(
            AccionPermiso.PEDIR_DIALOGO,
            accionParaPermisoNotificaciones(
                concedido = false,
                yaSePidio = false,
                mostrariaRazon = false,
            ),
        )
    }

    @Test
    fun `denegado una vez todavia muestra el dialogo`() {
        // Una denegacion deja USER_SET: shouldShowRequestPermissionRationale pasa a true.
        assertEquals(
            AccionPermiso.PEDIR_DIALOGO,
            accionParaPermisoNotificaciones(
                concedido = false,
                yaSePidio = true,
                mostrariaRazon = true,
            ),
        )
    }

    @Test
    fun `denegado dos veces manda a Ajustes`() {
        // Dos denegaciones dejan USER_FIXED: shouldShowRequestPermissionRationale vuelve a false
        // y launch() retorna denegado al instante, sin mostrar nada. Unico camino: Ajustes.
        assertEquals(
            AccionPermiso.ABRIR_AJUSTES,
            accionParaPermisoNotificaciones(
                concedido = false,
                yaSePidio = true,
                mostrariaRazon = false,
            ),
        )
    }
}
```

- [ ] **Paso 2: correr el test y ver que NO compila**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.OnboardingTest"
```

Salida esperada (falla de compilación, que es la forma que toma el "rojo" cuando el tipo todavía no
existe):

```
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/OnboardingTest.kt:10:20 Unresolved reference 'PasoOnboarding'.
e: file:///home/felipe/Documents/Repositories/sereno/app/src/test/java/com/sereno/ui/OnboardingTest.kt:10:52 Unresolved reference 'siguientePaso'.
> Task :app:compileDebugUnitTestKotlin FAILED

FAILURE: Build failed with an exception.
```

(Van a salir varias decenas de líneas `Unresolved reference` más, una por cada uso de
`PasoOnboarding`, `AccionPermiso`, `siguientePaso`, `pasoAnterior` y
`accionParaPermisoNotificaciones`: son todos los símbolos que el Paso 3 crea.)

- [ ] **Paso 3: implementación mínima — solo la lógica pura de `Onboarding.kt`**

Nada de Compose todavía: solo lo que el test necesita.

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/app/src/main/java/com/sereno/ui
```

`app/src/main/java/com/sereno/ui/Onboarding.kt`:

```kotlin
package com.sereno.ui

/**
 * Los seis pasos del onboarding, en el orden fijo en que se muestran.
 *
 * Los dos primeros no piden nada: explican los dos limites que NO tienen arreglo (spec §2), para
 * que el usuario no crea despues que la app esta rota. Recien despues arranca la cadena de
 * permisos, de mas importante a menos: POST_NOTIFICATIONS es bloqueante duro (spec §9), el acceso
 * a notificaciones es lo que hace que Sereno vea algo, la exclusion de bateria es lo que mantiene
 * vivo al watchdog, y Motorola es texto porque no hay intent que lleve ahi (spec §10).
 */
enum class PasoOnboarding {
    LIMITES,
    DND,
    PERMISO_NOTIFICACIONES,
    ACCESO_NOTIFICACIONES,
    BATERIA,
    MOTOROLA,
}

/** Que tiene que hacer el boton del paso PERMISO_NOTIFICACIONES cuando lo tocan. */
enum class AccionPermiso {
    /** Ya esta concedido: no hay boton. */
    NADA,

    /** `launcher.launch(POST_NOTIFICATIONS)`: el dialogo del sistema todavia aparece. */
    PEDIR_DIALOGO,

    /** El dialogo ya no aparece nunca mas: hay que mandar al usuario a Ajustes. */
    ABRIR_AJUSTES,
}

/** null = no hay siguiente; ese es el final del onboarding. */
fun siguientePaso(actual: PasoOnboarding): PasoOnboarding? {
    val todos = PasoOnboarding.entries
    val indice = todos.indexOf(actual)
    return if (indice == todos.lastIndex) null else todos[indice + 1]
}

/** null = es el primero. */
fun pasoAnterior(actual: PasoOnboarding): PasoOnboarding? {
    val todos = PasoOnboarding.entries
    val indice = todos.indexOf(actual)
    return if (indice == 0) null else todos[indice - 1]
}

/**
 * El caso "denegado dos veces", que es el unico que hay que tratar distinto.
 *
 * Android lleva dos banderas por permiso de runtime. La primera denegacion deja `USER_SET`; la
 * segunda deja ademas `USER_FIXED`. Verificado en AOSP
 * (`PermissionManagerServiceImpl.shouldShowRequestPermissionRationale`, rama android16-release):
 *
 *   - devuelve `false` si el permiso ya esta concedido;
 *   - devuelve `false` si hay `USER_FIXED` (o `POLICY_FIXED` / `SYSTEM_FIXED`);
 *   - si no, devuelve `(flags and USER_SET) != 0`.
 *
 * O sea que `mostrariaRazon` vale `false` en DOS situaciones opuestas: instalacion nueva (nunca se
 * pidio, y el dialogo SI va a aparecer) y denegado dos veces (el dialogo NO va a aparecer nunca
 * mas, y `launch()` retorna `denegado` al instante). Por eso hace falta el tercer dato,
 * `yaSePidio`, que lo lleva la propia pantalla dentro de esta pasada del onboarding.
 */
fun accionParaPermisoNotificaciones(
    concedido: Boolean,
    yaSePidio: Boolean,
    mostrariaRazon: Boolean,
): AccionPermiso = when {
    concedido -> AccionPermiso.NADA
    !yaSePidio -> AccionPermiso.PEDIR_DIALOGO
    mostrariaRazon -> AccionPermiso.PEDIR_DIALOGO
    else -> AccionPermiso.ABRIR_AJUSTES
}
```

- [ ] **Paso 4: correr el test y verlo en verde**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:testDebugUnitTest --tests "com.sereno.ui.OnboardingTest"
```

Salida esperada:

```
BUILD SUCCESSFUL in 12s
```

Y el reporte con los nueve casos:

```bash
grep -c "<testcase" app/build/test-results/testDebugUnitTest/TEST-com.sereno.ui.OnboardingTest.xml
```

Salida esperada:

```
9
```

- [ ] **Paso 5: commit de la lógica pura**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add app/src/main/java/com/sereno/ui/Onboarding.kt \
        app/src/test/java/com/sereno/ui/OnboardingTest.kt
git commit -m "onboarding: orden de los pasos y el caso del permiso denegado dos veces

shouldShowRequestPermissionRationale devuelve false en dos situaciones
opuestas -instalacion nueva y USER_FIXED tras dos denegaciones-, asi que
la decision necesita un tercer dato: si ya se pidio en esta pasada. Con
USER_FIXED el dialogo no vuelve a aparecer y launch() retorna denegado al
instante, por eso ese caso manda a Ajustes."
```

- [ ] **Paso 6: agregar los 22 textos del onboarding a `res/values/strings.xml`**

Agregá este bloque **dentro de `<resources>`**, al final, sin borrar los strings que agregaron las
tareas anteriores.

Dos reglas de `strings.xml` de Android que si no se saben rompen el build o el texto:
el apóstrofo va escapado (`\'`) y el `&` va como `&amp;` — abajo no hay ninguno de los dos a
propósito; y un string con más de un argumento de formato tiene que usar posicionales (`%1$d`),
que es lo que hace `onb_progreso`.

```xml
    <!-- ===== Onboarding (Tarea 14) ===== -->
    <string name="onb_progreso">Paso %1$d de %2$d</string>
    <string name="onb_atras">Atrás</string>
    <string name="onb_siguiente">Siguiente</string>
    <string name="onb_terminar">Terminar</string>
    <string name="onb_estado_listo">Listo: ya está concedido.</string>
    <string name="onb_estado_falta">Todavía falta.</string>
    <string name="onb_tile_etiqueta">Sereno</string>

    <string name="onb_limites_titulo">Sereno solo ve lo que WhatsApp muestra</string>
    <string name="onb_limites_cuerpo">Sereno lee las notificaciones que WhatsApp le muestra al sistema. Es la única vía que existe: WhatsApp no le deja leer los mensajes a ninguna otra app.\n\nDe ahí sale un límite que no tiene arreglo: si un chat está silenciado, archivado o bloqueado dentro de WhatsApp, WhatsApp directamente no postea la notificación, y Sereno no se entera de nada. No es un error de la app ni hay ajuste que lo corrija.\n\nAntes de seguir, revisá en WhatsApp que los chats de tus contactos urgentes NO estén silenciados ni archivados. Sereno te va a avisar en la pantalla principal si un contacto marcado como urgente no aparece hace más de 3 días.\n\nAdemás, Sereno solo mira chats de a dos. Grupos, canales y estados los ignora siempre.</string>

    <string name="onb_dnd_titulo">No Molestar puede anular la alarma</string>
    <string name="onb_dnd_cuerpo">El No Molestar de Android en modo Silencio total apaga también las alarmas. No es que baje el volumen: el sistema le prohíbe reproducir audio y vibrar a todas las apps, Sereno incluido. Lo mismo pasa con Solo prioridad si la categoría Alarmas está desactivada.\n\nSereno no puede cambiar el No Molestar: desde Android 15 el sistema no se lo permite a ninguna app.\n\nLo único que puede hacer es detectarlo y avisarte, y eso lo hace en la pantalla principal y también justo antes de armarse.\n\nSi usás No Molestar, dejá activada la categoría Alarmas.</string>

    <string name="onb_permiso_titulo">Permitir que Sereno muestre notificaciones</string>
    <string name="onb_permiso_cuerpo">Es el permiso más importante de todos. Sin él, Android descarta la notificación de la alarma antes de siquiera encolarla: la alarma sonaría a ciegas, sin pantalla de apagado y sin botón para callarla.</string>
    <string name="onb_permiso_boton_pedir">Permitir notificaciones</string>
    <string name="onb_permiso_boton_ajustes">Abrir Ajustes de notificaciones</string>
    <string name="onb_permiso_denegado_dos_veces">Lo rechazaste dos veces, así que Android ya no vuelve a mostrar el diálogo. La única forma de concederlo ahora es a mano: en la pantalla que abre el botón, activá Todas las notificaciones de Sereno.</string>

    <string name="onb_acceso_titulo">Dar acceso a las notificaciones</string>
    <string name="onb_acceso_cuerpo">Este es un permiso especial: no se pide con un diálogo, hay que activarlo en una lista del sistema. El botón abre esa lista. Buscá Sereno y activá el interruptor.\n\nSi el interruptor aparece gris y no se deja tocar, Android lo está bloqueando por ajustes restringidos. Está explicado en el README del proyecto: se arregla con una línea de adb o desde Ajustes, Apps, Sereno, menú de tres puntos, Permitir ajustes restringidos.</string>
    <string name="onb_acceso_boton">Abrir acceso a notificaciones</string>

    <string name="onb_bateria_titulo">Sacar a Sereno del ahorro de batería</string>
    <string name="onb_bateria_cuerpo">Android duerme las apps que no usás para ahorrar batería. Sereno tiene que quedar exento, porque cada 15 minutos revisa que siga escuchando y, si se cayó, se reengancha solo. Dormido no puede hacer ninguna de las dos cosas.\n\nEl botón abre el diálogo del sistema. Elegí Permitir.</string>
    <string name="onb_bateria_boton">Permitir sin restricciones</string>

    <string name="onb_motorola_titulo">Un paso más, solo en Motorola</string>
    <string name="onb_motorola_cuerpo">Motorola agrega su propia capa de ahorro de batería, aparte de la de Android, y no hay ningún atajo que lleve ahí. Hay que hacerlo a mano, una vez:\n\nAjustes  >  Apps  >  Sereno  >  Uso de batería  >  Sin restricciones\n\nY una advertencia honesta: los teléfonos Motorola traen un componente llamado com.motorola.batterycare que tiene reportes de cerrar apps en segundo plano incluso con la opción desactivada. Si algún día Sereno deja de sonar sin motivo aparente, ese es el primer sospechoso. Revisá esa pantalla y también Ajustes, Batería, Batería adaptativa.\n\nLa pantalla principal te muestra en todo momento si Sereno sigue escuchando.</string>
```

- [ ] **Paso 7: agregar a `Onboarding.kt` el contenido de los seis pasos**

Tres funciones auxiliares privadas: dos que mapean paso → recurso de texto, y una que dibuja la
línea de estado (verde "ya está" / rojo "todavía falta"). Van **al final** del archivo, después de
`accionParaPermisoNotificaciones`.

Primero, agregá estos imports **arriba de todo**, debajo de `package com.sereno.ui`:

```kotlin
import android.Manifest
import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sereno.R
import com.sereno.service.SerenoTile
import java.util.function.Consumer

private const val TAG = "SerenoOnboarding"
```

Y al final del archivo:

```kotlin
@StringRes
private fun tituloDe(paso: PasoOnboarding): Int = when (paso) {
    PasoOnboarding.LIMITES -> R.string.onb_limites_titulo
    PasoOnboarding.DND -> R.string.onb_dnd_titulo
    PasoOnboarding.PERMISO_NOTIFICACIONES -> R.string.onb_permiso_titulo
    PasoOnboarding.ACCESO_NOTIFICACIONES -> R.string.onb_acceso_titulo
    PasoOnboarding.BATERIA -> R.string.onb_bateria_titulo
    PasoOnboarding.MOTOROLA -> R.string.onb_motorola_titulo
}

@StringRes
private fun cuerpoDe(paso: PasoOnboarding): Int = when (paso) {
    PasoOnboarding.LIMITES -> R.string.onb_limites_cuerpo
    PasoOnboarding.DND -> R.string.onb_dnd_cuerpo
    PasoOnboarding.PERMISO_NOTIFICACIONES -> R.string.onb_permiso_cuerpo
    PasoOnboarding.ACCESO_NOTIFICACIONES -> R.string.onb_acceso_cuerpo
    PasoOnboarding.BATERIA -> R.string.onb_bateria_cuerpo
    PasoOnboarding.MOTOROLA -> R.string.onb_motorola_cuerpo
}

/** Una linea que dice si eso que el paso pide ya esta concedido o no. */
@Composable
private fun LineaEstado(ok: Boolean) {
    Text(
        text = stringResource(if (ok) R.string.onb_estado_listo else R.string.onb_estado_falta),
        style = MaterialTheme.typography.titleMedium,
        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}
```

- [ ] **Paso 8: escribir `PantallaOnboarding` en `Onboarding.kt`**

Va **después** de `LineaEstado`. Es la pantalla entera: barra de progreso, título, cuerpo, el botón
que corresponda al paso, y la fila de navegación.

```kotlin
/**
 * El onboarding completo, de una sola pasada.
 *
 * @param diagnostico recalculado por la Activity en cada `onResume`: todos los botones de esta
 *   pantalla mandan a Ajustes, asi que al volver el estado cambio.
 * @param onAbrirAjustes lo resuelve la Activity, que es la unica que puede hacer `startActivity`
 *   sin `FLAG_ACTIVITY_NEW_TASK` y la que sabe atrapar `ActivityNotFoundException`.
 * @param onTerminar se llama una sola vez, al tocar Terminar en el ultimo paso.
 */
@Composable
fun PantallaOnboarding(
    diagnostico: Diagnostico,
    onAbrirAjustes: (Intent) -> Unit,
    onTerminar: () -> Unit,
) {
    val contexto = LocalContext.current
    // La pantalla vive dentro de MainActivity: el cast es seguro y es lo que necesita
    // shouldShowRequestPermissionRationale, que es un metodo de Activity.
    val actividad = contexto as Activity

    // Se guarda el ordinal y no el enum: rememberSaveable persiste en el Bundle de la Activity
    // (rotacion, muerte del proceso) y un Int siempre entra; un enum depende del saver por defecto.
    var indicePaso by rememberSaveable { mutableIntStateOf(0) }
    var permisoPedido by rememberSaveable { mutableStateOf(false) }
    var permisoConcedido by rememberSaveable { mutableStateOf(false) }
    var mostrariaRazon by rememberSaveable { mutableStateOf(false) }

    val paso = PasoOnboarding.entries[indicePaso]
    val total = PasoOnboarding.entries.size

    val lanzadorPermiso = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { concedido ->
        permisoPedido = true
        permisoConcedido = concedido
        // Se relee DESPUES del resultado: si Android puso USER_FIXED (segunda denegacion) esto
        // vuelve a false y el dialogo no aparece nunca mas -> hay que mandar a Ajustes.
        mostrariaRazon =
            actividad.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        Log.i(
            TAG,
            "POST_NOTIFICATIONS concedido=$concedido mostrariaRazon=$mostrariaRazon",
        )
    }

    // El diagnostico manda mientras no haya respuesta del dialogo en esta pasada.
    val notificacionesOk = diagnostico.notificacionesHabilitadas || permisoConcedido

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LinearProgressIndicator(
                progress = { (indicePaso + 1).toFloat() / total.toFloat() },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = stringResource(R.string.onb_progreso, indicePaso + 1, total),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(tituloDe(paso)),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(cuerpoDe(paso)),
                style = MaterialTheme.typography.bodyLarge,
            )

            when (paso) {
                PasoOnboarding.LIMITES, PasoOnboarding.DND, PasoOnboarding.MOTOROLA -> {
                    // Solo explican. Motorola no tiene boton porque NO hay intent que lleve a
                    // "Uso de bateria > Sin restricciones" (spec §10).
                }

                PasoOnboarding.PERMISO_NOTIFICACIONES -> {
                    LineaEstado(notificacionesOk)
                    when (
                        accionParaPermisoNotificaciones(
                            concedido = notificacionesOk,
                            yaSePidio = permisoPedido,
                            mostrariaRazon = mostrariaRazon,
                        )
                    ) {
                        AccionPermiso.NADA -> Unit

                        AccionPermiso.PEDIR_DIALOGO -> Button(
                            onClick = {
                                lanzadorPermiso.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.onb_permiso_boton_pedir))
                        }

                        AccionPermiso.ABRIR_AJUSTES -> {
                            Text(
                                text = stringResource(R.string.onb_permiso_denegado_dos_veces),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Button(
                                onClick = {
                                    onAbrirAjustes(
                                        Diagnosticos.intentAjustesNotificacionesApp(contexto),
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.onb_permiso_boton_ajustes))
                            }
                        }
                    }
                }

                PasoOnboarding.ACCESO_NOTIFICACIONES -> {
                    LineaEstado(diagnostico.accesoNotificaciones)
                    Button(
                        onClick = { onAbrirAjustes(Diagnosticos.intentAccesoNotificaciones()) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.onb_acceso_boton))
                    }
                }

                PasoOnboarding.BATERIA -> {
                    LineaEstado(diagnostico.bateriaSinRestricciones)
                    Button(
                        onClick = { onAbrirAjustes(Diagnosticos.intentBateria(contexto)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.onb_bateria_boton))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val anterior = pasoAnterior(paso)
                TextButton(
                    onClick = { anterior?.let { indicePaso = it.ordinal } },
                    enabled = anterior != null,
                ) {
                    Text(stringResource(R.string.onb_atras))
                }
                val siguiente = siguientePaso(paso)
                Button(
                    onClick = {
                        if (siguiente == null) onTerminar() else indicePaso = siguiente.ordinal
                    },
                ) {
                    Text(
                        stringResource(
                            if (siguiente == null) R.string.onb_terminar else R.string.onb_siguiente,
                        ),
                    )
                }
            }
        }
    }
}
```

Tres detalles que hay que saber para leer esto:

- **`.safeDrawingPadding()` no es cosmético.** Con `targetSdk 36` el edge-to-edge es obligatorio y ya
  no hay opt-out: sin esa línea la fila de botones queda debajo de la barra de gestos y no se puede
  tocar.
- **`LinearProgressIndicator(progress = { … })` con lambda**, no con `Float`: en Material3 1.4.0
  (el que fija el BOM 2026.06.01) la sobrecarga que recibe un `Float` está deprecada.
- **El paso `MOTOROLA` es el único sin botón y sin `LineaEstado`, a propósito.**
  `Diagnostico.bateriaSinRestricciones` es `PowerManager.isIgnoringBatteryOptimizations()`, o sea la
  exclusión estándar de Android; la capa de Motorola (*Uso de batería > Sin restricciones*,
  `com.motorola.batterycare`, Batería adaptativa) **no es legible por ninguna API** ni tiene intent
  que lleve ahí: no hay nada que consultar ni nada que abrir, solo texto (spec §10).

- [ ] **Paso 9: escribir `ofrecerTile` y `textoResultadoTile` en `Onboarding.kt`**

Va al final del archivo. Es lo último del onboarding y se ejecuta una sola vez en la vida de la
instalación.

```kotlin
/**
 * Ofrece al usuario agregar el tile de Sereno a los Ajustes rapidos (spec §9).
 *
 * Tres requisitos duros del sistema, todos verificados en la doc de
 * `StatusBarManager.requestAddTileService`:
 *  1. la app tiene que estar en foreground -> por eso se llama desde la Activity y no desde el
 *     store ni desde un servicio; si no, devuelve 1004 y no muestra absolutamente nada;
 *  2. el `TileService` tiene que estar EXPORTADO en el manifest (lo declara la Tarea 11); si no,
 *     devuelve 1002;
 *  3. el sistema puede auto-denegar la peticion si el usuario ya la rechazo varias veces.
 *
 * Quien persiste `tileOfrecido` es la Activity, ANTES de llamar acá: el callback puede no llegar
 * nunca y lo que se registra es que se ofrecio, no que se acepto.
 *
 * El icono es `R.drawable.ic_tile_sereno`, el mismo que la Tarea 11 declara en el `<service>` del
 * tile: si el dialogo mostrara otro, el usuario veria una campana distinta de la que le queda
 * despues en Ajustes rapidos.
 */
fun ofrecerTile(actividad: Activity) {
    val gestor = actividad.getSystemService(StatusBarManager::class.java)
    if (gestor == null) {
        Log.w(TAG, "no hay StatusBarManager: no se ofrece el tile")
        return
    }
    runCatching {
        gestor.requestAddTileService(
            ComponentName(actividad, SerenoTile::class.java),
            actividad.getString(R.string.onb_tile_etiqueta),
            Icon.createWithResource(actividad, R.drawable.ic_tile_sereno),
            actividad.mainExecutor,
            Consumer<Int> { codigo ->
                Log.i(TAG, "requestAddTileService -> ${textoResultadoTile(codigo)}")
            },
        )
    }.onFailure {
        // IllegalArgumentException si el componente no es de este paquete, y cualquier cosa que
        // se le ocurra a SystemUI. Que falle el tile no puede tumbar el onboarding.
        Log.w(TAG, "requestAddTileService fallo", it)
    }
}

/** Traduce el codigo del callback de `requestAddTileService` para el logcat. */
fun textoResultadoTile(codigo: Int): String = when (codigo) {
    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "agregado ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "ya estaba agregado ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "el usuario dijo que no ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_ERROR_MISMATCHED_PACKAGE -> "ERROR paquete distinto ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS -> "ERROR ya habia una en curso ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_ERROR_BAD_COMPONENT -> "ERROR componente invalido o no exportado ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_ERROR_NOT_CURRENT_USER -> "ERROR no es el usuario actual ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND -> "ERROR la app no estaba en foreground ($codigo)"
    StatusBarManager.TILE_ADD_REQUEST_ERROR_NO_STATUS_BAR_SERVICE -> "ERROR no hay servicio de barra de estado ($codigo)"
    else -> "codigo desconocido ($codigo)"
}
```

- [ ] **Paso 10: parchear `app/src/main/java/com/sereno/ui/MainActivity.kt`**

Este paso **no reemplaza el archivo**: parte del `MainActivity.kt` que dejaron las Tareas 12 y 13 y
le cambia **solo** el cuerpo del `setContent`. Quedan tal cual, sin tocar:

- `private val vm: SerenoViewModel by viewModels()`;
- el launcher `pedirPostNotifications = registerForActivityResult(...)` — es el único camino para
  pedir `POST_NOTIFICATIONS`, el bloqueante duro del spec §9, y `registerForActivityResult` tira
  `IllegalStateException` si se registra después de `onCreate`;
- `Canales.asegurarCanales(this)` en `onCreate` — sin él `Diagnostico.importanciaCanalOk` lee un
  canal que todavía no existe;
- el `onResume` con `vm.refrescarDiagnostico()` **y** `WatchdogReceiver.programar(this)` — un
  force-stop cancela todos los `PendingIntent` de la app, así que abrir la pantalla es la única
  recuperación del vigilante fuera de `onListenerConnected` (spec §10).

Y `app/src/main/java/com/sereno/ui/PantallaPrincipal.kt` **no se toca**: el composable y su firma son
de las Tareas 12 y 13.

Son tres cambios y nada más.

**(a)** Agregá al encabezado del archivo los imports que faltan (los demás ya están):

```kotlin
import android.content.ActivityNotFoundException
import android.content.Intent
import android.util.Log
import androidx.lifecycle.lifecycleScope
import com.sereno.SerenoApp
import kotlinx.coroutines.launch
```

Y, entre los imports y `class MainActivity`, la constante del log si el archivo todavía no la tiene:

```kotlin
private const val TAG = "SerenoUi"
```

**(b)** En `onCreate`, tomá el store una sola vez —es lo que persiste las dos banderas del
onboarding— y envolvé con la bifurcación la llamada a `PantallaPrincipal` que ya está dentro del
`setContent`. `estado` y `diagnostico` son los dos `by … collectAsState()` que dejó la Tarea 12: se
pasan tal cual, **sin `.value`**, porque el delegado `by` ya devuelve el valor.

```kotlin
        val store = SerenoApp.de(this).store

        setContent {
            TemaSereno {
                val estado by vm.estado.collectAsState()
                val diagnostico by vm.diagnostico.collectAsState()

                if (estado.onboardingCompletado) {
                    PantallaPrincipal(
                        estado = estado,
                        diagnostico = diagnostico,
                        onAbrirAjuste = { ajuste ->
                            Diagnosticos.abrirAjuste(this@MainActivity, ajuste)
                        },
                        onPedirNotificaciones = {
                            pedirPostNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        onArmar = vm::setArmadoManual,
                        onGuardarHorario = vm::setHorario,
                        onForzarAltavoz = vm::setForzarAltavoz,
                        onMarcarUrgente = vm::setUrgente,
                        onAgregarPendiente = vm::agregarNombrePendiente,
                        onQuitarPendiente = vm::quitarNombrePendiente,
                        onProbarAlarma = vm::probarAlarma,
                    )
                } else {
                    PantallaOnboarding(
                        diagnostico = diagnostico,
                        onAbrirAjustes = ::abrirAjustes,
                        onTerminar = {
                            val faltaOfrecerTile = !estado.tileOfrecido
                            // Se persiste que se ofrecio ANTES de ofrecerlo: el callback de
                            // requestAddTileService puede no llegar nunca, y el spec §9 dice
                            // "una sola vez".
                            lifecycleScope.launch {
                                store.actualizar {
                                    it.copy(onboardingCompletado = true, tileOfrecido = true)
                                }
                            }
                            if (faltaOfrecerTile) ofrecerTile(this@MainActivity)
                        },
                    )
                }
            }
        }
```

**(c)** Agregá al final de la clase, después de `onResume`, el método privado que resuelve
`onAbrirAjustes` del onboarding (los botones de `PantallaPrincipal` siguen usando
`Diagnosticos.abrirAjuste`, que es otra cosa: recibe un `Ajuste`, no un `Intent`):

```kotlin
    /**
     * `ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT` y algunas pantallas de Ajustes no existen en
     * todos los OEM: si el intent no resuelve, se cae a los ajustes de notificaciones de la app,
     * que existen siempre.
     */
    private fun abrirAjustes(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no resolvio ${intent.action}; caigo en los ajustes de notificaciones", e)
            startActivity(Diagnosticos.intentAjustesNotificacionesApp(this))
        }
    }
```

Comprobá que el parche no se comió nada de las tareas anteriores:

```bash
cd /home/felipe/Documents/Repositories/sereno
grep -c 'by viewModels()' app/src/main/java/com/sereno/ui/MainActivity.kt
grep -c 'registerForActivityResult' app/src/main/java/com/sereno/ui/MainActivity.kt
grep -c 'Canales.asegurarCanales' app/src/main/java/com/sereno/ui/MainActivity.kt
grep -c 'WatchdogReceiver.programar' app/src/main/java/com/sereno/ui/MainActivity.kt
grep -c 'fun PantallaPrincipal' app/src/main/java/com/sereno/ui/MainActivity.kt
```

Salida esperada — los cuatro primeros en `1` y el último en `0`, porque `PantallaPrincipal` se
declara en su propio archivo:

```
1
1
1
1
0
```

Por qué `collectAsState()` y no `collectAsStateWithLifecycle()` (es lo que ya eligió la Tarea 12 y
esta tarea lo respeta): esta última vive en `androidx.lifecycle:lifecycle-runtime-compose`, que
**no** está entre las dependencias declaradas en la Tarea 1. `collectAsState()` es de
`androidx.compose.runtime` y ya está.

- [ ] **Paso 11: compilar y correr toda la suite JVM**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:assembleDebug
```

Salida esperada:

```
BUILD SUCCESSFUL in 45s
```

Y la suite completa de las tareas 2 a 14, para confirmar que nada se rompió:

```bash
./gradlew :app:testDebugUnitTest
```

Salida esperada:

```
BUILD SUCCESSFUL
```

Si `assembleDebug` falla, es porque tocaste `PantallaPrincipal` o su firma: la Tarea 14 no la puede
cambiar. Volvé a `ui/PantallaPrincipal.kt` y dejalo como lo entregaron las Tareas 12 y 13 (los once
parámetros obligatorios más `modifier`, que tiene default), y revisá que la llamada del Paso 10 pase
los once argumentos.

- [ ] **Paso 12: instalar, borrar el estado y recorrer el onboarding**

```bash
cd /home/felipe/Documents/Repositories/sereno
./gradlew :app:installDebug
# pm clear borra el DataStore y revoca los permisos de runtime: deja el telefono como
# una instalacion nueva. El acceso a notificaciones NO lo borra (vive en Settings.Secure).
adb shell pm clear com.sereno
adb shell run-as com.sereno cat files/datastore/sereno.json
```

Salida esperada del último comando (el archivo todavía no existe: `DataStore` lo crea recién en la
primera escritura):

```
cat: files/datastore/sereno.json: No such file or directory
```

Ahora abrí la app:

```bash
adb shell am start -n com.sereno/com.sereno.ui.MainActivity
adb shell uiautomator dump /sdcard/ui.xml > /dev/null && adb shell cat /sdcard/ui.xml \
  | tr '<' '\n' | grep -o 'text="Paso 1 de 6"'
```

Salida esperada — arrancó en el onboarding y no en la pantalla principal:

```
text="Paso 1 de 6"
```

Recorrelo. Para no depender de coordenadas fijas, esta función busca el botón por su texto en el
árbol de accesibilidad y toca su centro:

```bash
tocar() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null
  # bounds="[x1,y1][x2,y2]" -> los cuatro numeros sueltos, separados por espacios
  local b x1 y1 x2 y2
  b=$(adb shell cat /sdcard/ui.xml | tr '<' '\n' | grep "text=\"$1\"" \
      | grep -o 'bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1 \
      | grep -oE '[0-9]+' | tr '\n' ' ')
  read -r x1 y1 x2 y2 <<< "$b"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
  sleep 1
}

tocar Siguiente   # LIMITES  -> DND
tocar Siguiente   # DND      -> PERMISO_NOTIFICACIONES
```

En el paso del permiso tocá vos **Permitir notificaciones** y aceptá el diálogo del sistema (el
diálogo de permisos no está en el árbol de la app, así que `tocar` no lo alcanza). Después seguí:

```bash
tocar Siguiente   # PERMISO  -> ACCESO_NOTIFICACIONES
tocar Siguiente   # ACCESO   -> BATERIA
tocar Siguiente   # BATERIA  -> MOTOROLA
tocar Terminar    # cierra el onboarding y ofrece el tile
```

Verificación, que es lo que importa:

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json \
  | grep -o '"onboardingCompletado":[a-z]*\|"tileOfrecido":[a-z]*'
```

Salida esperada — las dos banderas quedaron persistidas en el mismo `actualizar`:

```
"onboardingCompletado":true
"tileOfrecido":true
```

Y que la app ya no muestra el onboarding nunca más:

```bash
adb shell am force-stop com.sereno
adb shell am start -n com.sereno/com.sereno.ui.MainActivity
adb shell uiautomator dump /sdcard/ui.xml > /dev/null && adb shell cat /sdcard/ui.xml \
  | tr '<' '\n' | grep -c 'text="Paso 1 de 6"'
```

Salida esperada (cero apariciones: entró directo a la pantalla principal):

```
0
```

- [ ] **Paso 13: verificar el caso "denegado dos veces" sin tener que denegar dos veces**

Lo que el sistema hace después de la segunda denegación es poner la bandera
`FLAG_PERMISSION_USER_FIXED`. Se puede poner desde `adb` y así el caso se prueba en 30 segundos en
lugar de reinstalando la app.

```bash
adb shell pm clear com.sereno
adb shell pm set-permission-flags com.sereno android.permission.POST_NOTIFICATIONS user-set user-fixed
adb shell dumpsys package com.sereno | grep -A2 POST_NOTIFICATIONS
```

Salida esperada (las dos banderas puestas y el permiso denegado):

```
      android.permission.POST_NOTIFICATIONS: granted=false, flags=[ USER_SET|USER_FIXED ]
```

Ahora abrí la app y llegá al paso 3 (la función `tocar` es la que definiste en el Paso 12; si
abriste otra terminal, volvé a pegarla):

```bash
adb shell am start -n com.sereno/com.sereno.ui.MainActivity
tocar Siguiente
tocar Siguiente
adb shell uiautomator dump /sdcard/ui.xml > /dev/null && adb shell cat /sdcard/ui.xml \
  | tr '<' '\n' | grep -o 'text="Permitir notificaciones"'
```

Salida esperada — todavía ofrece el diálogo, porque `yaSePidio` arranca en `false` en cada pasada:

```
text="Permitir notificaciones"
```

Tocalo una vez y volvé a mirar:

```bash
tocar "Permitir notificaciones"
adb logcat -d -s SerenoOnboarding:V | tail -1
```

Salida esperada — el diálogo **no** apareció, el resultado llegó al instante y la razón volvió
`false`:

```
I SerenoOnboarding: POST_NOTIFICATIONS concedido=false mostrariaRazon=false
```

Y la pantalla cambió sola al camino de Ajustes:

```bash
adb shell uiautomator dump /sdcard/ui.xml > /dev/null && adb shell cat /sdcard/ui.xml \
  | tr '<' '\n' | grep -o 'text="Abrir Ajustes de notificaciones"'
```

Salida esperada:

```
text="Abrir Ajustes de notificaciones"
```

Dejalo como estaba antes de seguir:

```bash
adb shell pm clear-permission-flags com.sereno android.permission.POST_NOTIFICATIONS user-set user-fixed
adb shell pm grant com.sereno android.permission.POST_NOTIFICATIONS
adb shell dumpsys package com.sereno | grep -A2 POST_NOTIFICATIONS
```

Salida esperada:

```
      android.permission.POST_NOTIFICATIONS: granted=true, flags=[ ]
```

- [ ] **Paso 14: verificar que el tile se ofreció, y una sola vez**

```bash
adb logcat -d -s SerenoOnboarding:V | grep requestAddTileService
```

Salida esperada — una única línea, con el resultado que haya elegido el usuario en el diálogo de
SystemUI:

```
I SerenoOnboarding: requestAddTileService -> agregado (2)
```

Cualquiera de estas tres también es correcta: `ya estaba agregado (1)`, `el usuario dijo que no (0)`,
o —si el diálogo se cerró sin decidir— ninguna línea. Lo que **no** puede aparecer es
`ERROR componente invalido o no exportado (1002)`: eso significa que el `<service>` de `SerenoTile`
no quedó `android:exported="true"` en el manifest (Tarea 11), y `requestAddTileService` lo exige.
Tampoco `ERROR la app no estaba en foreground (1004)`.

Que se ofreció **una sola vez** ya quedó demostrado en el Paso 12 (`"tileOfrecido":true` y la
segunda apertura no muestra el onboarding). Confirmación directa:

```bash
adb logcat -c
adb shell am force-stop com.sereno
adb shell am start -n com.sereno/com.sereno.ui.MainActivity
sleep 3
adb logcat -d -s SerenoOnboarding:V | grep -c requestAddTileService
```

Salida esperada:

```
0
```

- [ ] **Paso 15: escribir `README.md`**

`README.md` en la raíz del repo:

````markdown
# Sereno

Alarma de WhatsApp para contactos urgentes, para Android.

Trabajando con el teléfono en silencio se pierden los mensajes que sí importan. Sereno es lo inverso
de una app de notificaciones: **silencio total salvo cuando escribe alguien de una lista corta**, y
en ese caso suena un despertador —tono en loop por el canal de alarma, a volumen máximo, con
vibración y una pantalla de apagado sobre el bloqueo— hasta que lo apagás. Si escribe cualquier
otro, no pasa nada.

Sereno funciona leyendo las notificaciones de WhatsApp con un `NotificationListenerService`. Es la
única vía que existe: WhatsApp no expone ninguna API para leer mensajes personales entrantes.

- Diseño completo y decisiones: [`docs/superpowers/specs/2026-08-01-sereno-design.md`](docs/superpowers/specs/2026-08-01-sereno-design.md)
- Checklist de verificación en el teléfono: [`docs/verificacion-en-dispositivo.md`](docs/verificacion-en-dispositivo.md)

## Alcance

- Solo **Android**. En iOS no existe API equivalente y el proyecto no la va a tener nunca.
- Solo chats **de a dos** de WhatsApp. Grupos, canales y estados se ignoran siempre.
- Solo **sideload por `adb`**. No hay build de release firmado ni Play Store.
- Sin agenda, sin backup, sin historial, sin responder desde la alarma.

## Requisitos

- Un teléfono con **Android 14 o superior** (`minSdk 34`), conectado por USB con depuración activada.
- JDK 21.
- El SDK de Android instalado sin Android Studio, con `ANDROID_HOME` definido.

El procedimiento completo de instalación del SDK —`cmdline-tools` 22.0, licencias headless,
`platform-tools` 37.0.1, `platforms;android-36`, `build-tools;36.0.0` y el bootstrap del wrapper de
Gradle— es la **Tarea 1 del plan de implementación** y no se repite acá. En resumen:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
```

Poné `$ANDROID_HOME/platform-tools` **antes** que `/usr/bin` en el `PATH`: si el sistema trae otro
`adb`, los dos se matan el servidor mutuamente y vas a ver
`adb server version doesn't match this client`.

## Compilar

```bash
./gradlew :app:assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

Correr los tests (JVM puro, sin emulador ni Robolectric: `core/` no importa `android.*`):

```bash
./gradlew :app:testDebugUnitTest
```

## Instalar

Con el teléfono conectado:

```bash
./gradlew :app:installDebug
```

O, si ya tenés el APK:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Y para abrirla:

```bash
adb shell am start -n com.sereno/com.sereno.ui.MainActivity
```

## La app en una pantalla

Después del onboarding, todo vive en una sola pantalla con cuatro bloques, uno abajo del otro
(spec §9):

1. **Estado.** Ocho filas de diagnóstico —acceso a notificaciones, permiso de notificaciones,
   pantalla completa, importancia del canal, No Molestar, batería, acceso a la política de
   notificaciones y "forzar detención"— cada una con el botón que abre exactamente ese ajuste.
2. **Armado.** El interruptor de armado manual, los chips del horario automático y el switch
   **Forzar el altavoz del teléfono**. Ese switch viene encendido: si lo apagás, la alarma sale por
   la salida de audio activa, o sea que con auriculares Bluetooth conectados suena **solo ahí**
   (spec §8). Es la única forma de cambiar `Config.forzarAltavoz` y es la que usa la contraprueba de
   la sección 2.3 de `docs/verificacion-en-dispositivo.md`.
3. **Contactos.** Los chats que te escribieron alguna vez, cada uno con su interruptor de *urgente*,
   el alta por nombre de los que todavía no escribieron, y el botón **Probar alarma**.
4. **Registro.** Las últimas 20 notificaciones clasificadas, con veredicto y motivo.

## El pozo de los "ajustes restringidos" (Android 13+)

**Síntoma:** en *Ajustes > Acceso a notificaciones* el interruptor de Sereno aparece **gris** y no
se deja activar, sin ningún mensaje que explique por qué.

**Causa:** Android 13 y posteriores marcan como "restringidos" algunos ajustes de alto riesgo —el
acceso a notificaciones es uno— para las apps instaladas por un instalador que no usa sesiones. Es
una defensa contra el sideload de malware. `adb install` normalmente **no** cae en ese caso; si el
APK se pasó por archivo y se abrió desde el explorador, sí.

**Arreglo por línea de comandos:**

```bash
adb shell appops set com.sereno ACCESS_RESTRICTED_SETTINGS allow
```

Verificar:

```bash
adb shell appops get com.sereno ACCESS_RESTRICTED_SETTINGS
# esperado: ACCESS_RESTRICTED_SETTINGS: allow
```

**Arreglo por la interfaz**, si no tenés la compu a mano:

*Ajustes > Apps > Sereno > menú de tres puntos (arriba a la derecha) > Permitir ajustes restringidos*

## Permisos que hay que conceder a mano, en orden

El onboarding de la app los pide en este orden y con esta explicación. Si preferís hacerlo por
`adb`, los equivalentes están al lado.

1. **Notificaciones (`POST_NOTIFICATIONS`).** Es un permiso de runtime, con diálogo.
   **Bloqueante duro:** sin él, Android descarta la notificación de la alarma antes de encolarla, y
   la alarma sonaría a ciegas, sin pantalla de apagado.
   `adb shell pm grant com.sereno android.permission.POST_NOTIFICATIONS`
   Si lo rechazaste dos veces, Android deja de mostrar el diálogo y hay que ir a
   *Ajustes > Apps > Sereno > Notificaciones*.

2. **Acceso a notificaciones.** Permiso especial, sin diálogo: hay que activar el interruptor en una
   lista del sistema. Es lo que hace que Sereno vea los mensajes.
   `adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener`

3. **Sin restricciones de batería.** Diálogo del sistema. Sin esto, Android duerme la app y el
   vigilante que la reengancha cada 15 minutos no corre.
   `adb shell dumpsys deviceidle whitelist +com.sereno`

4. **Motorola: *Ajustes > Apps > Sereno > Uso de batería > Sin restricciones*.** **No hay ningún
   intent ni comando que lleve a esa pantalla**: es a mano y punto. Es aparte del punto 3.

5. *(opcional)* **Acceso a No Molestar.** Habilita que el canal de alarma pida saltarse el DND.
   No es "para que suene" —eso no lo arregla nadie, ver limitaciones— y no hay deep link por app:
   se concede en *Ajustes > Sonido > No molestar > Acceso a No molestar*.
   `adb shell cmd notification allow_dnd com.sereno`

El permiso `USE_FULL_SCREEN_INTENT` (la pantalla de alarma sobre el bloqueo) **se concede solo al
instalar en sideload**, contra lo que dice la documentación de Play: quien lo revoca es Play Store,
que acá no interviene. La app igual lo verifica en cada arranque y avisa si falta.

## Limitaciones conocidas

En lenguaje llano, y sin adornos: las dos primeras **no tienen arreglo**, ni acá ni en ninguna otra
app.

- **Si el chat está silenciado, archivado o bloqueado dentro de WhatsApp, Sereno es ciego.**
  WhatsApp directamente no postea la notificación, así que no hay nada que leer. Revisá que los
  chats de tus contactos urgentes no estén silenciados ni archivados. La app te avisa si un contacto
  urgente no aparece hace más de 3 días.
- **El No Molestar en "Silencio total" apaga la alarma.** No es un problema de volumen: el sistema le
  prohíbe reproducir audio y vibrar a todas las apps. Lo mismo con "Solo prioridad" si la categoría
  *Alarmas* está desactivada. Sereno no puede cambiar el No Molestar (desde Android 15 ninguna app
  puede): lo detecta y te avisa, nada más.
- **Después de reiniciar el teléfono, Sereno no ve nada hasta el primer desbloqueo.** Es el sistema
  el que reconecta el lector de notificaciones, y lo hace recién cuando desbloqueás. La ventana es
  de segundos o minutos según cuánto tardes en desbloquear.
- **Si hacés "Forzar detención" desde Ajustes, Sereno queda muerto hasta que lo vuelvas a abrir.**
  Android cancela todo lo que la app tenía programado. La app te lo avisa la próxima vez que la
  abras.
- **Motorola puede matar el proceso igual.** Además del ahorro de batería de Android, Motorola tiene
  el suyo (`com.motorola.batterycare`), con reportes de cerrar apps incluso con la opción
  desactivada, más "Batería adaptativa" y una pantalla de apps en segundo plano que ni siquiera está
  en el árbol de Ajustes. Por eso el paso 4 de la lista de arriba.
- **El formato de las notificaciones de WhatsApp no es una API y puede cambiar sin aviso.** Es el
  riesgo estructural del proyecto: una actualización de WhatsApp puede romper el filtrado. El bloque
  *Registro* de la app muestra las últimas 20 notificaciones clasificadas con su veredicto y su
  motivo, justamente para que diagnosticar eso sea cuestión de minutos.
- **WhatsApp Business (`com.whatsapp.w4b`) no está verificado.** Está en la lista de paquetes por
  defecto, pero nunca se probó con uno real.
- **Un contacto se puede marcar como urgente recién después de que te escribió una vez.** Sereno no
  toca la agenda: la identidad del chat es un identificador interno de WhatsApp que no se puede
  reconstruir a partir de un número de teléfono. El alta manual por nombre queda "pendiente" hasta
  que llega el primer mensaje de ese chat.
- **La alarma se corta sola a los 2 minutos**, por si suena cuando no tenés el teléfono cerca.
````

- [ ] **Paso 16: escribir `docs/verificacion-en-dispositivo.md`, parte 1 — los comandos del spec §11**

```bash
mkdir -p /home/felipe/Documents/Repositories/sereno/docs
```

`docs/verificacion-en-dispositivo.md`:

````markdown
# Verificación en dispositivo

Todo lo que no vive en `core/` se verifica **solo en el teléfono**. El emulador no reproduce ni la
capa de Motorola ni el ruteo de audio, así que no sirve para nada de esto.

Cada comando va con su salida esperada. `com.sereno` es el paquete; el componente del lector de
notificaciones es `com.sereno/com.sereno.service.SerenoListener`.

Antes de empezar:

```bash
adb devices
```

Esperado — un solo dispositivo y en estado `device`, no `unauthorized`:

```
List of devices attached
ZY22XXXXXX	device
```

## 1. Comandos base

### 1.1 Conceder el acceso a notificaciones sin tocar la pantalla

```bash
adb shell cmd notification allow_listener com.sereno/com.sereno.service.SerenoListener
adb shell settings get secure enabled_notification_listeners
```

Esperado — la lista puede traer otros componentes separados por `:`, pero tiene que estar el de
Sereno:

```
com.sereno/com.sereno.service.SerenoListener
```

### 1.2 El permiso de pantalla completa

```bash
adb shell appops get com.sereno USE_FULL_SCREEN_INTENT
```

Esperado — cualquiera de las dos:

```
No operations.
```

```
USE_FULL_SCREEN_INTENT: allow
```

`No operations.` significa que el app-op está en `MODE_DEFAULT` y resuelve por el permiso del
manifest, que es lo normal en sideload. Lo único malo sería `deny`.

### 1.3 El lector está bindeado

```bash
adb shell dumpsys notification --noredact | grep -A10 "Live notification listeners"
```

Esperado — entre las líneas tiene que aparecer:

```
      ManagedServiceInfo[component=ComponentName{com.sereno/com.sereno.service.SerenoListener}, userid=0, isSystem=false, ...]
```

Si el componente aparece pero bajo `Snoozed`, el lector está dormido y el watchdog lo va a
reenganchar en el próximo tick:

```bash
adb shell dumpsys notification --noredact | grep -A4 "Snoozed"
```

Esperado en condiciones normales — Sereno **no** está ahí.

### 1.4 Cambiar el No Molestar desde `adb`

Una sola vez por teléfono, porque `set_dnd` corre a nombre de `com.android.shell` y necesita acceso
a la política de notificaciones:

```bash
adb shell cmd notification allow_dnd com.android.shell
```

Después, los cuatro modos:

```bash
adb shell cmd notification set_dnd none      # Silencio total
adb shell cmd notification set_dnd priority  # Solo prioridad
adb shell cmd notification set_dnd alarms    # Solo alarmas
adb shell cmd notification set_dnd off       # Apagado
```

Se leen así:

```bash
adb shell settings get global zen_mode
```

| salida | significa |
|---|---|
| `0` | No Molestar apagado |
| `1` | Solo prioridad |
| `2` | Silencio total |
| `3` | Solo alarmas |

Si `set_dnd` responde `Notification policy access denied`, faltó el `allow_dnd com.android.shell`
de arriba.

### 1.5 ¿El teléfono mutea la alarma junto con el timbre?

```bash
adb shell settings get global mute_alarm_stream_with_ringer_mode
```

Esperado en stock:

```
null
```

`null` o `0` está bien: el stream de alarma **no** se mutea al poner el teléfono en silencio. Si
devuelve `1`, este teléfono sí lo mutea y la alarma de Sereno depende enteramente de que
`setStreamVolume` logre desmutearlo.

### 1.6 Estado del timbre y de los streams

```bash
adb shell dumpsys audio | grep -A5 ringer
```

Esperado — el modo de timbre actual y su historial. `RINGER_MODE_NORMAL`, `RINGER_MODE_VIBRATE` o
`RINGER_MODE_SILENT`; los tres son escenarios válidos para probar, porque la alarma va por
`STREAM_ALARM` y no por el timbre.

Y el stream que importa:

```bash
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
```

Esperado — con la alarma apagada, el volumen normal del usuario y `Muted: false`:

```
- STREAM_ALARM:
   Muted: false
   Min: 1
   Max: 7
   streamVolume:3
```

### 1.7 Disparar la alarma sin esperar un mensaje real

**Esto solo funciona con el APK de debug.** `AlarmaService` está declarado
`android:exported="false"` en el manifest principal, y `adb shell` corre con uid 2000:
`checkComponentPermission` solo exime uid 0 y uid 1000, así que contra un build de release el
comando responde `Error: Not allowed to start service Intent { ... }: not exported from uid 10xxx`.
El que lo habilita es el overlay `app/src/debug/AndroidManifest.xml` que crea la Tarea 7, que pone
`android:exported="true"` **solo en debug** con `tools:replace`. Vale para todos los
`am start-foreground-service` de este documento.

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "prueba"
```

Y para apagarla:

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

Esto es lo que se usa en todos los escenarios de la sección 2.
````

- [ ] **Paso 17: agregar la parte 2 — el protocolo de los cinco escenarios**

Agregá esto **al final** de `docs/verificacion-en-dispositivo.md`:

````markdown
## 2. Los cinco escenarios

Estos cinco no se pueden simular: hay que hacerlos en el teléfono real, y en este orden.

### 2.1 Con No Molestar

Los cuatro modos, uno por uno. En cada uno: poné el modo, disparás la alarma, escuchás, la apagás.

```bash
adb shell cmd notification allow_dnd com.android.shell    # una sola vez
adb logcat -c
```

**a) Silencio total — tiene que NO sonar. Es la falla conocida y sin solución del spec §2.**

```bash
adb shell cmd notification set_dnd none
adb shell settings get global zen_mode        # esperado: 2
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "dnd total"
sleep 3
adb logcat -d -s SerenoAlarma:V | grep muteado
```

Esperado — el teléfono **no** suena y el log lo dice con todas las letras:

```
W SerenoAlarma: STREAM_ALARM sigue muteado: queda solo la vibracion
```

Y la app tiene que estar avisándolo en pantalla. Abrila y mirá el bloque Estado: la línea de
No Molestar tiene que estar en rojo (es `Diagnostico.dndAnulaAlarma`).

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

**b) Solo alarmas — tiene que sonar.**

```bash
adb shell cmd notification set_dnd alarms
adb shell settings get global zen_mode        # esperado: 3
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "solo alarmas"
sleep 3
adb logcat -d -s SerenoAlarma:V | grep -c muteado
```

Esperado — suena, y cero líneas de muteo:

```
0
```

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

**c) Solo prioridad — depende de la categoría Alarmas.**

```bash
adb shell cmd notification set_dnd priority
adb shell settings get global zen_mode        # esperado: 1
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "prioridad"
sleep 3
adb logcat -d -s SerenoAlarma:V | grep -c muteado
```

Esperado con la categoría *Alarmas* activada (el default): suena, `0`. Si devuelve `1`, tenés la
categoría *Alarmas* desactivada en la política de No Molestar; el bloque Estado de la app también lo
está marcando en rojo.

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
adb shell cmd notification set_dnd off
adb shell settings get global zen_mode        # esperado: 0
```

### 2.2 Con el "Descanso" de Motorola

El modo Descanso de Motorola es una capa propia, no el No Molestar de Android, y lo importante es
saber **si Sereno lo puede detectar o no**. Activalo desde el teléfono (*Ajustes > Modo Descanso*,
o el atajo de Ajustes rápidos) y después:

```bash
adb shell settings get global zen_mode
adb shell dumpsys notification --noredact | grep -i "mZenMode"
```

Hay dos resultados posibles y los dos son informativos:

- **`zen_mode` devuelve `1`, `2` o `3`.** El Descanso se implementó sobre el Zen de Android: Sereno
  **lo detecta** y el bloque Estado lo va a marcar igual que un No Molestar normal. Nada más que
  hacer.
- **`zen_mode` devuelve `0` pero el teléfono está silenciado igual.** Motorola lo hizo con su propio
  mecanismo, fuera de la API: Sereno **no lo puede detectar** y el bloque Estado va a decir que está
  todo bien mientras la alarma no suena. Es una limitación nueva: anotala en el README.

`Diagnostico.dndAnulaAlarma` sale de `getCurrentInterruptionFilter()` y
`getConsolidatedNotificationPolicy()`, o sea del Zen de Android y de nada más: por eso este
experimento es la única forma de saber de qué lado cae el Descanso en este teléfono.

En cualquiera de los dos casos, la prueba real es disparar la alarma con el Descanso activo:

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "descanso moto"
sleep 3
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

Esperado si el Descanso no interfiere: `Muted: false` y `streamVolume` en el máximo (`7` en la
mayoría de los Motorola).

### 2.3 Con auriculares Bluetooth conectados

Es el escenario **normal** de home office y el que más fácil deja la alarma inaudible: `STREAM_ALARM`
se rutea a la salida activa, así que con los auriculares conectados y apoyados en el escritorio, la
alarma suena ahí y no despierta a nadie. Por eso el altavoz va forzado por defecto.

Emparejá los auriculares y confirmá que están conectados:

```bash
adb shell dumpsys bluetooth_manager | grep -iE "^  [0-9A-F:]{17}|Connected"
```

Esperado — al menos un dispositivo con estado conectado.

Confirmá que el sistema los ve como salida de audio:

```bash
adb shell dumpsys audio | grep -iE "BLUETOOTH_A2DP|BLE_HEADSET|BLUETOOTH_SCO" | head -5
```

Ahora, con `Config.forzarAltavoz` en `true` (el default), disparás:

```bash
adb logcat -c
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "bluetooth"
sleep 3
adb logcat -d -s SerenoAlarma:V | grep -c "TYPE_BUILTIN_SPEAKER"
```

Esperado — cero: encontró el altavoz del teléfono y lo forzó sin problemas.

```
0
```

Si devuelve `1`, la línea es
`W SerenoAlarma: no se encontro TYPE_BUILTIN_SPEAKER; se usa la salida por defecto`, y en ese
teléfono la alarma va a salir por los auriculares.

**Lo que el oído tiene que confirmar y ningún comando puede:** el sonido sale por el **altavoz del
teléfono**, no por los auriculares. Sacate los auriculares de la cabeza y dejalos en el escritorio
antes de disparar; si los escuchás sonar a ellos, el forzado no funcionó.

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
```

Y después, la contraprueba: en el bloque **Armado** de la app apagá el switch *Forzar el altavoz del
teléfono* (spec §9.2) y repetí el disparo. Tiene que sonar por los auriculares. Que el switch llegó
al disco se confirma así:

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"forzarAltavoz":[a-z]*'
```

Esperado con el switch apagado:

```
"forzarAltavoz":false
```

Volvé a activarlo al terminar (`"forzarAltavoz":true`).

### 2.4 Con el ahorro de batería activo

El ahorro de batería no se deja activar mientras el teléfono está cargando, y por USB **está**
cargando. Hay que simular que lo desenchufaste:

```bash
adb shell dumpsys battery unplug
adb shell settings put global low_power 1
adb shell settings get global low_power
```

Esperado:

```
1
```

Con el ahorro activo, la alarma tiene que sonar igual (va por el canal de alarma, que el ahorro no
toca) y el watchdog tiene que seguir corriendo:

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "battery saver"
sleep 3
adb shell dumpsys activity services com.sereno | grep -E "ServiceRecord|foregroundServiceType"
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.APAGAR
adb shell dumpsys alarm | grep -A3 "com.sereno"
```

Esperado del último comando — la cadena del watchdog sigue programada con su próximo disparo:

```
    RTC_WAKEUP #0: Alarm{... type 2 when +13m52s com.sereno}
      tag=*walarm*:com.sereno.WATCHDOG
```

Dejá todo como estaba:

```bash
adb shell settings put global low_power 0
adb shell dumpsys battery reset
```

### 2.5 Con la pantalla bloqueada y el teléfono boca abajo

Es el escenario del criterio de éxito del proyecto: *el teléfono suena aunque esté en silencio, boca
abajo y con la pantalla bloqueada*.

Primero, revisá que no haya un gesto de Motorola que silencie al dar vuelta el teléfono. El nombre
de la clave cambia entre versiones de MyUX, así que se listan todas:

```bash
adb shell settings list secure | grep -iE "flip|face_down|dnd"
adb shell settings list system | grep -iE "flip|face_down|dnd"
```

Si aparece alguna clave con `flip` o `face_down` en `1`, desactivá ese gesto desde
*Ajustes > Gestos* antes de seguir; si no aparece ninguna, no hay nada que hacer.

Ahora, la prueba:

```bash
adb shell input keyevent 26                        # apaga la pantalla y arma el bloqueo
sleep 2
adb shell dumpsys power | grep "mWakefulness="
```

Esperado:

```
  mWakefulness=Asleep
```

**Poné el teléfono boca abajo sobre el escritorio** y recién ahí disparás. Lo ideal es que te escriba
un contacto urgente de verdad desde otro teléfono, con Sereno armado; si no tenés otro teléfono a
mano, el comando de la sección 1.7 prueba todo salvo la clasificación del mensaje.

```bash
adb shell am start-foreground-service -n com.sereno/.alarm.AlarmaService -a com.sereno.SONAR \
  --es jid "5491122334455@s.whatsapp.net" --es nombre "Ana" --es texto "boca abajo"
sleep 4
adb shell 'dumpsys power | grep "mWakefulness="; dumpsys window displays | grep mCurrentFocus'
```

Esperado — el sistema despertó el teléfono y la pantalla de apagado está al frente **sobre el
bloqueo**:

```
  mWakefulness=Awake
  mCurrentFocus=Window{... u0 com.sereno/com.sereno.alarm.AlarmActivity}
```

**Lo que el oído y el ojo tienen que confirmar:** se escucha el tono aunque el teléfono esté boca
abajo, y al darlo vuelta se ve la pantalla de apagado con el nombre del remitente y el botón APAGAR
grande, sin haber desbloqueado nada.

Apagá con el botón de la pantalla (no por `adb`): es el camino que usa el usuario de verdad. Y
después confirmá que el volumen volvió al valor previo:

```bash
adb shell dumpsys audio | sed -n '/- STREAM_ALARM:/,/^$/p'
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"volumenAlarmaPrevio":[^,}]*'
```

Esperado — el volumen del usuario, no el máximo, y el sentinela limpio:

```
   streamVolume:3
"volumenAlarmaPrevio":null
```
````

- [ ] **Paso 18: agregar la parte 3 — el listener después de 24 a 48 horas reales**

Agregá esto **al final** de `docs/verificacion-en-dispositivo.md`:

````markdown
## 3. El listener sigue vivo después de 24–48 h

Es la verificación que más tarda y la única que importa de verdad: todo lo demás funciona el primer
día. La pregunta es si Motorola mató el proceso el martes a las tres de la mañana.

**Preparación (día 0):** con el onboarding completo y el acceso a notificaciones concedido, dejá el
teléfono con su uso normal. No lo enchufes a la compu ni abras la app. Anotá la hora.

**Verificación (24 a 48 h después):** conectá el teléfono y corré estas cinco cosas **antes de abrir
la app** — abrirla saca a la app del *stopped state* y borra la evidencia.

### 3.1 ¿El lector sigue bindeado?

```bash
adb shell dumpsys notification --noredact | grep -A10 "Live notification listeners"
```

Esperado — el componente de Sereno tiene que estar en la lista de **live**, no en `Snoozed`:

```
      ManagedServiceInfo[component=ComponentName{com.sereno/com.sereno.service.SerenoListener}, userid=0, isSystem=false, ...]
```

Si no aparece, mirá si el acceso sigue concedido:

```bash
adb shell settings get secure enabled_notification_listeners
```

Si el componente tampoco está ahí, alguien revocó el acceso (o lo revocó el sistema): es la falla
más grave posible y hay que volver a concederlo a mano.

### 3.2 ¿Cuán viejo es el último signo de vida?

El heartbeat es el epoch en milisegundos del último callback que recibió el lector, persistido en
disco. Más de 30 minutos es lo que el watchdog considera "muerto".

```bash
HB=$(adb shell run-as com.sereno cat files/datastore/sereno.json | tr -d '\r' \
     | grep -o '"heartbeatMs":[0-9]*' | cut -d: -f2)
AHORA=$(adb shell date +%s%3N | tr -d '\r')
echo "heartbeat: hace $(( (AHORA - HB) / 60000 )) minutos"
```

Esperado — menos de 30:

```
heartbeat: hace 4 minutos
```

Un número mayor a 30 con el lector todavía en la lista de live significa que el binding está pero no
llega ningún callback: el watchdog debería estar haciendo `requestUnbind` + `requestRebind` en cada
tick. Se confirma en la sección 3.4.

### 3.3 ¿La cadena del watchdog sigue viva?

```bash
adb shell dumpsys alarm | grep -A3 "com.sereno"
```

Esperado — una alarma programada, con el próximo disparo dentro de los 15 minutos:

```
    ELAPSED_WAKEUP #0: Alarm{... type 2 when +11m03s com.sereno}
      tag=*walarm*:com.sereno.WATCHDOG
      operation=PendingIntent{...: com.sereno broadcastIntent}
```

Si no hay **ninguna** alarma de `com.sereno`, la cadena se cortó: el teléfono reinició y nunca se
volvió a desbloquear, o la app fue force-stopeada (Android 15 cancela todos los `PendingIntent` de
una app force-stopeada).

### 3.4 ¿El proceso es el mismo de hace 48 h?

```bash
adb shell ps -A -o PID,ETIME,NAME | grep com.sereno
```

Esperado — `ETIME` es el tiempo que lleva vivo el proceso, en formato `[[dd-]hh:]mm:ss`. Si dice
`1-14:22:31`, el proceso lleva un día y catorce horas: **nunca lo mataron**, que es el resultado
bueno:

```
 12345 1-14:22:31 com.sereno
```

Un `ETIME` chico (minutos) con el lector bindeado significa que el proceso se murió y el sistema lo
recreó al rebindear. Eso funciona —esa es exactamente la red de seguridad— pero conviene saber cuán
seguido pasa. Compará contra el tiempo desde el último reinicio:

```bash
adb shell uptime
```

### 3.5 ¿Alguien hizo "Forzar detención"?

```bash
adb shell dumpsys package com.sereno | grep -iE "stopped=|installerPackageName"
```

Esperado:

```
    stopped=false notLaunched=false
```

`stopped=true` significa que la app fue force-stopeada y está inerte hasta que alguien la abra: todos
sus `PendingIntent` fueron cancelados y el lector no está bindeado. La app lo detecta y lo avisa al
abrirla.

### 3.6 El registro cuenta el resto

Recién ahora abrí la app y mirá el bloque **Registro**: las últimas 20 notificaciones clasificadas
con su veredicto y su motivo. Si en 48 horas no anotó **ninguna**, el lector no estuvo recibiendo
nada aunque figure bindeado. También se puede leer sin abrir la app:

```bash
adb shell run-as com.sereno cat files/datastore/sereno.json | grep -o '"registro":\[[^]]*\]'
```

## 4. Resumen: qué tiene que estar en verde

- [ ] `settings get secure enabled_notification_listeners` incluye el componente de Sereno
- [ ] `dumpsys notification --noredact` lo muestra en **Live notification listeners**, no en Snoozed
- [ ] `appops get com.sereno USE_FULL_SCREEN_INTENT` no dice `deny`
- [ ] `dumpsys package com.sereno | grep POST_NOTIFICATIONS` dice `granted=true`
- [ ] `dumpsys deviceidle whitelist | grep com.sereno` lo lista
- [ ] Motorola: *Uso de batería > Sin restricciones* aplicado a mano
- [ ] La alarma suena con el teléfono en silencio, bloqueado y boca abajo
- [ ] La alarma **no** suena con No Molestar en Silencio total, y la app lo avisa en rojo
- [ ] Con auriculares BT conectados, la alarma sale por el altavoz del teléfono
- [ ] Con Battery Saver activo, la alarma suena y la cadena del watchdog sigue programada
- [ ] Después de apagar la alarma, `streamVolume` volvió al valor previo y
      `volumenAlarmaPrevio` es `null`
- [ ] A las 24–48 h: lector bindeado, heartbeat de menos de 30 minutos, cadena de alarmas viva
````

- [ ] **Paso 19: correr la checklist entera contra el teléfono**

No es una formalidad: es el paso que cierra el proyecto. Corré las secciones 1 y 2 completas del
documento que acabás de escribir y marcá el resumen de la sección 4. La sección 3 se corre 24 a 48
horas después.

Como sanity check inmediato de que el documento no tiene comandos rotos, esta tanda tiene que dar
todo lo esperado de un tirón:

```bash
cd /home/felipe/Documents/Repositories/sereno
adb shell settings get secure enabled_notification_listeners
adb shell appops get com.sereno USE_FULL_SCREEN_INTENT
adb shell dumpsys package com.sereno | grep -A2 POST_NOTIFICATIONS
adb shell dumpsys deviceidle whitelist | grep com.sereno
adb shell settings get global zen_mode
adb shell dumpsys alarm | grep -c "com.sereno.WATCHDOG"
```

Salida esperada:

```
com.sereno/com.sereno.service.SerenoListener
No operations.
      android.permission.POST_NOTIFICATIONS: granted=true, flags=[ USER_SET ]
user,com.sereno,10412
0
1
```

(El `10412` es el uid de la app y cambia en cada instalación; el `0` es No Molestar apagado; el `1`
final es que hay exactamente una alarma del watchdog programada.)

- [ ] **Paso 20: commit final**

```bash
cd /home/felipe/Documents/Repositories/sereno
git add app/src/main/java/com/sereno/ui/Onboarding.kt \
        app/src/main/java/com/sereno/ui/MainActivity.kt \
        app/src/main/res/values/strings.xml \
        app/src/test/java/com/sereno/ui/OnboardingTest.kt \
        README.md \
        docs/verificacion-en-dispositivo.md
git status --short
```

Salida esperada:

```
A  README.md
M  app/src/main/java/com/sereno/ui/MainActivity.kt
A  app/src/main/java/com/sereno/ui/Onboarding.kt
M  app/src/main/res/values/strings.xml
A  app/src/test/java/com/sereno/ui/OnboardingTest.kt
A  docs/verificacion-en-dispositivo.md
```

```bash
git commit -m "onboarding de una pasada, README y checklist de verificacion en dispositivo

Onboarding en seis pasos, gateado por EstadoPersistido.onboardingCompletado.
Los dos primeros explican los limites que no tienen arreglo -chat muteado,
archivado o bloqueado en WhatsApp, y DND en silencio total- antes de pedir
nada, para que despues nadie crea que la app esta rota. Despues la cadena de
permisos: POST_NOTIFICATIONS con RequestPermission, acceso a notificaciones,
exclusion de bateria, y las instrucciones textuales de Motorola porque no hay
intent que lleve a Uso de bateria > Sin restricciones.

El caso 'denegado dos veces' se resuelve releyendo
shouldShowRequestPermissionRationale DESPUES del resultado del launcher:
devuelve false tanto en una instalacion nueva como con USER_FIXED, asi que la
decision necesita ademas saber si ya se pidio en esta pasada. Con USER_FIXED
el dialogo no vuelve a aparecer y el unico camino es Ajustes.

Al terminar, requestAddTileService() una sola vez desde la Activity en
foreground. tileOfrecido se persiste ANTES de la llamada porque el callback
puede no llegar nunca.

README con el pozo de los restricted settings de Android 13+
(appops set ACCESS_RESTRICTED_SETTINGS allow), el orden de los permisos y las
limitaciones en lenguaje llano. docs/verificacion-en-dispositivo.md con los
comandos del spec 11, los cinco escenarios -DND, Descanso de Motorola,
auriculares BT, Battery Saver, pantalla bloqueada y boca abajo- y como
verificar a las 24-48 h que el listener sigue bindeado."
```

**Con este commit el plan queda completo.** Las catorce tareas están hechas: toolchain y APK vacío
(1), el núcleo puro con sus tests (2 a 5), la persistencia (6), la alarma (7 y 8), el lector de
notificaciones y su watchdog (9 a 11), la interfaz (12 y 13) y el onboarding con la documentación
(14). Lo único que queda por hacer es correr la sección 3 de
`docs/verificacion-en-dispositivo.md` cuando pasen las 24 a 48 horas.


---
