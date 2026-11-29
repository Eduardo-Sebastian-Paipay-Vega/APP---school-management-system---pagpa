# CONTRATO_WEB_A_MOVIL.md — Fuente Única de Verdad (Single Source of Truth)

**Sistema:** Sistema de Gestión Escolar — Planteles de Aplicación "Guamán Poma de Ayala" (UNSCH) (`PAGPA`)  
**Plataforma Web / Cloud Auditada:** Cloudflare Workers (`sms-web` + `sms-api`), D1 (`sms-core` + `sms-audit`), KV (`CACHE`), R2 (`PRIVATE_BUCKET`, `PUBLIC_BUCKET`, `BACKUP_BUCKET`), Durable Objects (`AuthGuard`, `NotificationHub`), Queues (`sms-mail`, `sms-jobs`), Workflows (`LibretasWorkflow`, `SiagieExportWorkflow`, `BackupWorkflow`).  
**Fecha de Auditoría:** 2026-11-28  
**Regla de Simetría:** Todo contrato ya implementado en producción/código se documenta con sus rutas, tablas y columnas reales verificadas. Todo requerimiento móvil que aún no existe en la Web se marca explícitamente como **`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`** con su esquema exacto para garantizar paridad 1:1.

---

## 1. Arquitectura de Autenticación, Niveles de Acceso y Seguridad (Web & Cloudflare)

### 1.1 Flujo de Autenticación, Sesiones y Tokens (Verificado en `backend/src/worker/auth/`)
- **Resolución de Tenant (Plantel):**
  - El login (`POST /api/v1/auth/login`) acepta `codigoModular` (opcional, máx. 10 chars) e `identifier` (username, email o DNI de 8 dígitos).
  - Si se omite `codigoModular`, `resolveTenantSilencioso()` resuelve la institución por `username`, `email` o `documento_hash` (HMAC-SHA256 con `DOCUMENT_HMAC_KEY`).
- **Emisión de Tokens (`tokens.ts`):**
  - **Access Token:** JWT `HS256` (`jose`), `iss: "sms-core"`, `aud: "sms-web"`, TTL **15 minutos** (`ACCESS_TTL_SECONDS = 900`).
    - Claims obligatorios: `sub` (UUID usuario), `tenant_id` (UUID), `sid` (UUID sesión), `jti` (UUID token), `version` (`auth_version` entero $\ge 1$).
  - **Refresh Token:** JWT `HS256`, `iss: "sms-core"`, `aud: "sms-refresh"`, TTL **7 días**.
    - En Web se entrega en cookie `HttpOnly`, `Secure` (en staging/prod), `SameSite=Strict`, `Path=/api/v1/auth`.
    - **Nota para Móvil `[PENDIENTE EN WEB - CONTRATO PROPUESTO]`:** Para clientes móviles nativos sin soporte de cookies `SameSite=Strict`, el endpoint `POST /api/v1/auth/login` y `POST /api/v1/auth/refresh-token` deben soportar opcionalmente el header `X-Client-Platform: mobile` para devolver `refreshToken` en el cuerpo JSON `data` (almacenado en Keychain/EncryptedSharedPreferences) además o en lugar de la cookie.
- **Validación de Sesión en Cada Petición (`middleware.ts` + `auth-repo.ts`):**
  - `authenticateJwt` exige `Authorization: Bearer <accessToken>`.
  - Verifica `sesiones_usuario` en D1 (`sms-core`): sesión no revocada (`revocada_en IS NULL`), no expirada (`expira_en > now`), `access_jti = claims.jti`, `version_auth = claims.version`, e inactividad máxima de **30 minutos** (`IDLE_MS = 1800000` sobre `ultima_actividad_en`).
  - **Rotación y Detección de Reuso:** `POST /api/v1/auth/refresh-token` rota el `refresh_hash` y `jti`. Si se presenta un refresh token ya rotado, revoca toda la familia de sesión (`revokeFamily`) y audita `REFRESH_REUSE`.
  - **Cabeceras de Contexto:**
    - `x-tenant-id`: Si se envía, debe coincidir exactamente con `user.tenantId` (si difiere, responde `403 TENANT_MISMATCH`).
    - `x-active-role`: Opcional. Si el usuario tiene múltiples roles, restringe `user.roles` y `user.permissions` al rol activo seleccionado para la petición.
- **Protección contra Fuerza Bruta:**
  - Durable Object `AuthGuard` (`backend/src/worker/do/auth-guard.ts`): límite de **5 intentos fallidos por ventana de 900 s** por clave `login:id:<tenant>:<hash(identifier)>` y `login:ip:<tenant>:<hash(ip)>`. Excederlo responde `429 RATE_LIMITED`.

### 1.2 Seguridad en Cloudflare (`wrangler.jsonc`, `security/`, `frontend/worker/index.ts`)
1. **Aislamiento de API (`sms-web` -> `sms-api`):**
   - `sms-api` tiene `workers_dev: false`, `preview_urls: false`, `routes: []`. En producción web, solo es accesible vía Service Binding `API` desde `sms-web` (`pagpa.org`).
   - **Nota para Móvil `[PENDIENTE EN WEB - CONTRATO PROPUESTO]`:** Para que la App Móvil consuma `sms-api`, debe apuntar a `https://pagpa.org/api/v1/*` (que `sms-web` proxea por Service Binding a `sms-api`) o habilitar un custom domain dedicado (ej. `api.pagpa.org`) con CORS/Origin policy adaptada para clientes nativos sin cabecera `Origin` de navegador.
