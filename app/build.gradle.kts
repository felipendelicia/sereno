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
        buildConfig = true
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
