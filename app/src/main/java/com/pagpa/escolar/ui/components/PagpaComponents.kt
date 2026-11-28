package com.pagpa.escolar.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import com.pagpa.escolar.ui.theme.PagpaTheme
import com.pagpa.escolar.ui.theme.PillShape

/*
 * Componentes estándar de PAGPA. Las pantallas usan ESTOS componentes en lugar de los
 * de Material directamente, para que colores, formas y tamaños salgan siempre de los tokens.
 */

/** Botón principal: píldora borgoña, texto blanco. Una sola acción principal por pantalla. */
@Composable
fun PagpaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = PillShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(PagpaTheme.sizes.buttonHeight),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Botón secundario: píldora con borde, para acciones alternativas. */
@Composable
fun PagpaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = PillShape,
        modifier = modifier
            .fillMaxWidth()
            .height(PagpaTheme.sizes.buttonHeight),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Campo de texto estándar con radio base (12dp) y foco borgoña. */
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
    isError: Boolean = false,
    supportingText: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null) } },
        trailingIcon = trailingIcon,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        isError = isError,
        supportingText = supportingText?.let { { Text(it) } },
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedLeadingIconColor = MaterialTheme.colorScheme.primary,
        ),
        modifier = modifier.fillMaxWidth(),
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
