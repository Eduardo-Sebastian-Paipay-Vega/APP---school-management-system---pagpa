package com.pagpa.escolar.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.pagpa.escolar.BuildConfig
import com.pagpa.escolar.R
import com.pagpa.escolar.ui.components.PagpaIconSquareButton
import com.pagpa.escolar.ui.components.PagpaPrimaryButton
import com.pagpa.escolar.ui.components.PagpaTextField
import com.pagpa.escolar.ui.components.PagpaTextLink
import com.pagpa.escolar.ui.theme.PagpaTheme
import com.pagpa.escolar.ui.theme.SheetShape
import kotlinx.coroutines.launch

/** Proporción de la cabecera: 40% en reposo, comprimida al abrir el teclado. */
private const val HeaderWeight = 0.40f
private const val HeaderWeightCompact = 0.20f

/** Opacidad del degradado borgoña sobre la imagen de fondo (85%–92%). */
private const val OverlayTop = 0.85f
private const val OverlayBottom = 0.92f

/**
 * Login conectado al backend (`POST /api/v1/auth/login`). Lo usa la navegación.
 * `onLoginSuccess` se llama cuando el servidor acepta las credenciales.
 */
@Composable
fun LoginRoute(
    onLoginSuccess: () -> Unit,
    /** Usuario precargado (cuenta guardada en el dispositivo). */
    usuarioInicial: String = "",
    /** Aviso al abrir (p. ej. "tu sesión venció"). */
    aviso: String? = null,
    /** "Olvidé mi PIN y mi contraseña": envía el correo de recuperación al abrir. */
    recuperarAlAbrir: Boolean = false,
    viewModel: LoginViewModel = viewModel(factory = LoginViewModel.Factory),
) {
    val estado by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val alExito by rememberUpdatedState(onLoginSuccess)

    LaunchedEffect(Unit) {
        if (recuperarAlAbrir && usuarioInicial.isNotBlank()) viewModel.recuperarClave(usuarioInicial)
        else aviso?.let { snackbarHostState.showSnackbar(it) }
    }

    LaunchedEffect(viewModel) {
        viewModel.eventos.collect { evento ->
            when (evento) {
                LoginEvent.Exito -> alExito()
                is LoginEvent.Mensaje -> snackbarHostState.showSnackbar(evento.texto)
            }
        }
    }

    LoginScreen(
        estado = estado,
        onIngresar = viewModel::ingresar,
        onRecuperarClave = viewModel::recuperarClave,
        onCampoEditado = viewModel::limpiarError,
        snackbarHostState = snackbarHostState,
        usuarioInicial = usuarioInicial,
    )
}

