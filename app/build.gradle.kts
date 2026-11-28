plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** URL del API: propiedad `pagpa.apiUrl` si existe; si no, el valor por defecto. Siempre termina en "/". */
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
        // Token de Turnstile: vacío en producción (se obtiene del widget real, pendiente).
        buildConfigField("String", "TURNSTILE_TEST_TOKEN", "\"\"")
    }

    buildTypes {
        debug {
            // Emulador → backend local (`wrangler dev --port 8799`) en la PC. Sobrescribible con -Ppagpa.apiUrl.
            buildConfigField("String", "API_BASE_URL", "\"${apiUrl("http://10.0.2.2:8799/")}\"")
            // Token de prueba público de Cloudflare: solo válido con la clave secreta de prueba en desarrollo.
            buildConfigField("String", "TURNSTILE_TEST_TOKEN", "\"XXXX.DUMMY.TOKEN.XXXX\"")
        }
        release {
            isMinifyEnabled = true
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

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
