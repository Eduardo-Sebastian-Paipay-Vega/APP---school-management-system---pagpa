package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import com.pagpa.escolar.ui.components.PagpaPrimaryButton
import com.pagpa.escolar.ui.components.PagpaTextField
import com.pagpa.escolar.ui.theme.PagpaTheme

/**
 * Pantalla de inicio de sesión.
 * TODO: conectar con el backend de autenticación (por ahora solo exige que los campos no estén vacíos).
 */
@Composable
fun LoginScreen(onLoginSuccess: () -> Unit) {
    var usuario by rememberSaveable { mutableStateOf("") }
    var clave by rememberSaveable { mutableStateOf("") }
    var verClave by rememberSaveable { mutableStateOf(false) }
    val puedeIngresar = usuario.isNotBlank() && clave.isNotBlank()

    val colors = PagpaTheme.colors
    val spacing = PagpaTheme.spacing
    val sheetShape = RoundedCornerShape(topStart = spacing.xl, topEnd = spacing.xl)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(colors.brand, colors.brandDark)))
    ) {
        // Encabezado institucional
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = spacing.xxxl, bottom = spacing.xxl),
        ) {
            Icon(
                Icons.Outlined.School,
                contentDescription = null,
                tint = colors.gold,
                modifier = Modifier.size(PagpaTheme.sizes.iconXl + spacing.lg),
            )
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

        // Formulario sobre hoja blanca
        Surface(
            shape = sheetShape,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxSize(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.screen, vertical = spacing.xl)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                Text("Iniciar sesión", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Ingresa con tu usuario institucional",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(spacing.xs))
                PagpaTextField(
                    value = usuario,
                    onValueChange = { usuario = it },
                    label = "Usuario",
                    leadingIcon = Icons.Outlined.Person,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                PagpaTextField(
                    value = clave,
                    onValueChange = { clave = it },
                    label = "Contraseña",
                    leadingIcon = Icons.Outlined.Lock,
                    visualTransformation = if (verClave) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    trailingIcon = {
                        IconButton(onClick = { verClave = !verClave }) {
                            Icon(
                                if (verClave) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (verClave) "Ocultar contraseña" else "Mostrar contraseña",
                            )
                        }
                    },
                )
                Spacer(Modifier.height(spacing.sm))
                PagpaPrimaryButton(text = "Ingresar", onClick = onLoginSuccess, enabled = puedeIngresar)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LoginPreview() {
    PagpaTheme { LoginScreen(onLoginSuccess = {}) }
}
