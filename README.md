# APP — School Management System (PAGPA)

App móvil Android para la gestión escolar: alumnos, asistencia, notas, horarios, comunicados y pagos.

## Stack

| Capa | Tecnología |
|---|---|
| Lenguaje | Kotlin 2.2 |
| UI | Jetpack Compose + Material 3 |
| Navegación | Navigation Compose |
| Build | Gradle 8.13 (Kotlin DSL) + catálogo de versiones (`gradle/libs.versions.toml`) |
| Android | minSdk 26 (Android 8.0) · targetSdk 36 |

Se eligió Kotlin + Jetpack Compose porque es el stack nativo que Google recomienda para Android: mejor rendimiento, acceso directo a todas las APIs del sistema y soporte de primera clase en Android Studio.

## Estructura

```
app/src/main/java/com/pagpa/escolar/
├── MainActivity.kt
└── ui/
    ├── navigation/   # Rutas y NavHost
    ├── screens/      # Login, Inicio y pantallas de módulos
    └── theme/        # Colores y tema Material 3
```

## Cómo ejecutarlo

1. Abre la carpeta del proyecto en **Android Studio** (File → Open). La primera vez descargará el Android SDK y las dependencias.
2. Crea un emulador (Device Manager) o conecta un teléfono con depuración USB activada.
3. Pulsa **Run ▶**.

Desde la terminal (requiere JDK 17+ y el Android SDK):

```bash
./gradlew assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/`.

## Estado

- [x] Login (sin backend todavía)
- [x] Inicio con los módulos escolares
- [ ] Conexión con backend y autenticación real
- [ ] Implementación de cada módulo
