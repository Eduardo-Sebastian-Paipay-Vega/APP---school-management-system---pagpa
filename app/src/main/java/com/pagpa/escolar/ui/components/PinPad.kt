package com.pagpa.escolar.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.pagpa.escolar.ui.theme.PagpaTheme

/**
 * Puntos que indican cuántos dígitos se escribieron (nunca se muestran los números).
 * [length] puntos en total; con [error] se pintan del color de error.
 */
@Composable
fun PagpaPinDots(filled: Int, length: Int, error: Boolean, modifier: Modifier = Modifier) {
    val colors = PagpaTheme.colors
    val spacing = PagpaTheme.spacing
    Row(
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        modifier = modifier.semantics { contentDescription = "$filled de $length dígitos" },
    ) {
        repeat(length) { i ->
            val target = when {
                error -> colors.error
                i < filled -> colors.brand
                else -> colors.gray200
            }
            val color by animateColorAsState(target, label = "pinDot")
            Box(
                Modifier
                    .size(PagpaTheme.sizes.pinDot)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

/**
 * Teclado numérico grande (zona del pulgar) para el PIN: 1–9, 0, borrar y una acción opcional
 * de confirmar ([onConfirm], para PIN de longitud variable al crearlo).
 */
@Composable
fun PagpaPinPad(
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean = true,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val spacing = PagpaTheme.spacing
    val haptics = LocalHapticFeedback.current
    val rows = listOf("123", "456", "789")
    Column(
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier,
    ) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xl)) {
                row.forEach { d ->
                    PinKey(label = d.toString(), enabled = enabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDigit(d)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.xl)) {
            if (onConfirm != null) {
                PinIconKey(enabled = enabled && confirmEnabled, description = "Confirmar PIN", onClick = onConfirm) {
                    Icon(Icons.Outlined.Check, contentDescription = null)
                }
            } else {
                Spacer(Modifier.size(PagpaTheme.sizes.pinKey))
            }
            PinKey(label = "0", enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onDigit('0')
            }
            PinIconKey(enabled = enabled, description = "Borrar dígito", onClick = onDelete) {
                Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = null)
            }
        }
    }
}

@Composable
private fun PinKey(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = PagpaTheme.colors
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .size(PagpaTheme.sizes.pinKey)
            .border(Dp.Hairline, colors.lineWarm, CircleShape),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun PinIconKey(enabled: Boolean, description: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = if (enabled) PagpaTheme.colors.brand else PagpaTheme.colors.gray400,
        modifier = Modifier
            .size(PagpaTheme.sizes.pinKey)
            .semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) { icon() }
    }
}
