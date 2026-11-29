# PLAN_IMPLEMENTACION_MOVIL.md — App Android PAGPA (Local-First)

**Fecha:** 2026-11-28 · **Fuente de verdad:** `CONTRATO_WEB_A_MOVIL.md` (auditoría Web/Cloud del mismo día).
**Regla:** la app no inventa contratos. Lo que existe en `sms-api` se consume tal cual; lo marcado
`[PENDIENTE EN WEB - CONTRATO PROPUESTO]` se implementa en el cliente con el esquema exacto del contrato
y **degrada sin perder datos** mientras la Web no lo publique (ver §5).

---

## 1. Inventario del repositorio móvil (Fase 0)

| Área | Estado encontrado | Archivos |
| :--- | :--- | :--- |
| Framework | **Android nativo: Kotlin 2.2 + Jetpack Compose (Material 3)**, AGP 8.11, minSdk 26 / targetSdk 36. No es React Native/Expo/Flutter. | `app/build.gradle.kts`, `gradle/libs.versions.toml` |
| DI | Manual (`AppContainer`, una instancia en `PagpaApplication`). | `AppContainer.kt` |
| Navegación | Navigation Compose; rutas `login`, `pin/crear`, `home`, `asistencia/escaner`, `module/{id}`. Bloqueo por PIN tras 5 min en segundo plano. | `ui/navigation/PagpaNavHost.kt` |
| Estado | `StateFlow` + `ViewModel` por pantalla. | `ui/screens/*ViewModel` |
| HTTP | Retrofit 2.11 + OkHttp 4.12 + kotlinx.serialization; sobre `{success,data,error}` (`ApiEnvelope`, `apiCall`). `BearerInterceptor` + `TokenAuthenticator` (refresh ante 401, una vez, serializado). | `data/network/*` |
| Auth | Login real (`/auth/login`, Turnstile por WebView contra `pagpa.org/movil/turnstile`), refresh por cookie `refreshToken` persistida cifrada, `/auth/logout`, recuperación de clave. | `data/auth/*`, `ui/components/TurnstileHost.kt` |
| Almacenamiento seguro | `SecureStore` AES-256-GCM con clave en Android Keystore (refresh, perfil, PIN). Access token solo en memoria. | `data/security/SecureStore.kt` |
| PIN offline | `PinStore` PBKDF2-HMAC-SHA256 (120k it.), bloqueo progresivo, borrado a los 10 errores; `SessionState.SignedIn(online=false)`. | `data/security/PinStore.kt`, `ui/screens/PinScreens.kt` |
| Escáner QR | CameraX 1.4 + ML Kit barcode (modelo embebido), feedback háptico + tono. Parser `QrPayload` = copia de `parseCredentialPayload()`. | `ui/screens/ScannerScreen.kt`, `data/attendance/QrPayload.kt` |
| Offline actual | Cola JSON cifrada en archivo (`pending_attendance_sync.enc`) → `POST /attendance/sync-batch`; `WorkManager` 2.10 con red requerida. | `data/attendance/*` |
| Diseño | Tokens propios (borgoña `#4F000B`, dorado `#AF8846`, Inter/Outfit), claro/oscuro, componentes `Pagpa*`; la build **falla** con colores literales fuera de `ui/theme`. | `ui/theme/*`, `ui/components/PagpaComponents.kt`, `docs/DESIGN_SYSTEM.md` |
| Módulos | `HomeScreen` con 6 tarjetas fijas (Alumnos, Asistencia, Notas, Horarios, Comunicados, Pagos) **sin filtrar por rol**; todos menos Asistencia son "en construcción". | `ui/screens/HomeScreen.kt`, `SchoolModule.kt` |
| SQLite / Excel | **No existen.** | — |
| Tests | JUnit 4 + MockWebServer: auth, PIN, parser QR, repositorio de asistencia. | `app/src/test/**` |

### Verificación cruzada con el backend (`school-management-system/backend/src/worker`)
- **Existen y se usan tal cual:** `/auth/*`, `GET /academics/sections`, `GET /academics/enrollments` (incluye
  `codigo_qr_token`, `carne_activo`, `documento_ultimos4`, `codigo_siagie`), `GET /academics/enrollments/me`,
  `PATCH /academics/enrollments/:id/status`, `POST /attendance/scan`, `POST /attendance/sync-batch`
  (acepta `matriculaId`, `origen ∈ KIOSCO_PORTERIA|AULA_DOCENTE|REGULARIZACION_MANUAL`, `observacion`; responde
  `detalles[{index,status,id}]`), `PATCH /attendance/:id/justify` (observación 5–500 chars),
  `GET /attendance/records`, `POST /attendance/internships/check-in`, `GET /attendance/internships`,
  `GET /grades/periods`, `GET /grades/sheet`, `GET /curriculum/courses`.
