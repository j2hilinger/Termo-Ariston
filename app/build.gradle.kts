plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// El número de versión crece con el tiempo (minutos desde 2025), en el PC y en GitHub Actions,
// para que cada APK nuevo se pueda instalar encima del anterior.
val codigoVersion = ((System.currentTimeMillis() / 60_000L) - 29_000_000L).toInt()
val numeroCompilacion = System.getenv("GITHUB_RUN_NUMBER") ?: "local"

android {
    namespace = "es.j2hilinger.termo"
    compileSdk = 35

    defaultConfig {
        applicationId = "es.j2hilinger.termo"
        minSdk = 26
        targetSdk = 35
        versionCode = codigoVersion
        versionName = "1.1 ($numeroCompilacion)"
    }

    // Firma propia: la clave NO está en el repositorio. En GitHub Actions llega por los secretos
    // FIRMA_JKS (el archivo, en base64) y FIRMA_CLAVE. Así cada APK nuevo se instala encima del anterior.
    val archivoFirma = file("firma.jks")
    val claveFirma = System.getenv("FIRMA_CLAVE")
    signingConfigs {
        if (archivoFirma.exists() && !claveFirma.isNullOrEmpty()) {
            create("propia") {
                storeFile = archivoFirma
                storePassword = claveFirma
                keyAlias = "termo"
                keyPassword = claveFirma
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sin la clave propia se firma con la de depuración (para probar; no se actualiza encima).
            signingConfig = signingConfigs.findByName("propia") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // org.json real para las pruebas en el PC
}