2. **Cloudflare Turnstile (`security/turnstile.ts`):**
   - Exigido (`TURNSTILE_REQUIRED = "1"`) en: `POST /auth/login`, `POST /auth/forgot-password`, `POST /auth/reset-password`, `POST /auth/activate`, `POST /guardians/activate`, `POST /public/mesa-partes/submit`.
   - **Nota para Móvil `[PENDIENTE EN WEB - CONTRATO PROPUESTO]`:** La App Móvil debe integrar Turnstile vía WebView invisible/embebido contra `pagpa.org` o usar un header de atestación móvil firmado / bypass controlado por secreto de app si se habilita en `requireTurnstile`.
3. **Cloudflare Zero Trust Access (`security/access-jwt.ts`):**
   - Protege exclusivamente el plano de control multi-tenant `/api/v1/ops/*` mediante el header `Cf-Access-Jwt-Assertion` validado contra `https://pagpa-unsch.cloudflareaccess.com/cdn-cgi/access/certs`. La App Móvil **no** consume `/api/v1/ops/*`.
4. **Restricción de Acceso Web por Roles:**
   - **Frontend:** `frontend/modules/intranet/config/navigation.config.ts` y `sidebar.config.ts` filtran menús y vistas por `allowedRoles` (ej. `PORTERIA` solo ve `squad2-kiosco-porteria-standalone` y su hub operativo).
   - **Backend:** Middlewares `requireRoles([...])`, `requirePermission('...')` y `privacy-scope.ts` (`resolveVisionScope`: `INSTITUTIONAL` | `AUXILIAR` | `PORTERIA` | `TEACHER` | `GUARDIAN` | `STUDENT`).

### 1.3 Matriz Exacta de Niveles de Acceso y Roles (RBAC)

Roles reales sembrados en `roles` (`database/d1/migrations/core/0004_catalogos.sql`):

| Perfil / Nivel Solicitado | Códigos de Rol en BD (`roles.codigo`) | Ámbito de Visión (`VisionScope`) | Permisos / Módulos Permitidos (Web & Móvil) | Restricciones Estrictas |
| :--- | :--- | :--- | :--- | :--- |
| **Administración / Dirección** | `SUPERADMIN`, `DIRECTIVO`, `COORDINADOR_ACADEMICO`, `SECRETARIA` | `INSTITUTIONAL` | Acceso total institucional (según rol): usuarios (`users:*`), roles (`roles:*`), configuración (`school:*`), matrículas (`academics`), carnés (`credentials`), asistencia (`attendance:*`), notas (`grades:*`), analítica (`analytics`), documentos (`documents`), auditoría (`audit:read`, `audit:export`). | Solo `SUPERADMIN` puede editar email de acceso o cuentas `SUPERADMIN`. `SECRETARIA` no aprueba escalas ni modifica config de `sedes`. |
| **Auxiliar de Educación** | `AUXILIAR` | `AUXILIAR` | Consulta de todas las secciones/alumnos (`academics`), emisión/consulta de carnés (`credentials`, `attendance/qr/issue`), escaneo QR (`attendance/scan`, `sync-batch`), lectura y justificación/edición de asistencia (`attendance/records`, `PATCH /attendance/:id/justify`), reportes de deserción/calor (`analytics`). | **Sin acceso** a edición de notas (`grades:edit`), configuración de año escolar, roles RBAC ni plano `ops`. |
| **Portería / Control de Puerta (Operador QR)** | `PORTERIA` | `PORTERIA` | **Exclusivamente** Kiosco de Portería: escaneo QR (`POST /attendance/scan`), sincronización offline (`POST /attendance/sync-batch`), y `[PROPUESTO]` flujo de visitantes/externos + consulta DNI RENIEC. | **Bloqueado** para ver notas, ficha 360°, matrículas detalladas, auditoría, usuarios o editar asistencia académica en aula. |
| **Docente / Practicante** | `DOCENTE`, `DOCENTE_CONTRATADO`, `TUTOR_AULA`, `PRACTICANTE` | `TEACHER` (para docentes/tutores) / `OTHER` (para `PRACTICANTE`) | **Docentes/Tutores:** Solo sus secciones/cursos asignados en `carga_lectiva` o `grados_secciones.tutor_id` (`privacy-scope.ts`): planilla de notas (`grades`), evaluaciones, actividades, asistencia de su aula, citas, radar 360° de sus alumnos. **Practicante:** Check-in de horas SSU (`POST /attendance/internships/check-in`) y consulta de sus propias prácticas (`GET /attendance/internships`). | `TEACHER` no puede leer ni escribir secciones/alumnos fuera de su `carga_lectiva` o tutoría (`403 ACCESS_DENIED`). `PRACTICANTE` no accede a notas ni padrón. |
| **Padre de Familia / Apoderado** | `APODERADO` | `GUARDIAN` | Solo lectura de sus hijos vinculados en `apoderados_estudiantes` (`activo = 1 AND confirmado_en IS NOT NULL`) **y** con consentimiento Ley 29733 vigente (`consentimientos_datos.revocado_en IS NULL`): notas publicadas, asistencia, carné QR del hijo, solicitar justificación (`POST /attendance/:id/request-justification` en 48h/3d), citas y solicitud de certificados. | Bloqueado si revoca consentimiento (`DELETE /guardians/consent`). Sin acceso a Ficha 360° ni datos de otros alumnos. |
| **Alumno** | `ESTUDIANTE` | `STUDENT` | Solo lectura de su propia matrícula (`GET /academics/enrollments/me`), su carné QR (`GET /attendance/qr/:studentId`), su asistencia, sus notas publicadas y actividades de su sección. | Sin acceso a datos de terceros ni a Ficha 360°. |

---

## 2. Separación Crítica: "Flujo de Puerta" vs. "Asistencia Académica del Alumno"

### 2.1 Estado Actual Auditado en Web / D1
1. **`accesos_credencial` (Solo Personal `ADM` y Practicantes `PRA`):**
   - Registra eventos de ingreso por portería (`id, tenant_id, credencial_id, persona_id, estamento, fecha, hora_registro, origen, registrado_por, created_at`).
