package com.pagpa.escolar.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NoPhotography
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.pagpa.escolar.ui.theme.PagpaTheme
import java.util.concurrent.Executors

/** Panel de cámara con permiso, marco guía y lectura de QR (CameraX + ML Kit, modelo embebido). */
@Composable
fun QrCameraPanel(
    onCodigo: (String) -> Unit,
    procesando: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = PagpaTheme.sizes.scanner,
    /** Color del marco: el resultado de la última lectura (verde/ámbar/rojo) o neutro. */
    frameColor: Color? = null,
) {
    val context = LocalContext.current
    var permitido by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var preguntado by rememberSaveable { mutableStateOf(false) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permitido = it
        preguntado = true
    }
    LaunchedEffect(Unit) { if (!permitido && !preguntado) pedir.launch(Manifest.permission.CAMERA) }

    val sizes = PagpaTheme.sizes
    val spacing = PagpaTheme.spacing
    var falla by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(MaterialTheme.shapes.large)
            .background(PagpaTheme.colors.gray900),
    ) {
        when {
            !permitido -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(spacing.lg)) {
                Text(
                    "Para leer carnés, permite el uso de la cámara.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = PagpaTheme.colors.ivory,
                )
                PagpaSecondaryButton(
                    text = if (preguntado) "Abrir ajustes" else "Permitir cámara",
                    onClick = {
                        if (preguntado) {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } else {
                            pedir.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier.padding(top = spacing.md),
                    contentColor = PagpaTheme.colors.ivory,
                )
            }
            falla -> PagpaEmptyState(
                icon = Icons.Outlined.NoPhotography,
                title = "Cámara no disponible",
                message = "No se pudo abrir la cámara de este teléfono.",
            )
            else -> {
                QrCamera(onCodigo = onCodigo, onFalla = { falla = true }, modifier = Modifier.fillMaxSize())
                Box(
                    Modifier
                        .size(height * GUIDE_RATIO)
                        .border(
                            spacing.xs,
                            frameColor ?: if (procesando) PagpaTheme.colors.gold else PagpaTheme.colors.ivory,
                            MaterialTheme.shapes.medium,
                        )
                )
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun QrCamera(onCodigo: (String) -> Unit, onFalla: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val alLeer by rememberUpdatedState(onCodigo)
    val alFallar by rememberUpdatedState(onFalla)
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            runCatching {
                val p = future.get().also { provider = it }
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { proxy ->
                    val media = proxy.image
                    if (media == null) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let { alLeer(it) } }
                        .addOnCompleteListener { proxy.close() }
                }
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }.onFailure { alFallar() }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            provider?.unbindAll()
            scanner.close()
            executor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

/** Vibración y tono inmediatos tras una lectura: `true` aceptada, `false` rechazada. */
@Composable
fun rememberScanFeedback(): (Boolean) -> Unit {
    val view = LocalView.current
    val tono = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, TONE_VOLUME) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tono?.release() } }
    return remember(view, tono) {
        { ok: Boolean ->
            val haptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (ok) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT
            } else HapticFeedbackConstants.LONG_PRESS
            view.performHapticFeedback(haptic)
            tono?.startTone(if (ok) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, TONE_MS)
        }
    }
}

private const val GUIDE_RATIO = 0.7f
private const val TONE_VOLUME = 60
private const val TONE_MS = 150
