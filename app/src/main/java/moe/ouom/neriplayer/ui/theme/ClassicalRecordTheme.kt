package moe.ouom.neriplayer.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import moe.ouom.neriplayer.data.settings.ThemeDefaults

internal fun shouldUseClassicalRecordTheme(classicalEnabled: Boolean, seedColorHex: String): Boolean =
    classicalEnabled &&
        ThemeDefaults.sanitizeSeedColorHex(seedColorHex) == ThemeDefaults.DEFAULT_SEED_COLOR_HEX

internal val ClassicalRecordDarkColorScheme = darkColorScheme(
    background = Color(0xFF0E0D0C),
    surface = Color(0xFF131210),
    surfaceDim = Color(0xFF131210),
    surfaceBright = Color(0xFF36312A),
    surfaceContainerLowest = Color(0xFF0B0A09),
    surfaceContainerLow = Color(0xFF171614),
    surfaceContainer = Color(0xFF1C1A17),
    surfaceContainerHigh = Color(0xFF23201C),
    surfaceContainerHighest = Color(0xFF2B2721),
    surfaceVariant = Color(0xFF24211C),
    onBackground = Color(0xFFF3EFE6),
    onSurface = Color(0xFFF3EFE6),
    onSurfaceVariant = Color(0xFFA7A094),
    primary = Color(0xFFDFBD81),
    onPrimary = Color(0xFF1B150B),
    primaryContainer = Color(0xFF332919),
    onPrimaryContainer = Color(0xFFF3DDB4),
    secondary = Color(0xFFC5B496),
    onSecondary = Color(0xFF211B10),
    secondaryContainer = Color(0xFF2C261D),
    onSecondaryContainer = Color(0xFFEBD9B8),
    tertiary = Color(0xFFD4A373),
    onTertiary = Color(0xFF1E140A),
    tertiaryContainer = Color(0xFF402A1A),
    onTertiaryContainer = Color(0xFFF5D9BC),
    outline = Color(0xFF564F43),
    outlineVariant = Color(0xFF2C2822),
    inverseSurface = Color(0xFFF3EFE6),
    inverseOnSurface = Color(0xFF29241C),
    inversePrimary = Color(0xFF75541D),
    surfaceTint = Color(0xFFDFBD81),
    primaryFixed = Color(0xFFF3DDB4),
    primaryFixedDim = Color(0xFFDFBD81),
    onPrimaryFixed = Color(0xFF1B150B),
    onPrimaryFixedVariant = Color(0xFF513A17),
    secondaryFixed = Color(0xFFEBD9B8),
    secondaryFixedDim = Color(0xFFC5B496),
    onSecondaryFixed = Color(0xFF211B10),
    onSecondaryFixedVariant = Color(0xFF4D402D),
    tertiaryFixed = Color(0xFFF5D9BC),
    tertiaryFixedDim = Color(0xFFD4A373),
    onTertiaryFixed = Color(0xFF1E140A),
    onTertiaryFixedVariant = Color(0xFF613F24),
)

internal val ClassicalRecordLightColorScheme = lightColorScheme(
    background = Color(0xFFF8F5EE),
    surface = Color(0xFFF8F5EE),
    surfaceDim = Color(0xFFE1DBCF),
    surfaceBright = Color(0xFFFFFBF3),
    surfaceContainerLowest = Color(0xFFFFFCF6),
    surfaceContainerLow = Color(0xFFF4F1E9),
    surfaceContainer = Color(0xFFEFECE3),
    surfaceContainerHigh = Color(0xFFEFECE3),
    surfaceContainerHighest = Color(0xFFE6E0D4),
    surfaceVariant = Color(0xFFE9E2D5),
    onBackground = Color(0xFF231E16),
    onSurface = Color(0xFF231E16),
    onSurfaceVariant = Color(0xFF625749),
    primary = Color(0xFF8A6526),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF3DDB4),
    onPrimaryContainer = Color(0xFF34260F),
    secondary = Color(0xFF6F5B39),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEBD9B8),
    onSecondaryContainer = Color(0xFF372C1A),
    tertiary = Color(0xFF805132),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF5D9BC),
    onTertiaryContainer = Color(0xFF392311),
    outline = Color(0xFF827665),
    outlineVariant = Color(0xFFD2C9BA),
    inverseSurface = Color(0xFF302A21),
    inverseOnSurface = Color(0xFFF3EFE6),
    inversePrimary = Color(0xFFDFBD81),
    surfaceTint = Color(0xFF8A6526),
    primaryFixed = ClassicalRecordDarkColorScheme.primaryFixed,
    primaryFixedDim = ClassicalRecordDarkColorScheme.primaryFixedDim,
    onPrimaryFixed = ClassicalRecordDarkColorScheme.onPrimaryFixed,
    onPrimaryFixedVariant = ClassicalRecordDarkColorScheme.onPrimaryFixedVariant,
    secondaryFixed = ClassicalRecordDarkColorScheme.secondaryFixed,
    secondaryFixedDim = ClassicalRecordDarkColorScheme.secondaryFixedDim,
    onSecondaryFixed = ClassicalRecordDarkColorScheme.onSecondaryFixed,
    onSecondaryFixedVariant = ClassicalRecordDarkColorScheme.onSecondaryFixedVariant,
    tertiaryFixed = ClassicalRecordDarkColorScheme.tertiaryFixed,
    tertiaryFixedDim = ClassicalRecordDarkColorScheme.tertiaryFixedDim,
    onTertiaryFixed = ClassicalRecordDarkColorScheme.onTertiaryFixed,
    onTertiaryFixedVariant = ClassicalRecordDarkColorScheme.onTertiaryFixedVariant,
)

internal val ClassicalRecordTypography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = FontFamily.Serif),
        displayMedium = base.displayMedium.copy(fontFamily = FontFamily.Serif),
        displaySmall = base.displaySmall.copy(fontFamily = FontFamily.Serif),
        headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.Serif),
        headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Serif),
        headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Serif),
    )
}