2. **`asistencias_alumnos` (Asistencia Diaria del Alumno):**
   - Tiene restricción **`UNIQUE (matricula_id, fecha)`**.
   - Actualmente `POST /api/v1/attendance/scan` (para `EST`) inserta o sobreescribe directamente `asistencias_alumnos` con `origen = 'KIOSCO_PORTERIA'` y `estado = 'PRESENTE' | 'TARDANZA_INJUSTIFICADA'` (según `horaLimitePuntual`, default `'08:00:00'`).
   - **Brecha detectada:** No existe separación entre el evento físico de puerta (múltiples entradas/salidas al día) y el estado académico diario; no existe registro de `SALIDA` de alumnos; no existe tabla/flujo de visitantes externos ni integración RENIEC.
3. **Estado de Matrícula (`matriculas.estado`):**
   - Actualmente restringido a `('REGULAR', 'EXTEMPORANEA', 'RETIRADO', 'TRASLADADO')`. No existe aún un campo de estado conductual/asistencia (`tardanza_reiterada`, `falta_injustificada`, `justificado`, `suspendido`).

### 2.2 Flujo A — Control de Acceso / Flujo de Puerta (`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`)
Aplica **todos los días a todas las personas** (alumnos, docentes, practicantes, administrativos y visitantes externos). Es un log cronológico de eventos físicos (append-only, no destructivo).

- **Tabla propuesta `flujo_puerta` (en `sms-core`):**
  ```sql
  CREATE TABLE IF NOT EXISTS flujo_puerta (
    id TEXT PRIMARY KEY,
    local_uuid TEXT NOT NULL,
    tenant_id TEXT NOT NULL,
    tipo_persona TEXT NOT NULL CHECK (tipo_persona IN ('EST', 'ADM', 'PRA', 'EXTERNO')),
    persona_id TEXT, -- NULL si es EXTERNO no registrado en personas
    tipo_evento TEXT NOT NULL CHECK (tipo_evento IN ('INGRESO', 'SALIDA')),
    metodo_verificacion TEXT NOT NULL CHECK (metodo_verificacion IN ('QR', 'DNI_RENIEC', 'DNI_OFFLINE', 'MANUAL')),
    fecha TEXT NOT NULL, -- YYYY-MM-DD
    hora_registro TEXT NOT NULL, -- HH:MM:SS
    puerta TEXT NOT NULL DEFAULT 'PRINCIPAL',
    device_id TEXT NOT NULL,
    operador_id TEXT NOT NULL,
    captured_at TEXT NOT NULL,
    synced_at TEXT,
    FOREIGN KEY (tenant_id) REFERENCES instituciones(id) ON DELETE RESTRICT,
    UNIQUE (tenant_id, local_uuid)
  );
  ```
- **Tabla propuesta `visitantes_externos` (para externos sin QR):**
  ```sql
  CREATE TABLE IF NOT EXISTS visitantes_externos (
    id TEXT PRIMARY KEY,
    local_uuid TEXT NOT NULL,
    tenant_id TEXT NOT NULL,
    flujo_puerta_id TEXT NOT NULL,
    dni_hash TEXT NOT NULL,
    dni_ultimos4 TEXT NOT NULL,
    nombres_completos TEXT NOT NULL,
    motivo_visita TEXT NOT NULL,
    persona_autoriza_id TEXT,
    area_destino TEXT,
    estado_verificacion TEXT NOT NULL CHECK (estado_verificacion IN ('VERIFICADO_RENIEC', 'PENDIENTE_OFFLINE', 'VERIFICACION_FALLIDA', 'MANUAL')),
    hora_ingreso TEXT NOT NULL,
    hora_salida TEXT,
    operador_id TEXT NOT NULL,
    captured_at TEXT NOT NULL,
    synced_at TEXT,
    UNIQUE (tenant_id, local_uuid)
  );
  ```
- **Regla de Negocio para Externos:**
  - Si hay conexión: el móvil consulta el proxy backend `GET /api/v1/gate/dni-lookup/:dni` (ver Sección 7), muestra los datos verificados de RENIEC y registra ingreso + motivo + autorización.
  - Si está offline: el móvil guarda el DNI cifrado localmente (solo envía `dni_hash` + `dni_ultimos4` o DNI para verificación diferida en backend al sincronizar) con `estado_verificacion = 'PENDIENTE_OFFLINE'`, y el backend resuelve contra RENIEC durante el `sync/push`.

### 2.3 Flujo B — Asistencia Académica de Alumnos y Estado del Alumno
- **Tabla real `asistencias_alumnos`:**
  - Columnas: `id, matricula_id, fecha, hora_registro, estado ('PRESENTE' | 'TARDANZA_JUSTIFICADA' | 'TARDANZA_INJUSTIFICADA' | 'FALTA_JUSTIFICADA' | 'FALTA_INJUSTIFICADA'), origen ('KIOSCO_PORTERIA' | 'AULA_DOCENTE' | 'REGULARIZACION_MANUAL'), justificada (0|1), observacion, created_at, tenant_id`.
- **Operación por Rol Auxiliar (`AUXILIAR`) y Docente (`DOCENTE`, `TUTOR_AULA`):**
  - Vista de alumnos filtrable por `nivel` (`INICIAL`, `PRIMARIA`, `SECUNDARIA`), `grado` (1–6), `seccion` (`grados_secciones`).
