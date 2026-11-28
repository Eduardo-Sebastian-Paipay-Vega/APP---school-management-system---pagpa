package com.pagpa.escolar.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Paleta base institucional (UNSCH), espejo de los tokens del sistema web:
 * `frontend/app/globals.css` y `frontend/tailwind.config.ts`.
 *
 * REGLA: este es el ÚNICO archivo de la app donde se escriben colores literales (`Color(0x...)`).
 * Las pantallas consumen colores solo a través de `MaterialTheme.colorScheme` o `PagpaTheme.colors`.
 * La tarea Gradle `checkDesignTokens` falla el build si encuentra colores literales fuera de `ui/theme`.
 */
internal object PagpaPalette {

    // ── 1. Marca (Borgoña UNSCH y Dorado) ────────────────────────────────
    val Brand = Color(0xFF4F000B)            // --primary-colors-primary-brand
    val BrandDark = Color(0xFF3A0008)        // --secondary-colors-primary-brand-dark
    val BrandLight = Color(0xFF8F1025)       // --secondary-colors-primary-brand-light
    val BrandSecondary = Color(0xFFFFFFFF)   // --primary-colors-secondary-brand
    val Tan = Color(0xFFD6D3C4)              // --secondary-colors-tan
    val Gold = Color(0xFFAF8846)             // --accent-colors-gold
    val Guindo = Color(0xFF7A1E30)           // portal público (--bbd-pink normal)

    // ── 2. Neutros (modo claro) ───────────────────────────────────────────
    val Gray100 = Color(0xFFF6F6F6)
    val Gray200 = Color(0xFFEAEAEA)
    val Gray300 = Color(0xFFD1D1D1)
    val Gray400 = Color(0xFFA7A7A7)
    val Gray500 = Color(0xFF707070)
    val Gray600 = Color(0xFF626262)
    val Gray700 = Color(0xFF535353)
    val Gray800 = Color(0xFF3E3E3E)
    val Gray900 = Color(0xFF202020)
    val Black = Color(0xFF000000)
    val White = Color(0xFFFFFFFF)

    // ── 2b. Neutros (modo oscuro, html.dark) ──────────────────────────────
    val Gray100Dark = Color(0xFF221C1E)
    val Gray200Dark = Color(0xFF2C2528)
    val Gray300Dark = Color(0xFF3D3437)
    val Gray400Dark = Color(0xFF5C5356)
    val Gray500Dark = Color(0xFF8A8084)
    val Gray600Dark = Color(0xFFA39A9D)
    val Gray700Dark = Color(0xFFBDB5B7)
    val Gray800Dark = Color(0xFFD6CFD1)
    val Gray900Dark = Color(0xFFEDE8E9)

    // ── 3. Semánticos shadcn (HSL del web convertido a hex) ────────────────
    // Claro
    val Background = Color(0xFFFFFFFF)       // 0 0% 100%
    val Foreground = Color(0xFF212121)       // 0 0% 13%
    val Muted = Color(0xFFF5F5F5)            // 0 0% 96%
    val MutedForeground = Color(0xFF616161)  // 0 0% 38%
    val Border = Color(0xFFEBEBEB)           // 0 0% 92%
    val Destructive = Color(0xFFD04343)      // 0 60% 54%
    // Oscuro
    val BackgroundDark = Color(0xFF141011)       // 340 10% 7%
    val ForegroundDark = Color(0xFFF1ECEA)       // 20 20% 93%
    val CardDark = Color(0xFF1C1718)             // 345 11% 10%
    val PrimaryDark = Color(0xFFE07B8C)          // 350 62% 68% (aclarado para contraste)
    val PrimaryForegroundDark = Color(0xFF1A0A0D) // 350 45% 7%
    val SecondaryDark = Color(0xFF2A2224)        // 345 10% 15%
    val MutedDark = Color(0xFF292325)            // 345 8% 15%
    val MutedForegroundDark = Color(0xFFB4ABA7)  // 20 8% 68%
    val DestructiveDark = Color(0xFFEF6C6C)      // 0 80% 68%
    val GoldDark = Color(0xFFCCA766)             // 38 50% 60%
    val BorderDark = Color(0xFF382E30)           // 345 10% 20%

    // ── Tokens institucionales SDD-2026-032 ───────────────────────────────
    val LineSoft = Color(0xFFE8D8D4)
    val LineWarm = Color(0xFFE7D8C9)
    val WineDeep = Color(0xFF3A0008)
    val TealDeep = Color(0xFF0E5E4F)
    val Ink = Color(0xFF291719)
    val InkSoft = Color(0xFF5F4B4D)
    val InkMuted = Color(0xFF7A686A)

    // ── 4. Utilidades ─────────────────────────────────────────────────────
    val Success = Color(0xFF389F5A)
    val Error = Color(0xFFD04343)
    val Warning = Color(0xFFE5B229)
    val Info = Color(0xFF3A567B)

    // ── 4b. Acentos ───────────────────────────────────────────────────────
    val Ivory = Color(0xFFFAF7F3)
    val Cream = Color(0xFFD6D3C4)
    val Rouge = Color(0xFF95463B)
    val Olive = Color(0xFF5B6236)
    val Green = Color(0xFF76987B)
    val Teal = Color(0xFF1B9D92)
    val Cobalt = Color(0xFF48597E)
    val Purple = Color(0xFF7F6078)

    // ── 4c. Enlaces ───────────────────────────────────────────────────────
    val Link = Color(0xFF4F001A)
    val LinkHover = Color(0xFF732F2F)
    val LinkOnDark = Color(0xFFFFFFFF)
    val LinkOnDarkHover = Color(0xFFE9E4DC)

    // ── 5. Paper (neutros --bbd-paper-*): fondo y borde de campos ─────────
    val Paper = Color(0xFFF8FAFC)
    val PaperLine = Color(0xFFE5E7EB)

    // ── 5b. Pasteles (familias --bbd-*) ───────────────────────────────────
    val PinkPastel = Color(0xFFFCE0E4)
    val PinkPastelLight = Color(0xFFFFF0F2)
    val GoldPastel = Color(0xFFFFF5DC)
    val GreenPastel = Color(0xFFEAF8EE)
    val OrangePastel = Color(0xFFFFF0E5)

    // ── 6. Tema PrimeReact (unsch-lara.css) ───────────────────────────────
    val FocusRing = Color(0xFFE3C4C4)
    val HighlightBg = Color(0xFFF7EBEB)
}