/**
 * Pantalla de inicio de sesión (diseño "thumb zone": 40% cabecera / 60% hoja inferior). Sin lógica de red.
 *
 * - `onIngresar(usuario, clave)`: al pulsar "Ingresar" o "Listo" en el teclado con el formulario válido.
 * - `onRecuperarClave(usuario)` / `onHelp`: si no se pasan, muestran un aviso de "próximamente".
 * - `onBiometricLogin`: si se pasa (usuario recurrente con huella registrada), aparece el
 *   botón de huella junto a "Ingresar". Si es `null`, el botón no se muestra.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginScreen(
    estado: LoginUiState = LoginUiState(),
    onIngresar: (usuario: String, clave: String) -> Unit,
    onRecuperarClave: ((usuario: String) -> Unit)? = null,
    onHelp: (() -> Unit)? = null,
    onBiometricLogin: (() -> Unit)? = null,
    onCampoEditado: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    usuarioInicial: String = "",
) {
    var usuario by rememberSaveable { mutableStateOf(usuarioInicial) }
    var clave by rememberSaveable { mutableStateOf("") }
    var verClave by rememberSaveable { mutableStateOf(false) }
    val puedeIngresar = usuario.isNotBlank() && clave.isNotBlank()

    val colors = PagpaTheme.colors
    val spacing = PagpaTheme.spacing
    val sizes = PagpaTheme.sizes
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val avisoProximamente: () -> Unit = {
        scope.launch { snackbarHostState.showSnackbar("Disponible próximamente") }
    }

    // Con el teclado abierto la cabecera se comprime y se ocultan los elementos secundarios.
    val tecladoVisible = WindowInsets.isImeVisible
    val headerWeight by animateFloatAsState(
        targetValue = if (tecladoVisible) HeaderWeightCompact else HeaderWeight,
        label = "headerWeight",
    )

    val ingresar = {
        if (puedeIngresar && !estado.cargando) {
            focusManager.clearFocus()
            onIngresar(usuario, clave)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.brandDark),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            // ── Cabecera institucional (40%) ─────────────────────────────────
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(headerWeight),
            ) {
                // Slot de imagen de fondo: reemplaza res/drawable/bg_header_pagpa.
                Image(
                    painter = painterResource(R.drawable.bg_header_pagpa),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    colors.brand.copy(alpha = OverlayTop),
                                    colors.brandDark.copy(alpha = OverlayBottom),
                                )
                            )
                        )
                )
                Crossfade(
                    targetState = tecladoVisible,
                    label = "header",
                    modifier = Modifier.statusBarsPadding(),
                ) { compacta ->
                    if (compacta) {
                        // Cabecera compacta (teclado abierto): escudo pequeño y título en una fila.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = spacing.lg),
                        ) {
                            LogoPagpa(size = sizes.iconXl - spacing.sm)
                            Spacer(Modifier.width(spacing.md))
                            Text(
                                "PAGPA",
                                style = MaterialTheme.typography.headlineSmall,
                                color = colors.onBrand,
                            )
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(bottom = spacing.xl),
                        ) {
                            LogoPagpa(size = sizes.logo)
                            Spacer(Modifier.height(spacing.md))
                            Text(
                                "PAGPA",
                                style = MaterialTheme.typography.displaySmall,
                                color = colors.onBrand,
                            )
                            Spacer(Modifier.height(spacing.sm))
                            Box(
                                Modifier
                                    .width(spacing.xxxl)
                                    .height(spacing.xs)
                                    .background(colors.gold, RoundedCornerShape(spacing.xxs))
                            )
                            Spacer(Modifier.height(spacing.sm))
                            Text(
                                "Sistema de gestión escolar",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.ivory,
                            )
                        }
                    }
                }
            }

            // ── Hoja inferior con el formulario (60%) ────────────────────────
            Surface(
                shape = SheetShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = spacing.sm,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f - headerWeight),
            ) {
                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(horizontal = spacing.screen)
                        .padding(top = spacing.xl, bottom = spacing.md),
                ) {
                    // Arriba: título
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        Text("Iniciar sesión", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Ingresa con tu usuario institucional",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Zona del pulgar: campos, enlace y botón
                    Column {
                        PagpaTextField(
                            value = usuario,
                            onValueChange = { usuario = it; onCampoEditado() },
                            enabled = !estado.cargando,
                            isError = estado.error != null,
                            label = "Usuario o DNI",
                            leadingIcon = Icons.Outlined.Badge,
                            contentType = ContentType.Username,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        )
                        Spacer(Modifier.height(spacing.md))
                        PagpaTextField(
                            value = clave,
                            onValueChange = { clave = it; onCampoEditado() },
                            enabled = !estado.cargando,
                            isError = estado.error != null,
                            supportingText = estado.error,
                            label = "Contraseña",
                            leadingIcon = Icons.Outlined.Lock,
                            contentType = ContentType.Password,
                            visualTransformation = if (verClave) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { ingresar() }),
                            trailingIcon = {
                                // IconButton ya garantiza un área táctil de 48×48dp.
                                IconButton(onClick = { verClave = !verClave }) {
                                    Icon(
                                        if (verClave) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (verClave) "Ocultar contraseña" else "Mostrar contraseña",
                                    )
                                }
                            },
                        )
                        PagpaTextLink(
                            text = "¿Olvidaste tu contraseña?",
                            onClick = {
                                if (onRecuperarClave != null) onRecuperarClave(usuario) else avisoProximamente()
                            },
                            modifier = Modifier.align(Alignment.End),
                        )
                        Spacer(Modifier.height(spacing.sm))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PagpaPrimaryButton(
                                text = "Ingresar",
                                onClick = ingresar,
                                enabled = puedeIngresar,
                                loading = estado.cargando,
                                modifier = Modifier.weight(1f),
                            )
                            if (onBiometricLogin != null) {
                                PagpaIconSquareButton(
                                    icon = Icons.Outlined.Fingerprint,
                                    contentDescription = "Ingresar con huella digital",
                                    onClick = onBiometricLogin,
                                )
                            }
                        }
                    }

                    // Pie de la tarjeta (se oculta con el teclado para no robar espacio)
                    AnimatedVisibility(
                        visible = !tecladoVisible,
                        enter = fadeIn(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            PagpaTextLink(
                                text = "¿Necesitas ayuda para ingresar?",
                                onClick = onHelp ?: avisoProximamente,
                            )
                            Text(
                                "v${BuildConfig.VERSION_NAME} • PAGPA",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(spacing.lg),
        )
    }
}

/**
 * Escudo institucional dentro de un círculo marfil.
 * Slot del asset: reemplaza `res/drawable/logo_pagpa` por el escudo oficial.
 */
@Composable
private fun LogoPagpa(size: Dp) {
    val spacing = PagpaTheme.spacing
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .shadow(spacing.sm, CircleShape)
            .clip(CircleShape)
            .background(PagpaTheme.colors.ivory),
    ) {
        Image(
            painter = painterResource(R.drawable.logo_pagpa),
            contentDescription = "Escudo de PAGPA",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(size / LogoPaddingRatio),
        )
    }
}

/** El escudo deja un margen de 1/10 de su tamaño dentro del círculo. */
private const val LogoPaddingRatio = 10

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun LoginPreview() {
    PagpaTheme { LoginScreen(onIngresar = { _, _ -> }) }
}

@Preview(showBackground = true, heightDp = 800, name = "Error de credenciales")
@Composable
private fun LoginErrorPreview() {
    PagpaTheme {
        LoginScreen(estado = LoginUiState(error = "Usuario o contraseña incorrectos."), onIngresar = { _, _ -> })
    }
}

@Preview(showBackground = true, heightDp = 800, name = "Con huella")
@Composable
private fun LoginBiometricPreview() {
    PagpaTheme { LoginScreen(onIngresar = { _, _ -> }, onBiometricLogin = {}) }
}