- **Vinculación con Estado del Alumno (`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`):**
  - Se propone añadir a `matriculas` (o tabla `estado_academico_alumno`) el campo `estado_asistencia` con valores:
    `activo` | `tardanza_reiterada` | `falta_injustificada` | `justificado` | `trasladado` | `suspendido`.
  - **Regla de Transición Automática/Persistente:**
    - Al registrar o editar una asistencia en `asistencias_alumnos`:
      1. Si `matriculas.estado` es `'TRASLADADO'` o `'RETIRADO'`, el alumno permanece en `trasladado` (no modificable por asistencia).
      2. Si se registra `FALTA_INJUSTIFICADA` $\ge 1$ en el día o acumulado crítico, el estado se vincula a `falta_injustificada` (o `tardanza_reiterada` si acumula $\ge 3$ tardanzas injustificadas en el mes/periodo, alineado con `risk-dropout` de `analytics.ts`).
      3. Al ejecutar `PATCH /api/v1/attendance/:id/justify` (`TARDANZA_JUSTIFICADA`, `FALTA_JUSTIFICADA`, `PRESENTE`), el estado del alumno se actualiza a `justificado` o `activo` según corresponda, registrando el historial `antes` / `después` en `logs_auditoria`.

---

## 3. Protocolo Local-First y Sincronización Bidireccional (Offline -> Cloud)

### 3.1 Implementación Actual en Web (`kiosk-offline-queue.ts` + `POST /api/v1/attendance/sync-batch`)
- **Almacenamiento Web:** IndexedDB `gpa_unsch_kiosco_db` (store `offline_scans`, keyPath `localId`) con fallback a `localStorage` (`sms_porteria_offline_queue_v2`).
- **Endpoint actual:** `POST /api/v1/attendance/sync-batch` recibe `{ registros: [...] }` (máx. 500 por lote, procesados en bloques `SYNC_CHUNK = 60` en D1). Idempotente por `(matricula_id, fecha)` para alumnos y `(tenant_id, credencial_id, fecha, hora_registro, 'SINCRONIZACION_OFFLINE')` para `ADM`/`PRA`.

### 3.2 Contrato Estándar Local-First para Móvil (`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`)
Toda entidad capturada offline en la App Móvil (SQLite local) debe incluir obligatoriamente este sobre de metadatos antes de subir a la nube:

```json
{
  "local_uuid": "550e8400-e29b-41d4-a716-446655440000",
  "device_id": "android-kiosco-puerta-01",
  "id_operador": "uuid-del-usuario-autenticado",
  "captured_at": "2026-11-28T13:15:42.120Z",
  "synced_at": null,
  "sync_status": "pending",
  "version_lock": 1,
  "entity_type": "GATE_EVENT | ATTENDANCE | VISITOR | STUDENT_OBSERVATION | AUDIT_LOG",
  "payload": {}
}
```

| Campo | Tipo | Regla |
| :--- | :--- | :--- |
| `local_uuid` | `UUID v4` | Generado en el dispositivo en el momento exacto del evento. Llave de idempotencia en el servidor. |
| `device_id` | `string` | Identificador único persistente de la instalación del dispositivo móvil. |
| `id_operador` | `UUID` | `user.id` del operador autenticado localmente. |
| `captured_at` | `ISO-8601 UTC` | Timestamp exacto del reloj del dispositivo al capturar offline. |
| `synced_at` | `ISO-8601 UTC \| null` | Asignado por el servidor Cloudflare Worker al confirmar persistencia en D1. |
| `sync_status` | `enum` | `'pending'` \| `'synced'` \| `'conflict'` \| `'error'` |

### 3.3 Endpoints Bidireccionales Propuestos (`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`)
1. **`POST /api/v1/sync/push`:**
   - Recibe `{ device_id, batch: SyncEnvelope[] }` (máx. 200 registros por petición).
   - Procesa en orden cronológico por `captured_at` e inserta de forma idempotente por `local_uuid`.
   - Devuelve por cada `local_uuid`: `{ local_uuid, sync_status: 'synced' | 'conflict' | 'error', synced_at, server_record?, error_code? }`.
2. **`GET /api/v1/sync/pull?since=<ISO-8601>&scope=<role_scope>`:**
   - Descarga deltas incrementales (catálogo de secciones, alumnos matriculados activos, carnés/credenciales activas y sus hashes/tokens QR, estados actualizados por Web, observaciones) desde el último `synced_at` conocido por el dispositivo.

### 3.4 Reglas de Resolución de Conflictos y Purga Segura
1. **Eventos de Puerta (`flujo_puerta`) y Logs de Auditoría (`logs_auditoria`):**
   - Son **append-only** e identificados por `local_uuid`. **Nunca generan conflicto**; si llegan tarde por reconexión, se insertan con su `captured_at` original y `synced_at` del servidor.
2. **Asistencia Académica (`asistencias_alumnos`) — Ej. Auxiliar edita en Web mientras móvil sube QR tardío:**
   - **Regla 1 (Protección de Regularización/Justificación):** Si el registro en la nube ya tiene `justificada = 1` o `origen = 'REGULARIZACION_MANUAL'` con `updated_at > captured_at`, la nube **gana** (`sync_status: 'conflict'`, `reason: 'SERVER_JUSTIFIED_OR_MANUAL_OVERRIDE'`). El móvil actualiza su copia local con `server_record` y conserva el evento QR en `flujo_puerta`.
   - **Regla 2 (Última escritura por timestamp):** Si ambos son automáticos, gana el evento con `captured_at` (o `hora_registro`) más reciente o el primer ingreso válido del día según regla de `KIOSCO_PORTERIA`.
3. **Purga / Limpieza Segura Local:**
   - **Prohibido** eliminar registros en estado `'pending'`, `'conflict'` o `'error'`.
   - Un registro con `sync_status = 'synced'` y `synced_at != null` puede purgarse de la cola de salida tras **7 días** (o al superar el umbral de almacenamiento local, manteniendo en caché de solo lectura los datos del día actual).

---

## 4. Auditoría de Logs y Trazabilidad Inmutable (Audit Trail)

