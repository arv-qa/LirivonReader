package com.arvqa.novelreader.appearance

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Whether the screens are light or dark. [System] follows the phone. */
enum class LightOrDark { System, Light, Dark }

/** Whether to show the dark theme now. */
@Composable
fun LightOrDark.isDark() = when (this) {
    LightOrDark.System -> isSystemInDarkTheme()
    LightOrDark.Light -> false
    LightOrDark.Dark -> true
}

/**
 * The colours of the app's screens, of which the reader picks a light and a [dark] one. [scheme] is
 * null for those that Android makes from the wallpaper. Web pages, Reader Mode and books have their own.
 */
enum class ColorTheme(val label: String, val dark: Boolean, internal val scheme: ColorScheme?) {
    Lavender("Lavender", false, lightColorScheme()),
    Paper("Paper", false, PAPER),
    Mint("Mint", false, MINT),
    Sky("Sky", false, SKY),
    Rose("Rose", false, ROSE),
    WallpaperLight("Wallpaper", false, null),
    Dusk("Dusk", true, darkColorScheme()),
    Midnight("Midnight", true, MIDNIGHT),
    Forest("Forest", true, FOREST),
    Ember("Ember", true, EMBER),
    Black("Black", true, BLACK),
    WallpaperDark("Wallpaper", true, null);

    /** A backup can bring a wallpaper theme to a phone whose Android can't make one, which gets the usual colours. */
    @Composable
    fun colors(): ColorScheme = when {
        scheme != null -> scheme
        Build.VERSION.SDK_INT < 31 -> if (dark) darkColorScheme() else lightColorScheme()
        dark -> dynamicDarkColorScheme(LocalContext.current)
        else -> dynamicLightColorScheme(LocalContext.current)
    }

    companion object {
        /** The [dark] or the light themes that this phone has. */
        fun choices(dark: Boolean) = entries.filter { it.dark == dark && (it.scheme != null || Build.VERSION.SDK_INT >= 31) }
    }
}

private val PAPER = lightColorScheme(
    primary = Color(0xFF8B5007), onPrimary = Color(0xFFFFFFFF), primaryContainer = Color(0xFFFFDCC0),
    onPrimaryContainer = Color(0xFF6B3B00), inversePrimary = Color(0xFFFFB875),
    secondary = Color(0xFF735943), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDCC0), onSecondaryContainer = Color(0xFF59422D),
    tertiary = Color(0xFF466739), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC7EDB3), onTertiaryContainer = Color(0xFF2F4E23),
    background = Color(0xFFFCEFDD), onBackground = Color(0xFF281809),
    surface = Color(0xFFFCEFDD), onSurface = Color(0xFF281809),
    surfaceVariant = Color(0xFFFFDCC0), onSurfaceVariant = Color(0xFF5B412A),
    inverseSurface = Color(0xFF3F2D1C), inverseOnSurface = Color(0xFFFFEEE1),
    outline = Color(0xFF907156), outlineVariant = Color(0xFFE5BFA0),
    surfaceBright = Color(0xFFFFF5E9), surfaceDim = Color(0xFFDFD3C1),
    surfaceContainer = Color(0xFFF0E4D2), surfaceContainerHigh = Color(0xFFEADECC), surfaceContainerHighest = Color(0xFFE5D8C7),
    surfaceContainerLow = Color(0xFFF6E9D7), surfaceContainerLowest = Color(0xFFFFF8F2),
)

private val MINT = lightColorScheme(
    primary = Color(0xFF1B6B45), onPrimary = Color(0xFFFFFFFF), primaryContainer = Color(0xFFA5F3C2),
    onPrimaryContainer = Color(0xFF005230), inversePrimary = Color(0xFF8AD7A7),
    secondary = Color(0xFF4E6355), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD1E8D6), onSecondaryContainer = Color(0xFF374B3E),
    tertiary = Color(0xFF216678), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFB1EBFF), onTertiaryContainer = Color(0xFF004E5E),
    background = Color(0xFFF3FCF2), onBackground = Color(0xFF161D18),
    surface = Color(0xFFF3FCF2), onSurface = Color(0xFF161D18),
    surfaceVariant = Color(0xFFD7E7D9), onSurfaceVariant = Color(0xFF3C4A40),
    inverseSurface = Color(0xFF2A322C), inverseOnSurface = Color(0xFFEAF3EA),
    outline = Color(0xFF6C7B6F), outlineVariant = Color(0xFFBBCABD),
    surfaceBright = Color(0xFFF3FCF2), surfaceDim = Color(0xFFD4DCD3),
    surfaceContainer = Color(0xFFE8F0E7), surfaceContainerHigh = Color(0xFFE2EAE1), surfaceContainerHighest = Color(0xFFDCE5DC),
    surfaceContainerLow = Color(0xFFEDF6ED), surfaceContainerLowest = Color(0xFFFFFFFF),
)

