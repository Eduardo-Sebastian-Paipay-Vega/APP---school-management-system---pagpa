package com.pagpa.escolar.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Tokens de color institucionales que Material 3 no cubre (marca, dorado, estados, tinta…).
 * Uso: `PagpaTheme.colors.gold`, `PagpaTheme.colors.success`, etc.
 */
@Immutable
data class PagpaColors(
    val brand: Color,
    val brandDark: Color,
    val brandLight: Color,
    val onBrand: Color,
    val gold: Color,
    val onGold: Color,
    val tan: Color,
    val ivory: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkMuted: Color,
    val lineSoft: Color,
    val lineWarm: Color,
    val wineDeep: Color,
    val tealDeep: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val info: Color,
    val error: Color,
    val link: Color,
    /** Fondo de campos de texto. */
    val inputContainer: Color,
    /** Borde de campos de texto en reposo. */
    val inputBorder: Color,
    val linkHover: Color,
    val gray100: Color,
    val gray200: Color,
    val gray300: Color,
    val gray400: Color,
    val gray500: Color,
    val gray600: Color,
    val gray700: Color,
    val gray800: Color,
    val gray900: Color,
)

internal val LightPagpaColors = with(PagpaPalette) {
    PagpaColors(
        brand = Brand,
        brandDark = BrandDark,
        brandLight = BrandLight,
        onBrand = White,
        gold = Gold,
        onGold = White,
        tan = Tan,
        ivory = Ivory,
        ink = Ink,
        inkSoft = InkSoft,
        inkMuted = InkMuted,
        lineSoft = LineSoft,
        lineWarm = LineWarm,
        wineDeep = WineDeep,
        tealDeep = TealDeep,
        success = Success,
        successContainer = GreenPastel,
        warning = Warning,
        warningContainer = GoldPastel,
        info = Info,
        error = Error,
        link = Link,
        inputContainer = Paper,
        inputBorder = PaperLine,
        linkHover = LinkHover,
        gray100 = Gray100,
        gray200 = Gray200,
        gray300 = Gray300,
        gray400 = Gray400,
        gray500 = Gray500,
        gray600 = Gray600,
        gray700 = Gray700,
        gray800 = Gray800,
        gray900 = Gray900,
    )
}

internal val DarkPagpaColors = with(PagpaPalette) {
    PagpaColors(
        // La marca conserva su borgoña en superficies de identidad (barras, encabezados).
        brand = Brand,
        brandDark = BrandDark,
        brandLight = BrandLight,
        onBrand = White,
        gold = GoldDark,
        onGold = PrimaryForegroundDark,
        tan = Tan,
        ivory = Ivory,
        ink = ForegroundDark,
        inkSoft = Gray700Dark,
        inkMuted = MutedForegroundDark,
        lineSoft = BorderDark,
        lineWarm = BorderDark,
        wineDeep = WineDeep,
        tealDeep = Teal,
        success = Success,
        successContainer = Gray200Dark,
        warning = Warning,
        warningContainer = Gray200Dark,
        info = Cobalt,
        error = DestructiveDark,
        link = LinkOnDark,
        inputContainer = Gray100Dark,
        inputBorder = Gray300Dark,
        linkHover = LinkOnDarkHover,
        gray100 = Gray100Dark,
        gray200 = Gray200Dark,
        gray300 = Gray300Dark,
        gray400 = Gray400Dark,
        gray500 = Gray500Dark,
        gray600 = Gray600Dark,
        gray700 = Gray700Dark,
        gray800 = Gray800Dark,
        gray900 = Gray900Dark,
    )
}

internal val LocalPagpaColors = staticCompositionLocalOf { LightPagpaColors }

/** Esquema Material 3 claro, mapeado desde los tokens semánticos del web (`:root`). */
internal val LightColorScheme: ColorScheme = with(PagpaPalette) {
    lightColorScheme(
        primary = Brand,
        onPrimary = White,
        primaryContainer = HighlightBg,
        onPrimaryContainer = BrandDark,
        inversePrimary = PrimaryDark,
        secondary = Gold,
        onSecondary = White,
        secondaryContainer = Ivory,
        onSecondaryContainer = Ink,
        tertiary = TealDeep,
        onTertiary = White,
        tertiaryContainer = GreenPastel,
        onTertiaryContainer = TealDeep,
        background = Background,
        onBackground = Foreground,
        surface = Background,
        onSurface = Foreground,
        surfaceVariant = Muted,
        onSurfaceVariant = MutedForeground,
        surfaceTint = Brand,
        surfaceContainerLowest = White,
        surfaceContainerLow = Ivory,
        surfaceContainer = Gray100,
        surfaceContainerHigh = Gray200,
        surfaceContainerHighest = Gray300,
        outline = Gray400,
        outlineVariant = Border,
        error = Destructive,
        onError = White,
        errorContainer = PinkPastel,
        onErrorContainer = BrandDark,
        scrim = Black,
    )
}

/** Esquema Material 3 oscuro, mapeado desde los tokens de `html.dark` de la intranet. */
internal val DarkColorScheme: ColorScheme = with(PagpaPalette) {
    darkColorScheme(
        primary = PrimaryDark,
        onPrimary = PrimaryForegroundDark,
        primaryContainer = WineDeep,
        onPrimaryContainer = PinkPastel,
        inversePrimary = Brand,
        secondary = GoldDark,
        onSecondary = PrimaryForegroundDark,
        secondaryContainer = SecondaryDark,
        onSecondaryContainer = ForegroundDark,
        tertiary = Teal,
        onTertiary = PrimaryForegroundDark,
        tertiaryContainer = Gray200Dark,
        onTertiaryContainer = GreenPastel,
        background = BackgroundDark,
        onBackground = ForegroundDark,
        surface = BackgroundDark,
        onSurface = ForegroundDark,
        surfaceVariant = MutedDark,
        onSurfaceVariant = MutedForegroundDark,
        surfaceTint = PrimaryDark,
        surfaceContainerLowest = BackgroundDark,
        surfaceContainerLow = CardDark,
        surfaceContainer = Gray100Dark,
        surfaceContainerHigh = Gray200Dark,
        surfaceContainerHighest = Gray300Dark,
        outline = Gray400Dark,
        outlineVariant = BorderDark,
        error = DestructiveDark,
        onError = PrimaryForegroundDark,
        errorContainer = WineDeep,
        onErrorContainer = PinkPastel,
        scrim = Black,
    )
}