### 4.1 Esquema Real Verificado en `sms-audit` (`database/d1/migrations/audit/0001_esquema.sql` y `audit-chain.ts`)
Tabla `logs_auditoria`:
- `id` (`INTEGER PRIMARY KEY AUTOINCREMENT`)
- `tenant_id` (`TEXT NOT NULL`)
- `usuario_id` (`TEXT`)
- `modulo` (`TEXT NOT NULL`)
- `accion` (`TEXT NOT NULL`)
- `tabla_afectada` (`TEXT`)
- `registro_id` (`TEXT`)
- `ip_origen` (`TEXT NOT NULL`)
- `user_agent` (`TEXT`)
- `request_id` (`TEXT`)
- `payload_anterior` (`TEXT` JSON válido — `old_value`)
- `payload_nuevo` (`TEXT` JSON válido — `new_value`)
- `hash_previo` (`TEXT`)
- `hash_registro` (`TEXT NOT NULL` — SHA-256 encadenado con índice único `ux_logs_auditoria_sucesor` por `(tenant_id, COALESCE(hash_previo, ''))`)
- `timestamp_utc` (`TEXT NOT NULL`)

En el servidor, todo cambio en `sms-core` escribe atómicamente una intención en `auditoria_pendiente` (transactional outbox) y `flushAuditOutbox()` la encadena en `sms-audit`. Si falla la auditoría en operaciones críticas como `LOGIN`, la operación falla cerrada (`fail-closed`).

### 4.2 Extensión Local-First para Móvil (`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`)
Todo evento crítico ejecutado en el móvil (online u offline) debe generar primero un registro en la tabla local `local_audit_logs` y sincronizarse vía `POST /api/v1/audit/sync-batch` (o dentro de `POST /api/v1/sync/push`):

| Evento Crítico Obligatorio | `accion` sugerida | Campos Clave en `payload_anterior` / `payload_nuevo` |
| :--- | :--- | :--- |
| Ingreso a la app | `MOBILE_LOGIN` / `SESSION_UNLOCK` | `usuario_id`, `rol_activo`, `device_id`, `ip_red`, `captured_at` |
| Salida de la app | `MOBILE_LOGOUT` | `usuario_id`, `rol_activo`, `device_id`, `captured_at` |
| Escaneo QR en puerta | `GATE_QR_SCAN` | `local_uuid`, `estamento`, `tipo_evento`, `persona_id`, `puerta` |
| Verificación DNI visitante | `GATE_VISITOR_DNI_CHECK` | `local_uuid`, `dni_ultimos4`, `estado_verificacion`, `motivo_visita` |
| Toma / edición de asistencia | `ATTENDANCE_RECORD` / `JUSTIFY_ATTENDANCE` | `payload_anterior` (`old_value`: estado/obs previo) y `payload_nuevo` (`new_value`: estado/obs nuevo) |
| Cambio de estado de alumno | `UPDATE_STUDENT_STATUS` | `payload_anterior` (`estado_anterior`), `payload_nuevo` (`estado_nuevo`, `motivo`) |
| Exportación de reportes | `EXPORT_REPORT` | `tipo_reporte`, `formato` (`xlsx`/`csv`/`pdf`), `filtros`, `cantidad_filas` |
| Eliminación / anulación de registro | `DELETE_RECORD` / `REVOKE_RECORD` | `payload_anterior` completo del registro afectado + `motivo` |

---

## 5. Gestión Integral del Alumno (Edición, Notas, Comentarios y Estado)

### 5.1 Tablas y Endpoints Reales Existentes
- **Datos personales y matrícula:**
  - `personas` (`id, tenant_id, tipo_documento, documento_cifrado, documento_hash, documento_ultimos4, nombres, apellido_paterno, apellido_materno, fecha_nacimiento, sexo, email, telefono, foto_url, codigo_siagie, activo`)
  - `matriculas` (`id, tenant_id, anio_lectivo_id, estudiante_id, seccion_id, estado, fecha_matricula, fecha_retiro, motivo_retiro`)
  - Endpoints: `GET /api/v1/academics/enrollments`, `POST /api/v1/academics/enrollments`, `PATCH /api/v1/academics/enrollments/:id/status`, `PATCH /api/v1/users/:id` (solo roles admin).
- **Calificaciones y Evaluaciones:**
  - `evaluaciones`, `calificaciones` (`nota_vigesimal` 0–20, `nota_literal` `AD|A|B|C`, `version_lock`, `publicada`), `conclusiones_descriptivas`.
  - Conversión dual CNEB (`grades.ts`): `>=18 -> AD (19)`, `>=14 -> A (16)`, `>=11 -> B (12)`, `<11 -> C (9)`.
  - Endpoints: `GET /api/v1/grades/sheet`, `PATCH /api/v1/grades/batch`, `POST /api/v1/grades/publish`, `GET /api/v1/grades/evaluations`.
  - Permisos: Docentes solo ven/editan sus cursos asignados (`carga_lectiva`); Apoderados/Alumnos solo ven notas con `publicada = 1` de sus vinculados/propios. Auxiliares y Portería **no** editan notas.
- **Ficha 360°:** `GET /api/v1/analytics/students/:studentId/360` (solo `INSTITUTIONAL`, `AUXILIAR` vía analytics `reports:read` y `TEACHER` sobre sus alumnos; bloqueado `403` para `GUARDIAN` y `STUDENT`).