private val SKY = lightColorScheme(
    primary = Color(0xFF006496), onPrimary = Color(0xFFFFFFFF), primaryContainer = Color(0xFFCCE5FF),
    onPrimaryContainer = Color(0xFF004B72), inversePrimary = Color(0xFF91CDFF),
    secondary = Color(0xFF50606F), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD4E4F6), onSecondaryContainer = Color(0xFF394856),
    tertiary = Color(0xFF655688), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE9DDFF), onTertiaryContainer = Color(0xFF4D3F6F),
    background = Color(0xFFF7F9FF), onBackground = Color(0xFF171C21),
    surface = Color(0xFFF7F9FF), onSurface = Color(0xFF171C21),
    surfaceVariant = Color(0xFFDAE3EF), onSurfaceVariant = Color(0xFF3F4851),
    inverseSurface = Color(0xFF2C3136), inverseOnSurface = Color(0xFFEDF1F7),
    outline = Color(0xFF6F7882), outlineVariant = Color(0xFFBEC7D2),
    surfaceBright = Color(0xFFF7F9FF), surfaceDim = Color(0xFFD6DAE1),
    surfaceContainer = Color(0xFFEAEEF5), surfaceContainerHigh = Color(0xFFE4E8EF), surfaceContainerHighest = Color(0xFFDFE3E9),
    surfaceContainerLow = Color(0xFFF0F4FA), surfaceContainerLowest = Color(0xFFFFFFFF),
)

private val ROSE = lightColorScheme(
    primary = Color(0xFF9A4059), onPrimary = Color(0xFFFFFFFF), primaryContainer = Color(0xFFFFD9DF),
    onPrimaryContainer = Color(0xFF7C2942), inversePrimary = Color(0xFFFFB1C2),
    secondary = Color(0xFF75565C), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFD9DF), onSecondaryContainer = Color(0xFF5B3F45),
    tertiary = Color(0xFF845325), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDCC1), onTertiaryContainer = Color(0xFF683C0F),
    background = Color(0xFFFFF8F7), onBackground = Color(0xFF24191B),
    surface = Color(0xFFFFF8F7), onSurface = Color(0xFF24191B),
    surfaceVariant = Color(0xFFFADBE0), onSurfaceVariant = Color(0xFF564145),
    inverseSurface = Color(0xFF3A2D2F), inverseOnSurface = Color(0xFFFFECEE),
    outline = Color(0xFF8A7175), outlineVariant = Color(0xFFDDBFC4),
    surfaceBright = Color(0xFFFFF8F7), surfaceDim = Color(0xFFEAD5D8),
    surfaceContainer = Color(0xFFFFE9EB), surfaceContainerHigh = Color(0xFFF9E3E6), surfaceContainerHighest = Color(0xFFF3DDE0),
    surfaceContainerLow = Color(0xFFFFF0F1), surfaceContainerLowest = Color(0xFFFFFFFF),
)

private val MIDNIGHT = darkColorScheme(
    primary = Color(0xFFF4BE55), onPrimary = Color(0xFF412D00), primaryContainer = Color(0xFF5E4200),
    onPrimaryContainer = Color(0xFFFFDEA7), inversePrimary = Color(0xFF7C5800),
    secondary = Color(0xFFC3C5DD), onSecondary = Color(0xFF2C2F42),
    secondaryContainer = Color(0xFF434659), onSecondaryContainer = Color(0xFFDFE1F9),
    tertiary = Color(0xFFF7B3D3), onTertiary = Color(0xFF4E203A),
    tertiaryContainer = Color(0xFF693651), onTertiaryContainer = Color(0xFFFFD8E8),
    background = Color(0xFF0E1226), onBackground = Color(0xFFDEE1FD),
    surface = Color(0xFF0E1226), onSurface = Color(0xFFDEE1FD),
    surfaceVariant = Color(0xFF404562), onSurfaceVariant = Color(0xFFC0C4E7),
    inverseSurface = Color(0xFFDEE1FD), inverseOnSurface = Color(0xFF2C2F44),
    outline = Color(0xFF8A8FAF), outlineVariant = Color(0xFF404562),
    surfaceBright = Color(0xFF34384E), surfaceDim = Color(0xFF0E1226),
    surfaceContainer = Color(0xFF1B1E33), surfaceContainerHigh = Color(0xFF25293E), surfaceContainerHighest = Color(0xFF303349),
    surfaceContainerLow = Color(0xFF171A2F), surfaceContainerLowest = Color(0xFF090D20),
)