- **No existen todavía (grep sin resultados):** `/sync/push`, `/sync/pull`, `/gate/dni-lookup/:dni`,
  `/students/:id/observations`, `/audit/sync-batch`, tablas `flujo_puerta`, `visitantes_externos`,
  `observaciones_estudiantes`, header `X-Client-Platform`, `refreshToken` en el cuerpo.
- **CORS** (`index.ts`): `Access-Control-Allow-Headers` no incluye `X-Client-Platform`. No afecta a la app
  nativa (OkHttp no hace preflight), pero la Web debe añadirlo si un WebView lo enviara.

---

## 2. Decisiones técnicas

### 2.1 Motor SQLite local: **Room 2.7 (androidx.room) + KSP**
- Es la capa oficial de Jetpack sobre SQLite: SQL verificado en compilación, `Flow` reactivo para la UI
  (contador de pendientes en vivo), transacciones (`@Transaction`) para la regla "editar asistencia actualiza
  estado del alumno **atómicamente**", y migraciones versionadas.
- Alternativas descartadas: SQLDelight (bueno, pero el proyecto ya es 100 % Jetpack), SQLCipher (añade
  ~3 MB nativos; se cubre con **cifrado por columna** de los únicos campos secretos — token QR y DNI de
  visitante — con `SecureStore`, y la BD vive en almacenamiento privado excluido de backups).
- Dependencias nuevas mínimas: `androidx.room:room-runtime`, `room-ktx`, `room-compiler` (KSP),
  plugin `com.google.devtools.ksp`. Tests: `robolectric` + `room-testing` para BD en memoria.

### 2.2 Excel / CSV: **escritor propio sin dependencias**
- `.xlsx` = ZIP con SpreadsheetML (`[Content_Types].xml`, `workbook.xml`, `sheet1.xml`, `styles.xml`) escrito
  con `java.util.zip`. ~150 líneas, cero MB extra. Apache POI pesa ~15 MB y exige multidex/desugaring.
- `.csv` = UTF-8 con BOM `﻿`, separador `;` y `sep=;` — idéntico a `excel-template.ts` de la Web.
- Guardar: `MediaStore.Downloads` (Android 10+) o carpeta de la app (8–9). Compartir: `FileProvider` +
  `Intent.ACTION_SEND` (Share Sheet nativo) con `shareTitle`/`dialogTitle` del contrato.

### 2.3 Otras
- Conectividad: `ConnectivityManager.NetworkCallback` (sin dependencias) → dispara sync; `WorkManager`
  para segundo plano y reintentos con backoff.
- `device_id`: UUID v4 generado una vez y guardado en `SecureStore` (no se usa ANDROID_ID: privacidad).
- `dni_hash`: el HMAC oficial usa `DOCUMENT_HMAC_KEY`, que **nunca** estará en el móvil. La app guarda
  localmente el DNI cifrado + SHA-256 local (solo para búsquedas en el teléfono) + últimos 4, y envía el DNI
  por TLS dentro del sobre de sync para que el Worker calcule el `dni_hash` real.

---

## 3. Esquema SQLite local (espejo de `CONTRATO_WEB_A_MOVIL.md`)

Columnas de sincronización comunes a toda tabla capturable (§3.2): `local_uuid`, `device_id`,
`id_operador`, `captured_at`, `synced_at`, `sync_status ∈ pending|synced|conflict|error`, `version_lock`.

