package com.pagpa.escolar.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.autofill.ContentType
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import com.pagpa.escolar.ui.theme.PagpaTheme

/*
 * Componentes estándar de PAGPA. Las pantallas usan ESTOS componentes en lugar de los
 * de Material directamente, para que colores, formas y tamaños salgan siempre de los tokens.
 */

/**
 * Botón principal: borgoña, 52dp de alto, esquinas de 14dp y texto blanco en negrita.
 * Deshabilitado conserva el borgoña al 45% (no gris) para que se lea como "aún no disponible".
 * Una sola acción principal por pantalla.
 */
@Composable
fun PagpaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Muestra un indicador de progreso en lugar del texto e ignora toques. */
    loading: Boolean = false,
) {
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Button(
        onClick = { if (!loading) onClick() },
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        colors = ButtonDefaults.buttonColors(
            containerColor = primary,
            contentColor = onPrimary,
            disabledContainerColor = primary.copy(alpha = DisabledAlpha),
            disabledContentColor = onPrimary,
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(PagpaTheme.sizes.buttonHeight),
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = onPrimary,
                strokeWidth = PagpaTheme.spacing.xxs,
                modifier = Modifier
                    .size(PagpaTheme.sizes.iconMd)
                    .semantics { contentDescription = "Cargando" },
            )
        } else {
            Text(text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
        }
    }
}

/** Opacidad de un botón principal deshabilitado. */
private const val DisabledAlpha = 0.45f

/** Botón secundario: con borde, mismas medidas que el principal, para acciones alternativas. */
@Composable
fun PagpaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Color del texto y del borde sobre fondos oscuros (p. ej. el panel de cámara). */
    contentColor: Color? = null,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        colors = contentColor?.let { ButtonDefaults.outlinedButtonColors(contentColor = it) }
            ?: ButtonDefaults.outlinedButtonColors(),
        border = contentColor?.let { BorderStroke(PagpaTheme.spacing.xxs, it) }
            ?: ButtonDefaults.outlinedButtonBorder(enabled),
        modifier = modifier
            .fillMaxWidth()
            .height(PagpaTheme.sizes.buttonHeight),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Botón cuadrado de ícono (52×52dp), p. ej. acceso con huella junto al botón principal. */
@Composable
fun PagpaIconSquareButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedIconButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp,MaterialTheme.colorScheme.primary),
        colors = IconButtonDefaults.outlinedIconButtonColors(
            contentColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier.size(PagpaTheme.sizes.buttonHeight),
    ) {
        Icon(icon, contentDescription = contentDescription)
    }
}

/** Enlace de texto (p. ej. "¿Olvidaste tu contraseña?"), con área táctil mínima de 48dp. */
@Composable
fun PagpaTextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        modifier = modifier.heightIn(min = PagpaTheme.sizes.touchTarget),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Campo de texto estándar: esquinas de 14dp, fondo `paper`, borde suave en reposo
 * y borde borgoña al enfocar. `contentType` activa el autocompletado del sistema
 * (gestor de contraseñas), p. ej. `ContentType.Username` / `ContentType.Password`.
 */
@Composable
fun PagpaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    contentType: ContentType? = null,
    isError: Boolean = false,
    supportingText: String? = null,
    enabled: Boolean = true,
) {
    val colors = PagpaTheme.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null) } },
        trailingIcon = trailingIcon,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        isError = isError,
        supportingText = supportingText?.let { { Text(it) } },
        shape = MaterialTheme.shapes.large,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.inputContainer,
            unfocusedContainerColor = colors.inputContainer,
            disabledContainerColor = colors.inputContainer,
            errorContainerColor = colors.inputContainer,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = colors.inputBorder,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = PagpaTheme.sizes.buttonHeight)
            .then(
                if (contentType != null) Modifier.semantics { this.contentType = contentType }
                else Modifier
            ),
    )
}

/**
 * Barra superior institucional: fondo borgoña de marca y texto blanco en ambos modos,
 * igual que la barra de navegación del sistema web.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagpaTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = PagpaTheme.colors
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Volver",
                    )
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = colors.brand,
            titleContentColor = colors.onBrand,
            navigationIconContentColor = colors.onBrand,
            actionIconContentColor = colors.onBrand,
        ),
    )
}

/** Ícono dentro de un círculo de color suave (tarjetas de módulo, estados). */
@Composable
fun PagpaIconBadge(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(PagpaTheme.sizes.avatar)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(PagpaTheme.sizes.iconMd + PagpaTheme.spacing.xs),
        )
    }
}

/** Tarjeta de acceso a un módulo: fondo marfil, borde cálido, ícono y título. */
@Composable
fun PagpaModuleCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = PagpaTheme.spacing
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = modifier.border(
            width = Dp.Hairline,
            color = PagpaTheme.colors.lineWarm,
            shape = MaterialTheme.shapes.large,
        ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.xl, horizontal = spacing.lg),
        ) {
            PagpaIconBadge(icon)
            Spacer(Modifier.height(spacing.md))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Mensaje de estado vacío / en construcción, con ícono dorado. */
@Composable
fun PagpaEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
) {
    val spacing = PagpaTheme.spacing
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(spacing.xl),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(PagpaTheme.sizes.avatar + spacing.xl)
                .clip(CircleShape)
                .background(PagpaTheme.colors.warningContainer),
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = PagpaTheme.colors.gold,
                modifier = Modifier.size(PagpaTheme.sizes.iconLg + spacing.xs),
            )
        }
        Spacer(Modifier.height(spacing.lg))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(spacing.xs))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