private val FOREST = darkColorScheme(
    primary = Color(0xFF9CD49F), onPrimary = Color(0xFF003913), primaryContainer = Color(0xFF1D5128),
    onPrimaryContainer = Color(0xFFB8F1B9), inversePrimary = Color(0xFF36693E),
    secondary = Color(0xFFB8CCB5), onSecondary = Color(0xFF243425),
    secondaryContainer = Color(0xFF3A4B3A), onSecondaryContainer = Color(0xFFD4E8D1),
    tertiary = Color(0xFF8DD1DD), onTertiary = Color(0xFF00363D),
    tertiaryContainer = Color(0xFF004F58), onTertiaryContainer = Color(0xFFA9EEFA),
    background = Color(0xFF0E150E), onBackground = Color(0xFFDCE5D8),
    surface = Color(0xFF0E150E), onSurface = Color(0xFFDCE5D8),
    surfaceVariant = Color(0xFF3D4A3C), onSurfaceVariant = Color(0xFFBCCBB9),
    inverseSurface = Color(0xFFDCE5D8), inverseOnSurface = Color(0xFF2A322A),
    outline = Color(0xFF869584), outlineVariant = Color(0xFF3D4A3C),
    surfaceBright = Color(0xFF333B32), surfaceDim = Color(0xFF0E150E),
    surfaceContainer = Color(0xFF1A221A), surfaceContainerHigh = Color(0xFF242C24), surfaceContainerHighest = Color(0xFF2F372E),
    surfaceContainerLow = Color(0xFF161D16), surfaceContainerLowest = Color(0xFF091009),
)

private val EMBER = darkColorScheme(
    primary = Color(0xFFFFB77D), onPrimary = Color(0xFF4D2600), primaryContainer = Color(0xFF6E3900),
    onPrimaryContainer = Color(0xFFFFDCC3), inversePrimary = Color(0xFF904D00),
    secondary = Color(0xFFE3C0A6), onSecondary = Color(0xFF422C1A),
    secondaryContainer = Color(0xFF5A422E), onSecondaryContainer = Color(0xFFFFDCC3),
    tertiary = Color(0xFFFFB3B0), onTertiary = Color(0xFF532020),
    tertiaryContainer = Color(0xFF6F3635), onTertiaryContainer = Color(0xFFFFDAD8),
    background = Color(0xFF1C1108), onBackground = Color(0xFFF6DECE),
    surface = Color(0xFF1C1108), onSurface = Color(0xFFF6DECE),
    surfaceVariant = Color(0xFF584231), onSurfaceVariant = Color(0xFFE0C1AA),
    inverseSurface = Color(0xFFF6DECE), inverseOnSurface = Color(0xFF3C2D23),
    outline = Color(0xFFA78B77), outlineVariant = Color(0xFF584231),
    surfaceBright = Color(0xFF45362B), surfaceDim = Color(0xFF1C1108),
    surfaceContainer = Color(0xFF2A1D13), surfaceContainerHigh = Color(0xFF35271D), surfaceContainerHighest = Color(0xFF413227),
    surfaceContainerLow = Color(0xFF25190F), surfaceContainerLowest = Color(0xFF170C04),
)

private val BLACK = darkColorScheme(
    primary = Color(0xFFBCC4F6), onPrimary = Color(0xFF262D56), primaryContainer = Color(0xFF3C446E),
    onPrimaryContainer = Color(0xFFDEE1FF), inversePrimary = Color(0xFF545C88),
    secondary = Color(0xFFC3C5DD), onSecondary = Color(0xFF2C2F42),
    secondaryContainer = Color(0xFF434659), onSecondaryContainer = Color(0xFFDFE1F9),
    tertiary = Color(0xFFF0BE79), onTertiary = Color(0xFF452B00),
    tertiaryContainer = Color(0xFF614004), onTertiaryContainer = Color(0xFFFFDDB2),
    background = Color(0xFF000000), onBackground = Color(0xFFE5E1E5),
    surface = Color(0xFF000000), onSurface = Color(0xFFE5E1E5),
    surfaceVariant = Color(0xFF46464D), onSurfaceVariant = Color(0xFFC7C5CE),
    inverseSurface = Color(0xFFE5E1E5), inverseOnSurface = Color(0xFF303033),
    outline = Color(0xFF909098), outlineVariant = Color(0xFF46464D),
    surfaceBright = Color(0xFF39393B), surfaceDim = Color(0xFF000000),
    surfaceContainer = Color(0xFF1B1B1E), surfaceContainerHigh = Color(0xFF242326), surfaceContainerHighest = Color(0xFF2C2C2E),
    surfaceContainerLow = Color(0xFF131315), surfaceContainerLowest = Color(0xFF000000),
)