| Tabla local | Origen / espejo | Columnas clave |
| :--- | :--- | :--- |
| `cached_sections` | `GET /academics/sections` | `id, tenant_id, anio_lectivo_id, nivel, grado, seccion, aforo_maximo, tutor_id, tutor_nombre, matriculados_activos, refreshed_at` |
| `cached_students` | `GET /academics/enrollments` | `matricula_id (PK), tenant_id, estudiante_id, seccion_id, anio_lectivo_id, nivel, grado, seccion, nombres, apellido_paterno, apellido_materno, tipo_documento, documento_ultimos4, codigo_siagie, foto_url, estado_matricula, estado_asistencia, estado_motivo, carne_activo, refreshed_at` |
| `cached_credentials` | enrollments (`codigo_qr_token`, `carne_activo`) | `token_hash (PK, SHA-256 del token: el token en claro no se guarda), tenant_id, estamento, persona_id, matricula_id, titular, detalle, estado ∈ ACTIVA|REVOKED|EXPIRED|INACTIVE, refreshed_at` |
| `cached_grades` | `GET /grades/sheet` | `id, tenant_id, matricula_id, evaluacion_id, evaluacion_nombre, curso_id, curso_nombre, periodo_id, periodo_nombre, nota_vigesimal, nota_literal, publicada, version_lock, updated_at` |
| `flujo_puerta` | §2.2 (propuesto) | `local_uuid (PK), id (server), tenant_id, tipo_persona ∈ EST|ADM|PRA|EXTERNO, persona_id, titular, detalle, tipo_evento ∈ INGRESO|SALIDA, metodo_verificacion ∈ QR|DNI_RENIEC|DNI_OFFLINE|MANUAL, fecha, hora_registro, puerta, device_id, operador_id, captured_at, synced_at, sync_status` |
| `visitantes_externos` | §2.2 (propuesto) | `local_uuid (PK), tenant_id, flujo_puerta_local_uuid, dni_cifrado, dni_hash_local, dni_ultimos4, nombres_completos, motivo_visita, persona_autoriza, area_destino, estado_verificacion ∈ VERIFICADO_RENIEC|PENDIENTE_OFFLINE|VERIFICACION_FALLIDA|MANUAL, hora_ingreso, hora_salida, operador_id, captured_at, synced_at, sync_status` |
| `asistencias_alumnos` | §2.3 (real) | `local_uuid (PK), server_id, tenant_id, matricula_id, fecha, hora_registro, estado (5 valores), origen (3 valores), justificada, observacion, updated_at, captured_at, synced_at, sync_status` · índice único `(matricula_id, fecha)` como en D1 |
| `observaciones_estudiantes` | §5.2 (propuesto) | `local_uuid (PK), id (server), tenant_id, estudiante_id, matricula_id, autor_id, autor_rol, autor_nombre, categoria (6), severidad (4), comentario, visible_apoderado, created_at, synced_at, sync_status` |
| `local_audit_logs` | §4.2 (propuesto) | `local_uuid (PK), tenant_id, usuario_id, rol_activo, device_id, modulo, accion, tabla_afectada, registro_id, payload_anterior, payload_nuevo, captured_at, synced_at, sync_status` |
| `sync_queue` | §3.2 sobre estándar | `local_uuid (PK), tenant_id, entity_type ∈ GATE_EVENT|ATTENDANCE|VISITOR|STUDENT_OBSERVATION|AUDIT_LOG|STUDENT_STATUS|JUSTIFICATION, device_id, id_operador, captured_at, synced_at, sync_status, version_lock, payload (JSON **cifrado**), attempts, last_error, server_record` |
| `sync_meta` | interno | `key (PK), value` — `last_pull_at`, `legacy_queue_migrated` |

**Purga (§3.4):** solo `sync_queue` con `sync_status='synced' AND synced_at < now-7d`. Nunca `pending|conflict|error`.

---

## 4. Matriz RBAC aplicada en la app (§1.3)

| Rol(es) | Módulos visibles en Inicio |
| :--- | :--- |
| `PORTERIA` | **Kiosco de Puerta** (QR + visitantes DNI + historial del día). Nada más. |
| `AUXILIAR` | Puerta/QR, Asistencia por Nivel/Grado/Sección, Alumnos (expediente + estado + observaciones), Reportes. Sin edición de notas. |
| `DOCENTE`, `DOCENTE_CONTRATADO`, `TUTOR_AULA` | Asistencia de aula y Alumnos **solo de su carga** (el servidor ya filtra `sections`/`enrollments` por `carga_lectiva`/`tutor_id`), notas en lectura, observaciones. `DOCENTE` puede escanear (rol aceptado por `/scan`). |
| `PRACTICANTE` | Horas SSU: check-in y "mis prácticas". |
| `APODERADO`, `ESTUDIANTE` | Mis hijos / mi matrícula: carné, asistencia, notas publicadas, observaciones `visible_apoderado = 1`. |
| `SUPERADMIN`, `DIRECTIVO`, `COORDINADOR_ACADEMICO`, `SECRETARIA` | Todo lo anterior según permisos; `SECRETARIA` y `DIRECTIVO` pueden cambiar matrícula a `RETIRADO`/`TRASLADADO` (endpoint real). |