### 5.2 Sistema de Comentarios / Observaciones / Incidencias (`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`)
Actualmente solo existe un campo de texto simple `asistencias_alumnos.observacion` por día. No existe un historial cronológico independiente de comentarios/incidencias del alumno.
- **Tabla propuesta `observaciones_estudiantes` (en `sms-core`):**
  ```sql
  CREATE TABLE IF NOT EXISTS observaciones_estudiantes (
    id TEXT PRIMARY KEY,
    local_uuid TEXT,
    tenant_id TEXT NOT NULL,
    estudiante_id TEXT NOT NULL,
    matricula_id TEXT,
    autor_id TEXT NOT NULL,
    autor_rol TEXT NOT NULL,
    categoria TEXT NOT NULL CHECK (categoria IN ('CONDUCTA', 'ASISTENCIA', 'ACADEMICO', 'SALUD', 'CITACION', 'OTRO')),
    severidad TEXT NOT NULL DEFAULT 'INFORMATIVO' CHECK (severidad IN ('INFORMATIVO', 'LEVE', 'MODERADO', 'GRAVE')),
    comentario TEXT NOT NULL,
    visible_apoderado INTEGER NOT NULL DEFAULT 0 CHECK (visible_apoderado IN (0, 1)),
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
    FOREIGN KEY (tenant_id, estudiante_id) REFERENCES personas(tenant_id, id),
    UNIQUE (tenant_id, local_uuid)
  );
  ```
- **Endpoints propuestos:**
  - `GET /api/v1/students/:studentId/observations` (ordenado `ORDER BY created_at DESC`; filtra `visible_apoderado = 1` para `APODERADO`/`ESTUDIANTE`).
  - `POST /api/v1/students/:studentId/observations` (roles: `SUPERADMIN`, `DIRECTIVO`, `COORDINADOR_ACADEMICO`, `AUXILIAR`, `DOCENTE`, `DOCENTE_CONTRATADO`, `TUTOR_AULA`).

---

## 6. Generación de Documentos, Exportación (Excel/CSV) y Compartir

### 6.1 Reportes y Exportaciones Existentes en Web
1. **Auditoría PDF:** `GET /api/v1/audit/export.pdf` (límite 2000 registros, `pdf-lib`, requiere permiso `audit:export`).
2. **Documentos Oficiales y Libretas PDF:** `POST /api/v1/documents/issue` (snapshot JSON + `hash_sha256` + `token_verificacion` QR) y `POST /api/v1/documents/libretas-batch` (Workflow `LibretasWorkflow`).
3. **Plantilla CSV de Notas:** `frontend/modules/squads/squad_3_calificaciones/utils/excel-template.ts` (formato CSV con `sep=;`, BOM UTF-8 `\uFEFF`, `#firma;<hmac>`).
4. **SIAGIE:** `POST /api/v1/portal/siagie/exports` (`NOTAS` | `ASISTENCIA`).

### 6.2 Especificación de Exportación Local en Móvil (`.xlsx` / `.csv`) y Share Sheet (`[PENDIENTE EN WEB - CONTRATO PROPUESTO]`)
- **Encabezado Institucional Obligatorio (Filas 1–4 de cada hoja):**
  - Fila 1: `PLANTELES DE APLICACIÓN "GUAMÁN POMA DE AYALA" — UNSCH`
  - Fila 2: `Código Modular: <codigo_modular> | Reporte: <Nombre del Reporte>`
  - Fila 3: `Filtros aplicados: <Fecha/Rango, Nivel, Grado, Sección> | Generado por: <usuario> (<rol>)`
  - Fila 4: `Fecha de exportación: <ISO-8601 local America/Lima> | Total registros: <N>`
- **Estructura de Columnas por Reporte:**
  1. **Reporte Diario de Flujo de Puerta (`flujo_puerta_<YYYYMMDD>.xlsx`):**
     - Columnas: `Fecha`, `Hora`, `Puerta`, `Tipo Evento (INGRESO/SALIDA)`, `Estamento (EST/ADM/PRA/EXTERNO)`, `Documento (Últimos 4)`, `Apellidos y Nombres`, `Grado/Sección o Cargo`, `Método (QR/DNI_RENIEC/DNI_OFFLINE)`, `Motivo Visita (si Externo)`, `Operador`, `Estado Sync`.
  2. **Reporte de Asistencia por Grado/Sección y Estado del Alumno (`asistencia_<nivel>_<grado><seccion>_<YYYYMMDD>.xlsx`):**
     - Columnas: `Código SIAGIE`, `Apellidos y Nombres`, `Nivel`, `Grado`, `Sección`, `Fecha`, `Hora Registro`, `Estado Asistencia`, `Origen`, `Justificada (SI/NO)`, `Estado Actual del Alumno`, `Observación`.
  3. **Reporte de Logs de Auditoría (`auditoria_<YYYYMMDD>.xlsx`):**
     - Columnas: `ID`, `Fecha/Hora UTC`, `Módulo`, `Acción`, `Tabla`, `ID Registro`, `Usuario ID`, `IP/Dispositivo`, `Valor Anterior`, `Valor Nuevo`, `Hash SHA-256`.
- **Metadatos para Guardar en Dispositivo y Share Sheet Nativo:**
  - `filename`: `<tipo>_<YYYYMMDD_HHmm>.xlsx` (o `.csv` con BOM UTF-8 + `;`).
  - `mimeType`: `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` (`.xlsx`) o `text/csv;charset=utf-8` (`.csv`).
  - `shareTitle`: `"Reporte PAGPA UNSCH — <Título>"`, `dialogTitle`: `"Compartir reporte institucional"`.
  - **Regla de Auditoría:** Toda exportación/compartido en móvil debe registrar el evento `EXPORT_REPORT` en `local_audit_logs`.

---

## 7. Contratos de API (Endpoints, Payloads JSON y Códigos de Error)

