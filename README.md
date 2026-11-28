# APP — School Management System (PAGPA)

App móvil Android para la gestión escolar: alumnos, asistencia, notas, horarios, comunicados y pagos.

## Stack

| Capa | Tecnología |
|---|---|
| Lenguaje | Kotlin 2.2 |
| UI | Jetpack Compose + Material 3 |
| Navegación | Navigation Compose |
| Build | Gradle 8.13 (Kotlin DSL) + catálogo de versiones (`gradle/libs.versions.toml`) |
| Red | Retrofit + OkHttp + kotlinx.serialization |
| Sesión | Access token en memoria; refresh token cifrado con Android Keystore |
| Android | minSdk 26 (Android 8.0) · targetSdk 36 |

Se eligió Kotlin + Jetpack Compose porque es el stack nativo que Google recomienda para Android: mejor rendimiento, acceso directo a todas las APIs del sistema y soporte de primera clase en Android Studio.

## Diseño

La app usa los mismos tokens de diseño que el sistema web (borgoña UNSCH `#4F000B`, dorado `#AF8846`,
Inter y Outfit), con modo claro y oscuro. Es un estándar obligatorio, y el build falla si una pantalla
usa colores literales. Ver **[docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md)**.

## Estructura

```
app/src/main/java/com/pagpa/escolar/
├── MainActivity.kt
├── PagpaApplication.kt / AppContainer.kt   # Arranque e inyección de dependencias
├── data/
│   ├── auth/         # Login, sesión, recuperación de contraseña
│   ├── network/      # Cliente HTTP, cookie de refresh, renovación automática del token
│   └── security/     # Almacenamiento cifrado (Android Keystore)
└── ui/
    ├── components/   # Componentes estándar (botones, campos, barra, tarjetas…)
    ├── navigation/   # Rutas y NavHost
    ├── screens/      # Login, Inicio y pantallas de módulos
    └── theme/        # Tokens: colores, tipografía, formas, espaciado
```

## Imágenes institucionales

Las imágenes del login tienen un placeholder vectorial que hay que reemplazar por las finales:

| Asset | Ruta | Formato recomendado |
|---|---|---|
| Escudo oficial | `app/src/main/res/drawable/logo_pagpa.png` | PNG/WebP cuadrado, 512×512 px, fondo transparente |
| Fondo de cabecera | `app/src/main/res/drawable/bg_header_pagpa.jpg` | JPG/WebP horizontal, ~1080×900 px |

**Importante:** al colocar tu archivo, borra el placeholder del mismo nombre (`logo_pagpa.xml` /
`bg_header_pagpa.xml`). Android no admite dos recursos con el mismo nombre y el build fallaría.

## Backend

La app usa el mismo backend que el sistema web (Worker en `school-management-system/backend`).
Cómo funciona el login, cómo probarlo con el backend local y qué falta para producción:
**[docs/AUTENTICACION.md](docs/AUTENTICACION.md)**.

## Cómo ejecutarlo

1. Abre la carpeta del proyecto en **Android Studio** (File → Open). La primera vez descargará el Android SDK y las dependencias.
2. Crea un emulador (Device Manager) o conecta un teléfono con depuración USB activada.
3. Pulsa **Run ▶**.

Desde la terminal (requiere JDK 17+ y el Android SDK):

```bash
./gradlew assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/`. Pruebas unitarias: `./gradlew testDebugUnitTest`.

## Estado

- [x] Login rediseñado: zona del pulgar, autocompletado y teclado
- [x] Login real contra el backend, sesión persistente, recuperación de contraseña y cierre de sesión
- [x] Inicio con los módulos escolares y saludo con el usuario
- [x] Turnstile en WebView (página `/movil/turnstile` del sitio)
- [x] `/movil/turnstile` desplegada en pagpa.org; release probada contra producción (Turnstile aceptado)
- [ ] Login con usuario real desde la release y clave de firma para Google Play
- [ ] Implementación de cada módulo
