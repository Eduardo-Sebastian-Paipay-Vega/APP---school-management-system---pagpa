package com.pagpa.escolar.ui.components

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.pagpa.escolar.BuildConfig
import com.pagpa.escolar.data.auth.TurnstileOutcome
import com.pagpa.escolar.data.auth.WebViewTurnstileTokenProvider
import com.pagpa.escolar.data.network.PagpaJson
import com.pagpa.escolar.ui.theme.PagpaTheme
import com.pagpa.escolar.ui.theme.SheetShape
import kotlinx.serialization.Serializable

/**
 * Muestra la verificación Turnstile cuando el login (o la recuperación de clave) la pide.
 * Se coloca una vez en la raíz de la UI; no hace nada mientras no haya una solicitud.
 */
@Composable
fun TurnstileHost(provider: WebViewTurnstileTokenProvider) {
    val request by provider.pending.collectAsState()
    val current = request ?: return
    key(current) {
        TurnstileSheet(
            url = current.url,
            onOutcome = { provider.complete(current, it) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TurnstileSheet(url: String, onOutcome: (TurnstileOutcome) -> Unit) {
    val spacing = PagpaTheme.spacing
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var cargando by remember { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = { onOutcome(TurnstileOutcome.Cancelled) },
        sheetState = sheetState,
        shape = SheetShape,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = spacing.screen)
                .padding(bottom = spacing.lg),
        ) {
            Text("Verificación de seguridad", style = MaterialTheme.typography.titleMedium)
            Text(
                "Confirma que eres una persona para continuar. Solo tomará un momento.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PagpaTheme.sizes.challenge)
                    .clip(MaterialTheme.shapes.large),
            ) {
                TurnstileWebView(url = url, onLoaded = { cargando = false }, onOutcome = onOutcome)
                if (cargando) CircularProgressIndicator()
            }
            PagpaTextLink(
                text = "Cancelar",
                onClick = { onOutcome(TurnstileOutcome.Cancelled) },
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}

/** Mensaje que envía la página `/movil/turnstile` (ver `MobileTurnstileBridge.tsx` en el front web). */
@Serializable
private data class BridgeMessage(val type: String = "", val token: String? = null, val code: String? = null)

/**
 * WebView endurecido para el widget:
 *  - solo navega dentro del origen de la página puente (los iframes de Cloudflare se cargan dentro de ella);
 *  - el objeto `PagpaTurnstile` lo inyecta [WebViewCompat.addWebMessageListener] solo en ese origen,
 *    así ninguna otra página puede enviar ni leer tokens;
 *  - sin acceso a archivos ni ventanas nuevas.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TurnstileWebView(url: String, onLoaded: () -> Unit, onOutcome: (TurnstileOutcome) -> Unit) {
    val outcome by rememberUpdatedState(onOutcome)
    val loaded by rememberUpdatedState(onLoaded)
    val origin = remember(url) { originOf(url) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                destroy()
            }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxWidth().height(PagpaTheme.sizes.challenge),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                settings.apply {
                    javaScriptEnabled = true          // el widget es JavaScript
                    domStorageEnabled = true          // Turnstile lo requiere
                    allowFileAccess = false
                    allowContentAccess = false
                    setSupportMultipleWindows(false)
                    javaScriptCanOpenWindowsAutomatically = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setGeolocationEnabled(false)
                }

                if (origin == null || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                    outcome(TurnstileOutcome.Failed(if (origin == null) "bad_url" else "webview_unsupported"))
                    return@apply
                }

                WebViewCompat.addWebMessageListener(this, "PagpaTurnstile", setOf(origin)) { _, message, sourceOrigin, isMainFrame, _ ->
                    if (!isMainFrame || sourceOrigin.toString().trimEnd('/') != origin) return@addWebMessageListener
                    val parsed = runCatching { PagpaJson.decodeFromString<BridgeMessage>(message.data.orEmpty()) }.getOrNull()
                        ?: return@addWebMessageListener
                    when (parsed.type) {
                        "ready" -> loaded()
                        "token" -> parsed.token?.takeIf { it.isNotBlank() && it.length <= 2048 }
                            ?.let { outcome(TurnstileOutcome.Token(it)) }
                        "error" -> outcome(TurnstileOutcome.Failed(parsed.code ?: "widget_error"))
                        // "expired": el widget se renueva solo; se sigue esperando.
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                        originOf(request.url.toString()) != origin // bloquea navegar fuera de la página puente

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) outcome(TurnstileOutcome.Failed("network"))
                    }

                    override fun onPageFinished(view: WebView, finishedUrl: String) {
                        // Si el script del widget tarda, al menos se quita el indicador cuando la página cargó.
                        loaded()
                    }
                }
                loadUrl(url)
                webView = this
            }
        },
    )
}

/** "https://pagpa.org/movil/turnstile?x" → "https://pagpa.org" (con puerto si no es el estándar). */
private fun originOf(url: String): String? {
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
    // HTTP solo en debug (front web local); la versión release exige HTTPS.
    val scheme = uri.scheme?.lowercase()?.takeIf { it == "https" || (it == "http" && BuildConfig.DEBUG) } ?: return null
    val host = uri.host?.lowercase() ?: return null
    val port = uri.port.takeIf { it != -1 }?.let { ":$it" }.orEmpty()
    return "$scheme://$host$port"
}