### 7.1 Envoltorios Canónicos y Errores (`backend/src/worker/http.ts` & `core/respond.ts`)
- **Éxito:** `{ "success": true, "data": <T>, "timestamp": "ISO-8601" }`
- **Error:** `{ "success": false, "error": { "code": "<ERROR_CODE>", "message": "<Mensaje legible>" }, "timestamp": "ISO-8601" }`
- **Códigos HTTP comunes:** `400 VALIDATION_FAILED`, `401 UNAUTHENTICATED`, `403 ACCESS_DENIED` / `TENANT_MISMATCH` / `TURNSTILE_FAILED`, `404 *_NOT_FOUND`, `409 CONCURRENT_UPDATE` / `CAPACITY_EXCEEDED` / `CREDENTIAL_REVOKED`, `429 RATE_LIMITED`, `500 INTERNAL_ERROR`, `503 AUTH_UNAVAILABLE`.
- **Headers requeridos en rutas autenticadas:** `Authorization: Bearer <accessToken>`, `Content-Type: application/json`, opcionales `X-Tenant-Id: <uuid>`, `X-Active-Role: <ROL_CODIGO>`.

### 7.2 Inventario de Endpoints Reales Verificados en `backend/src/worker/`

| Módulo | Método y Ruta | Roles / Permisos | Descripción |
| :--- | :--- | :--- | :--- |
| **Health** | `GET /api/v1/health` | Público | Estado de `DB`, `AUDIT_DB`, `CACHE`, `PRIVATE_BUCKET`. |
| **Auth** | `POST /api/v1/auth/login` | Público + Turnstile | Login (`{ codigoModular?, identifier, password }`) -> `{ user, accessToken, expiresIn: 900 }`. |
| **Auth** | `POST /api/v1/auth/refresh-token` | Cookie `refreshToken` | Rota sesión y emite nuevo `accessToken`. |
| **Auth** | `POST /api/v1/auth/forgot-password` | Público + Turnstile | Solicita enlace de recuperación. |
| **Auth** | `POST /api/v1/auth/reset-password` | Público + Turnstile | Consume token de recuperación. |
| **Auth** | `POST /api/v1/auth/activate` | Público + Turnstile | Activa cuenta con enlace de invitación. |
| **Auth** | `GET /api/v1/auth/me` | JWT | Devuelve `{ user }` con roles y permisos activos. |
| **Auth** | `POST /api/v1/auth/logout` | JWT | Revoca sesión en D1 y `NotificationHub` DO. |
| **Users** | `GET /api/v1/users/me`, `PATCH /me`, `PATCH /me/preferences`, `POST /me/change-password` | JWT | Perfil propio, preferencias y cambio de clave. |
| **Users** | `GET /api/v1/users`, `POST /`, `PATCH /:id`, `POST /:id/deactivate`, `POST /:id/reactivate`, `PUT /:id/roles`, `POST /:id/document` | `users:read/manage/assign-roles/unmask` | Gestión de usuarios, roles y desenmascaramiento auditado de DNI. |
| **Users** | `GET /api/v1/users/roles`, `GET /permissions`, `PUT /roles/:id/permissions` | `roles:read/manage` | Matriz RBAC por tenant. |
| **Academics** | `GET /api/v1/academics/sections`, `PATCH /sections/:id/tutor` | JWT / Admin-Coord-Sec | Secciones con aforo, vacantes y tutor. |
| **Academics** | `GET /api/v1/academics/enrollments/me`, `GET /enrollments`, `POST /enrollments`, `PATCH /enrollments/:id/status`, `POST /enrollments/import-siagie` | JWT / Admin-Sec | Matrículas, nómina SIAGIE y cambios de estado (`REGULAR`, `EXTEMPORANEA`, `RETIRADO`, `TRASLADADO`). |
| **Attendance** | `POST /api/v1/attendance/qr/issue`, `GET /qr/:studentId` | Admin-Sec-Aux / Propietario | Emisión y lectura de carné escolar QR (`EST`). |
| **Attendance** | `POST /api/v1/attendance/scan` | `SUPERADMIN`, `DIRECTIVO`, `SECRETARIA`, `PORTERIA`, `AUXILIAR`, `DOCENTE` | Escaneo QR (`{ codigoQrToken, fecha?, horaRegistro?, horaLimitePuntual? }`). |
| **Attendance** | `POST /api/v1/attendance/sync-batch` | Mismos roles de `/scan` | Sincronización batch offline (`{ registros: [...] }`, máx. 500). |
| **Attendance** | `PATCH /api/v1/attendance/:id/justify` | `SUPERADMIN`, `DIRECTIVO`, `AUXILIAR`, `TUTOR_AULA`, `SECRETARIA` | Justificar asistencia (`{ estado, observacion }`). |
| **Attendance** | `POST /api/v1/attendance/:id/request-justification` | `APODERADO` y staff | Solicitud de justificación (plazo 48h/3d). |
| **Attendance** | `GET /api/v1/attendance/records` | JWT (scoped por rol) | Lista registros (`?fecha=&seccionId=&estudianteId=`). |
| **Attendance** | `POST /internships/check-in`, `PATCH /internships/:id/validate`, `GET /internships` | Practicante / Tutor / Admin | Horas SSU de practicantes. |
| **Attendance** | `GET /teacher-shifts`, `POST /teacher-shifts`, `PATCH /teacher-shifts/:id` | Docentes / Admin | Jornada docente. |
| **Credentials**| `GET /api/v1/credentials`, `POST /photo`, `POST /issue`, `POST /revoke` | Admin-Sec-Aux / Lectores | Credenciales `EST`, `ADM`, `PRA` y fotos en R2. |
| **Grades** | `GET /api/v1/grades/evaluations`, `POST /evaluations`, `GET /sheet`, `PATCH /batch`, `POST /publish`, `GET /periods`, `GET /conclusions/bank`, `PUT /conclusions`, `POST /import-excel` | Docentes / Admin (`grades:*`) | Planilla de notas CNEB, lock optimista (`version_lock`), conclusiones e importación CSV. |
| **Analytics** | `GET /api/v1/analytics/academic/heatmap`, `GET /academic/merit-ranking`, `GET /attendance/risk-dropout`, `GET /attendance/daily-heatmap`, `GET /compliance/teachers`, `GET /students/:studentId/360`, `GET /appointments*` | `reports:read` / Roles | Analítica, deserción, radar 360°, citas. |
| **Documents** | `POST /api/v1/documents/issue`, `GET /`, `GET /requests/list`, `POST /requests`, `PATCH /requests/:id/resolve`, `POST /libretas-batch` | Secretaría / Familia | Libretas PDF, certificados y solicitudes. |
| **Audit** | `GET /api/v1/audit/logs`, `GET /verify-chain`, `GET /export.pdf` | `audit:read` / `audit:export` | Consulta, verificación de cadena SHA-256 y PDF. |
| **School/Curr/Sched/Notif/Guard/Media/Files/Portal** | `/api/v1/school/*`, `/curriculum/*`, `/schedules/*`, `/notifications/*` (incl. `/ws`), `/guardians/*`, `/media/*`, `/files/:token`, `/public/*`, `/portal/*` | Según módulo | Configuración escolar, horarios, WebSocket DO, apoderados, media R2, verificador público QR. |

