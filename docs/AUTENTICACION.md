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

## Turnstile en la app (WebView)

El backend exige un token Turnstile emitido para el dominio del sitio (`TURNSTILE_HOSTNAMES`) y con la
`action` correcta. La app lo obtiene así:

1. `AuthRepository` pide el token a `WebViewTurnstileTokenProvider` (`data/auth/TurnstileTokenProvider.kt`).
2. `TurnstileHost` (`ui/components/TurnstileHost.kt`, en la raíz de la navegación) abre una hoja inferior con un
   WebView que carga la página puente del sitio web: `https://pagpa.org/movil/turnstile?action=login`.
3. La página (`frontend/app/movil/turnstile/page.tsx` + `MobileTurnstileBridge.tsx` en el repo web) muestra el
   widget y envía el token a la app por `PagpaTurnstile.postMessage`.
4. La app lo manda al backend en `turnstileToken`.

Seguridad del WebView: el objeto `PagpaTurnstile` solo se inyecta en el origen de la página puente
(`WebViewCompat.addWebMessageListener`), no se puede navegar fuera de ese origen, sin acceso a archivos ni
ventanas nuevas, y la release solo acepta HTTPS. Si el usuario cierra la hoja → "Completa la verificación de
seguridad para continuar."; si falla o pasan 3 minutos → error de verificación. No se llama al backend sin token.

**Requisito para producción:** desplegar la página `/movil/turnstile` en el front web (`sms-web`). La API ya está
en `https://pagpa.org/api/v1/*` (el Worker web la reenvía a `sms-api`), así que la release no necesita otra URL.
Staging: `-Ppagpa.apiUrl=https://staging.pagpa.org/ -Ppagpa.turnstileUrl=https://staging.pagpa.org/movil/turnstile`.

## Probar con el backend local

1. En `school-management-system/backend`, levanta el Worker con la clave **secreta de prueba** pública de Turnstile:

   ```powershell
   npx wrangler dev --port 8799 --ip 127.0.0.1 --var TURNSTILE_SECRET_KEY:1x0000000000000000000000000000000AA
   ```

   `wrangler.jsonc` exige Turnstile (`TURNSTILE_REQUIRED=1`); en `development` el backend acepta esa clave de
   prueba. No se modifica `.dev.vars`.

2. En `school-management-system/frontend`, levanta el front web con la **site key de prueba** (siempre aprueba):

   ```powershell
   $env:NEXT_PUBLIC_TURNSTILE_SITE_KEY = '1x00000000000000000000AA'; npx next dev --port 3000
   ```

3. Expón ese puerto al emulador (la app debug abre `http://localhost:3000/movil/turnstile`):

   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" reverse tcp:3000 tcp:3000
   ```

4. Crea un usuario sintético (solo existe en desarrollo, en la D1 local):

   ```powershell
   Invoke-RestMethod -Method Post http://127.0.0.1:8799/__dev/auth-fixture
   ```

   Devuelve `username`, `dni` y `password` de una institución de prueba.

5. Ejecuta la app **debug** en el emulador: el API apunta a `http://10.0.2.2:8799/` (el `localhost` de la PC).
   El HTTP sin cifrar solo está permitido en debug y solo para `10.0.2.2` / `localhost`.

Sin el front web: compila con `-Ppagpa.turnstileTestToken=XXXX.DUMMY.TOKEN.XXXX` y la app envía ese token de
prueba sin abrir el WebView (solo lo acepta el backend en desarrollo).

Para un teléfono real en la misma red, compila con `-Ppagpa.apiUrl=http://<IP-de-la-PC>:8799/` y
`-Ppagpa.turnstileUrl=http://<IP-de-la-PC>:3000/movil/turnstile`, y agrega esa IP a
`app/src/debug/res/xml/network_security_config.xml`.

Nota: en el emulador con GPU por software, la primera vez que se crea un WebView en el proceso puede tardar
varios segundos (carga de Chromium) y el sistema puede mostrar "no responde" si se pulsan teclas en ese momento.

## Versión release

```powershell
.\gradlew assembleRelease
```

- Apunta a `https://pagpa.org/` (API y página de Turnstile). Se minimiza con R8.
- **Firma:** crea `keystore.properties` en la raíz (está en `.gitignore`, nunca se sube):

  ```properties
  storeFile=../claves/pagpa-release.jks
  storePassword=...
  keyAlias=pagpa
  keyPassword=...
  ```

  Sin ese archivo, `.\gradlew assembleRelease -Ppagpa.debugSignedRelease=true` firma con la clave debug: sirve
  para probar en un emulador o teléfono propio, pero Google Play la rechaza.

Probado el 2026-11-28: la release en el emulador obtuvo el token del widget real desde `pagpa.org/movil/turnstile`
y el backend de producción respondió "Usuario o contraseña incorrectos." a un usuario inexistente (Turnstile aceptado).

## Pendiente

1. **Login correcto con un usuario real** desde la release (falta probarlo; las credenciales las escribe su dueño).
2. **Clave de firma definitiva** para publicar en Google Play (guárdala con respaldo: si se pierde no se puede
   actualizar la app).
3. **Cookie `Secure`.** En producción la cookie de refresh es `Secure` y requiere HTTPS (ya es el caso en release).
