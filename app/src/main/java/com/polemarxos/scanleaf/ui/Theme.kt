package com.polemarxos.scanleaf.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.polemarxos.scanleaf.data.ThemeMode

/** The green of the icon's camera corners: page edges and handles. */
val Mint = Color(0xFF4FE0A0)

private val Light = lightColorScheme(
    primary = Color(0xFF0B7A53), onPrimary = Color.White,
    primaryContainer = Color(0xFFC9F2DF), onPrimaryContainer = Color(0xFF00351F),
    secondary = Color(0xFF1F5673), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E8F3), onSecondaryContainer = Color(0xFF0E2A3A),
    tertiary = Color(0xFF7A5900), tertiaryContainer = Color(0xFFFFE8B8), onTertiaryContainer = Color(0xFF261A00),
    background = Color(0xFFF7FAF8), surface = Color(0xFFF7FAF8),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F5F2), surfaceContainer = Color(0xFFEAF0ED),
    surfaceContainerHigh = Color(0xFFE4EBE7), surfaceContainerHighest = Color(0xFFDEE6E2),
    surfaceVariant = Color(0xFFDEE6E2), onSurfaceVariant = Color(0xFF414A46), outline = Color(0xFF6F7A75), outlineVariant = Color(0xFFC0CAC5),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF6EE0AE), onPrimary = Color(0xFF003824),
    primaryContainer = Color(0xFF0A5239), onPrimaryContainer = Color(0xFFC9F2DF),
    secondary = Color(0xFFA5CDE4), onSecondary = Color(0xFF0A3447),
    secondaryContainer = Color(0xFF1C4358), onSecondaryContainer = Color(0xFFD5E8F3),
    tertiary = Color(0xFFF3C04D), tertiaryContainer = Color(0xFF5C4300), onTertiaryContainer = Color(0xFFFFE8B8),
    background = Color(0xFF0E1417), surface = Color(0xFF0E1417),
    surfaceContainerLowest = Color(0xFF090F12), surfaceContainerLow = Color(0xFF151C20), surfaceContainer = Color(0xFF192125),
    surfaceContainerHigh = Color(0xFF232B30), surfaceContainerHighest = Color(0xFF2E363B),
    surfaceVariant = Color(0xFF2E363B), onSurfaceVariant = Color(0xFFC0CAC5), outline = Color(0xFF8A948F), outlineVariant = Color(0xFF404A46),
)

@Composable
fun ScanTheme(mode: ThemeMode, dynamic: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val c = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
