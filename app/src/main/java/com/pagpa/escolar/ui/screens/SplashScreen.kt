package com.pagpa.escolar.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import com.pagpa.escolar.R
import com.pagpa.escolar.ui.theme.PagpaTheme

/** Pantalla de arranque mientras se restaura la sesión guardada. */
@Composable
fun SplashScreen() {
    val colors = PagpaTheme.colors
    val spacing = PagpaTheme.spacing
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(colors.brand, colors.brandDark))),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(PagpaTheme.sizes.logo)
                    .clip(CircleShape)
                    .background(colors.ivory),
            ) {
                Image(
                    painter = painterResource(R.drawable.logo_pagpa),
                    contentDescription = "Escudo de PAGPA",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(spacing.sm),
                )
            }
            Spacer(Modifier.height(spacing.md))
            Text("PAGPA", style = MaterialTheme.typography.displaySmall, color = colors.onBrand)
            Spacer(Modifier.height(spacing.xl))
            CircularProgressIndicator(color = colors.gold, strokeWidth = spacing.xxs)
        }
    }
}

@Preview
@Composable
private fun SplashPreview() {
    PagpaTheme { SplashScreen() }
}
