package com.instagrum.local.ui

import androidx.compose.animation.core.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Scrim = Color.Black.copy(alpha = .58f)
private val Night = Color(0xFF0C1014)
private val Raised = Color(0xFF25292E)
private val Link = Color(0xFF8EA9FF)
private val Blue = Color(0xFF4A5DF9)
private val DarkScheme = darkColorScheme(
    primary = Link, onPrimary = Night, primaryContainer = Color(0xFF223355), onPrimaryContainer = Color.White,
    secondary = Color.White, onSecondary = Night, secondaryContainer = Raised, onSecondaryContainer = Color.White,
    tertiary = Link, background = Night, onBackground = Color.White, surface = Night,
    surfaceContainer = Color(0xFF1D2126), surfaceContainerHigh = Raised,
    surfaceVariant = Raised, onSurface = Color.White, surfaceTint = Color.Transparent,
    onSurfaceVariant = Color(0xFFABB0B6), outline = Color(0xFF85898D), outlineVariant = Color(0xFF2D3236)
)
private val LightScheme = lightColorScheme(
    primary = Blue, onPrimary = Color.White, primaryContainer = Color(0xFFE3EAFF), onPrimaryContainer = Night,
    secondary = Night, onSecondary = Color.White, secondaryContainer = Color(0xFFEFEFF3), onSecondaryContainer = Night,
    tertiary = Blue, background = Color.White, onBackground = Color.Black, surface = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFFF0F1F4), onSurface = Color.Black, onSurfaceVariant = Color(0xFF626568),
    outline = Color(0xFF777B80), outlineVariant = Color(0xFFE3E4E6)
)

@Composable
internal fun actionColors() = ButtonDefaults.buttonColors(containerColor = Blue, contentColor = Color.White)

private val AppType = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp)
)

// Compose's animation clock follows Android duration scale, including zero.
object Motion {
    private val curve = CubicBezierEasing(.2f, 0f, 0f, 1f)
    fun <T> screen() = tween<T>(280, easing = curve)
    fun <T> tab() = tween<T>(200, easing = curve)
    fun <T> quick() = tween<T>(115, easing = curve)
    fun <T> pop() = spring<T>(dampingRatio = .68f, stiffness = 840f)
    fun <T> settle() = spring<T>(dampingRatio = .88f, stiffness = 650f)
}

@Composable
fun InstaTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, typography = AppType, content = content)
}