Con varios roles, el usuario elige el **rol activo** y la app envía `X-Active-Role` en cada petición.

---

## 5. Estrategia ante contratos `[PENDIENTE EN WEB]`

| Contrato | Comportamiento hoy en la app |
| :--- | :--- |
| `POST /sync/push` | Se intenta primero. Si responde **404/405**, se usa el *fallback real*: `ATTENDANCE` → `/attendance/sync-batch`; `JUSTIFICATION` → `PATCH /attendance/:id/justify`; `STUDENT_STATUS` (retiro/traslado) → `PATCH /academics/enrollments/:id/status`. `GATE_EVENT`, `VISITOR`, `STUDENT_OBSERVATION`, `AUDIT_LOG` **se conservan `pending`** con aviso "esperando endpoint web" (nunca se descartan). |
| `GET /sync/pull` | Si 404 → `GET /academics/sections` + `GET /academics/enrollments` (padrón + tokens QR activos). |
| `GET /gate/dni-lookup/:dni` | Si 404/502/sin red → registro `PENDIENTE_OFFLINE` (igual que sin conexión). |
| `GET/POST /students/:id/observations` | Lectura: si 404 se muestran las locales. Escritura: local-first + cola. |
| `refreshToken` en el cuerpo con `X-Client-Platform: mobile` | La app ya envía el header; si el cuerpo trae `refreshToken`, se adopta en el jar cifrado. Mientras tanto funciona la cookie `HttpOnly` (OkHttp no aplica `SameSite`). |

---

## 6. Cronograma por sprint

| Sprint | Bloque | Entregable | Criterio de aceptación |
| :---: | :--- | :--- | :--- |
| S1 | **1. Red, Auth, RBAC** | Headers `X-Client-Platform`/`X-Tenant-Id`/`X-Active-Role`; rol activo; matriz `Rbac`; Inicio filtrado por rol; auditoría de login/unlock/logout. | `PORTERIA` solo ve Puerta; 401 renueva y reintenta una vez. |
| S1 | **2. Local-First + Sync** | Room (`PagpaDatabase`), `DeviceIdentity`, `SyncEngine` (push 200, fallback, pull, purga 7d), `ConnectivityObserver`, `SyncWorker`, barra "Sincronizar ahora" con pendientes. Migración de la cola cifrada antigua. | Modo avión: nada falla; al volver la red se envía; nunca se borra un `pending`. |
| S2 | **3. Flujo de Puerta** | `GateRepository` (INGRESO/SALIDA, validación local de credencial, `flujo_puerta` + asistencia para EST), visitantes con `DniLookupApi`, historial del día. | Feedback < 150 ms (validación local antes de red); cero API keys de RENIEC. |
| S2 | **4. Asistencia Académica** | Filtros Nivel→Grado→Sección, búsqueda por apellido/DNI(4)/SIAGIE, marcado rápido 5 estados, edición; `StudentStatusRules` + transacción atómica + cola. | Editar asistencia actualiza `estado_asistencia` e historial en la misma transacción. |
| S3 | **5. Expediente** | Pestañas Datos y Estado / Calificaciones / Observaciones; formulario de observación local-first. | Familia solo ve `publicada = 1` y `visible_apoderado = 1`. |
| S3 | **6. Auditoría + Exportación** | `AuditLogger`, `XlsxWriter`, `CsvWriter`, 3 reportes con 4 filas de encabezado UNSCH, Guardar/Compartir. | Archivo abre en Excel/LibreOffice; `EXPORT_REPORT` en `local_audit_logs`. |
| S4 | Endurecimiento | Pruebas instrumentadas, prueba en kiosco físico, accesibilidad, integración con endpoints web cuando se publiquen. | Checklist §8 del contrato en verde. |

## 7. Pendientes que dependen del equipo Web
1. Publicar `POST /sync/push`, `GET /sync/pull`, `GET /gate/dni-lookup/:dni`, `/students/:id/observations` y
   las tablas `flujo_puerta`, `visitantes_externos`, `observaciones_estudiantes`, campo `estado_asistencia`.
2. Aceptar `X-Client-Platform` (y devolver `refreshToken` en el cuerpo) en `/auth/login` y `/auth/refresh-token`.
3. Definir el código modular por tenant en `/auth/me` (hoy la app lo muestra vacío en el encabezado de reportes
   si el backend no lo envía).
