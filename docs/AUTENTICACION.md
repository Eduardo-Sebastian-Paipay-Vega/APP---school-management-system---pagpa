# Autenticación de la app con el backend

La app usa el mismo backend que el sistema web: el Worker de Cloudflare en
`school-management-system/backend` (`src/worker/auth/routes.ts`).

## Flujo

| Acción | Endpoint | Notas |
|---|---|---|
| Iniciar sesión | `POST /api/v1/auth/login` | `{ identifier, password, turnstileToken }`. `identifier` acepta usuario, correo o DNI (8 dígitos). |
| Renovar sesión | `POST /api/v1/auth/refresh-token` | Usa la cookie httpOnly `refreshToken` (7 días); el servidor la rota en cada uso. |
| Recuperar contraseña | `POST /api/v1/auth/forgot-password` | Responde 202 igual exista o no la cuenta. |
| Cerrar sesión | `POST /api/v1/auth/logout` | Con `Authorization: Bearer`. Revoca la sesión en el servidor. |

Respuesta de login/refresh: `{ success, data: { user, accessToken, expiresIn: 900 } }`.

## Cómo guarda la sesión la app

Sigue la recomendación de `AUDITORIA_ARQUITECTURA_WEB_MOBILE_OFFLINE.md` §9:

- **Access token (15 min): solo en memoria** (`SessionManager`). Nunca se escribe en disco.
- **Refresh token: cifrado** con AES-256-GCM y una clave del Android Keystore (`SecureStore`), para
  reabrir la app sin pedir la contraseña. Al cerrar sesión o si el servidor lo rechaza, se borra.
- **401 en cualquier módulo** → `TokenAuthenticator` renueva el token y reintenta una vez; si no puede,
  cierra la sesión y la app vuelve al login.
- Los registros de red en debug solo muestran método, URL y código (nunca cuerpos ni contraseñas).

Código: `app/src/main/java/com/pagpa/escolar/data/` (`auth/`, `network/`, `security/`) y `AppContainer.kt`.
Para nuevos módulos: `container.api.create(MiApi::class.java)` ya envía el Bearer y renueva el token.

## Probar con el backend local

1. En `school-management-system/backend`, levanta el Worker con la clave **de prueba** pública de Turnstile:

   ```powershell
   npx wrangler dev --port 8799 --ip 127.0.0.1 --var TURNSTILE_SECRET_KEY:1x0000000000000000000000000000000AA
   ```

   `wrangler.jsonc` exige Turnstile (`TURNSTILE_REQUIRED=1`); en `development` el backend acepta esa clave de
   prueba y la app debug envía el token de prueba `XXXX.DUMMY.TOKEN.XXXX`. No se modifica `.dev.vars`.

2. Crea un usuario sintético (solo existe en desarrollo, en la D1 local):

   ```powershell
   Invoke-RestMethod -Method Post http://127.0.0.1:8799/__dev/auth-fixture
   ```

   Devuelve `username`, `dni` y `password` de una institución de prueba.

3. Ejecuta la app **debug** en el emulador: apunta a `http://10.0.2.2:8799/` (el `localhost` de la PC).
   El HTTP sin cifrar solo está permitido en debug y solo para `10.0.2.2` / `localhost`.

Para un teléfono real en la misma red, compila con `-Ppagpa.apiUrl=http://<IP-de-la-PC>:8799/` y agrega esa IP
a `app/src/debug/res/xml/network_security_config.xml`.

## Pendiente antes de producción

1. **Turnstile en la app nativa.** El backend de producción exige un token Turnstile emitido para
   `pagpa.org` (`TURNSTILE_HOSTNAMES`). Una app nativa no puede generarlo directamente. Opciones:
   - mostrar el widget en un WebView cargado desde una página de `pagpa.org`, o
   - que el backend acepte otro mecanismo para clientes móviles (p. ej. Play Integrity).
   Mientras no exista, la versión release muestra "La verificación de seguridad aún no está disponible".
   El punto de extensión es `TurnstileTokenProvider`.
2. **URL del API de producción.** El repositorio no define el dominio público del Worker (`routes: []`).
   La release usa `https://pagpa.org/` por defecto; se cambia con `-Ppagpa.apiUrl=...`.
3. **Cookie `Secure`.** En producción la cookie de refresh es `Secure` y requiere HTTPS (ya es el caso en release).
