import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/** URL del API: propiedad `pagpa.apiUrl` si existe; si no, el valor por defecto. Siempre termina en "/". */
fun prop(name: String): String? = (findProperty(name) as String?)?.trim()?.takeIf { it.isNotEmpty() }

/** Página de Turnstile para el WebView: propiedad `pagpa.turnstileUrl` si existe; si no, el valor por defecto. */
fun turnstileUrl(default: String): String = prop("pagpa.turnstileUrl") ?: default

fun apiUrl(default: String): String =
    ((findProperty("pagpa.apiUrl") as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: default)
        .let { if (it.endsWith("/")) it else "$it/" }

android {
    namespace = "com.pagpa.escolar"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pagpa.escolar"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // URL del API en producción. Se puede sobrescribir con -Ppagpa.apiUrl=... o en gradle.properties.
        buildConfigField("String", "API_BASE_URL", "\"${apiUrl("https://pagpa.org/")}\"")
        // Turnstile: el widget se resuelve en un WebView con esta página del sitio (el token es para pagpa.org).
        buildConfigField("String", "TURNSTILE_PAGE_URL", "\"${turnstileUrl("https://pagpa.org/movil/turnstile")}\"")
        // Token fijo que reemplaza al WebView. Vacío = usar el WebView. Solo para pruebas locales.
        buildConfigField("String", "TURNSTILE_TEST_TOKEN", "\"\"")
    }

    // Firma de la release: `keystore.properties` en la raíz (fuera de git) con storeFile, storePassword,
    // keyAlias y keyPassword. Sin ese archivo, -Ppagpa.debugSignedRelease=true firma con la clave debug
    // (solo para probar la release en un emulador o teléfono propio; Google Play la rechaza).
    val keystoreFile = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                val k = Properties().apply { keystoreFile.inputStream().use { load(it) } }
                storeFile = rootProject.file(k.getProperty("storeFile"))
                storePassword = k.getProperty("storePassword")
                keyAlias = k.getProperty("keyAlias")
                keyPassword = k.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Emulador → backend local (`wrangler dev --port 8799`) en la PC. Sobrescribible con -Ppagpa.apiUrl.
            buildConfigField("String", "API_BASE_URL", "\"${apiUrl("http://10.0.2.2:8799/")}\"")
            // Front web local (`next dev`, puerto 3000) visto desde el emulador con `adb reverse tcp:3000 tcp:3000`.
            buildConfigField("String", "TURNSTILE_PAGE_URL", "\"${turnstileUrl("http://localhost:3000/movil/turnstile")}\"")
            // -Ppagpa.turnstileTestToken=XXXX.DUMMY.TOKEN.XXXX salta el WebView (token de prueba público de
            // Cloudflare; solo lo acepta el backend en desarrollo con la clave secreta de prueba).
            buildConfigField("String", "TURNSTILE_TEST_TOKEN", "\"${prop("pagpa.turnstileTestToken").orEmpty()}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = when {
                keystoreFile.exists() -> signingConfigs.getByName("release")
                prop("pagpa.debugSignedRelease") == "true" -> signingConfigs.getByName("debug")
                else -> null
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        // Robolectric: Room en memoria y recursos de Android en las pruebas JVM.
        unitTests.isIncludeAndroidResources = true
    }
}

ksp {
    // Esquema exportado para revisar migraciones de la base local (app/schemas/).
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Estándar de diseño: prohíbe colores literales fuera de ui/theme (ver docs/DESIGN_SYSTEM.md).
val checkDesignTokens by tasks.registering {
    group = "verification"
    description = "Falla si hay colores literales (Color(0x…), Color.Red…) fuera de ui/theme."
    val sources = fileTree("src/main/java") { include("**/*.kt") }
    inputs.files(sources)
    doLast {
        val literal = Regex("""Color\(0x|Color\.(Red|Blue|Green|Black|White|Gray|Yellow|Cyan|Magenta|DarkGray|LightGray)\b""")
        val violations = sources.files
            .filterNot { it.invariantSeparatorsPath.contains("/ui/theme/") }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { i, line ->
                    if (literal.containsMatchIn(line)) "${file.name}:${i + 1}: ${line.trim()}" else null
                }
            }
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Colores literales fuera de ui/theme. Usa MaterialTheme.colorScheme o PagpaTheme.colors:\n" +
                    violations.joinToString("\n")
            )
        }
    }
}
tasks.named("preBuild") { dependsOn(checkDesignTokens) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    // Modelo de QR incluido en la app (no depende de descargas de Google Play Services).
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.androidx.work.runtime)
    // Base de datos local (Local-First, contrato §3): SQLite con Room.
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