### 7.3 Contrato Proxy de Consulta DNI (RENIEC) `[PENDIENTE EN WEB - CONTRATO PROPUESTO]`
**Regla de Seguridad:** Nunca incrustar API keys de proveedores RENIEC (ej. Decolecta, ApisPeru, Migo, etc.) en el binario móvil. El cliente móvil consulta exclusivamente al Worker `sms-api`:

- **Endpoint:** `GET /api/v1/gate/dni-lookup/:dni`
- **Roles permitidos:** `PORTERIA`, `AUXILIAR`, `SECRETARIA`, `DIRECTIVO`, `SUPERADMIN`
- **Validación:** `:dni` debe cumplir `/^\d{8}$/`. Rate limit por IP/operador (ej. 30 req/min). Cache en Cloudflare KV (`CACHE`, TTL 24h por `dni_hash`) para evitar consumo redundante de cuota externa.
- **Respuesta Exitosa (`200 OK`):**
  ```json
  {
    "success": true,
    "data": {
      "dni": "12345678",
      "nombres": "JUAN CARLOS",
      "apellidoPaterno": "QUISPE",
      "apellidoMaterno": "MAMANI",
      "nombreCompleto": "QUISPE MAMANI, JUAN CARLOS",
      "fuente": "RENIEC_LIVE | KV_CACHE",
      "verificadoEn": "2026-11-28T15:20:00.000Z"
    },
    "timestamp": "2026-11-28T15:20:00.000Z"
  }
  ```
- **Errores:** `400 VALIDATION_FAILED` (DNI inválido), `404 DNI_NOT_FOUND`, `502 RENIEC_UPSTREAM_ERROR` (proveedor externo caído; el móvil debe permitir registro offline con `estado_verificacion: 'PENDIENTE_OFFLINE'`).

---

## 8. Checklist de Paridad Web <-> Móvil

| # | Dominio / Módulo | Estado en Web | Requisito para el Agente Móvil | Criterio de Aceptación |
| :---: | :--- | :--- | :--- | :--- |
| 1 | **Auth JWT + Refresh** | Implementado | Login, `Authorization: Bearer`, `x-tenant-id`, `x-active-role`, renovación automática ante `401` | Sesión persistida en almacenamiento seguro; logout revoca en servidor. |
| 2 | **RBAC & Scopes** | Implementado | UI y navegación condicionadas exactamente por `user.roles` y `user.permissions` | `PORTERIA` solo ve Puerta/QR/Visitantes; `AUXILIAR` ve Asistencia/Alumnos/Observaciones; `DOCENTE` solo su carga. |
| 3 | **Escaneo QR (`EST/ADM/PRA`)** | Implementado | Parser idéntico a `parseCredentialPayload()` (`GPA-(EST\|ADM\|PRA)-token` o token crudo) | Maneja separadores alterados por lectores y rechaza `REVOKED`/`EXPIRED`/`INACTIVE`. |
| 4 | **Flujo de Puerta vs. Asistencia** | `[PENDIENTE EN WEB]` | Separar eventos físicos (`flujo_puerta` INGRESO/SALIDA) de asistencia diaria (`asistencias_alumnos`) | Múltiples marcaciones en puerta no sobrescriben justificaciones académicas. |
| 5 | **Visitantes + Proxy DNI RENIEC** | `[PENDIENTE EN WEB]` | Consulta online vía `GET /api/v1/gate/dni-lookup/:dni` y cola `PENDIENTE_OFFLINE` sin conexión | Cero API keys de RENIEC en el cliente móvil. |
| 6 | **Estado del Alumno y Auxiliar** | Parcial en Web | Vista filtrable por Nivel/Grado/Sección; vinculación de asistencia con Estado del Alumno | Editar asistencia actualiza historial y estado de forma atómica. |
| 7 | **Local-First & Sync Bidireccional** | Parcial (`sync-batch`) | SQLite local con `local_uuid`, `device_id`, `id_operador`, `captured_at`, `synced_at`, `sync_status` | Resolución de conflictos determinista y purga solo de registros `synced` tras retención segura. |
| 8 | **Audit Trail Inmutable** | Implementado en Cloud | Registrar login, logout, QR, DNI, ediciones (`old_value`/`new_value`), exportaciones y borrados | Cola local de auditoría sincronizada sin pérdida al servidor. |
| 9 | **Expediente, Notas y Comentarios** | Parcial (Notas sí; Comentarios `[PENDIENTE]`) | Visualización de notas según rol + timeline cronológico de observaciones/incidencias | Respetar `publicada = 1` y consentimiento Ley 29733 para familias. |
| 10 | **Exportación Excel/CSV + Share** | Parcial (CSV notas / PDF audit) | Generación local `.xlsx`/`.csv` con encabezado institucional UNSCH y Share Sheet nativo | Archivo válido, filtros respetados y evento `EXPORT_REPORT` auditado. |
