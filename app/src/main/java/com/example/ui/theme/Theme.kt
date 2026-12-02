package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
  primary = CobaltLight,
  onPrimary = Color(0xFF071330),
  primaryContainer = CobaltContainerDark,
  onPrimaryContainer = Color(0xFFDBE6FF),
  secondary = TealLight,
  onSecondary = Color(0xFF03231F),
  secondaryContainer = TealContainerDark,
  onSecondaryContainer = Color(0xFFCCFBF1),
  tertiary = AmberLight,
  onTertiary = Color(0xFF2E1700),
  tertiaryContainer = AmberContainerDark,
  onTertiaryContainer = Color(0xFFFEF3C7),
  background = ObsidianBg,
  onBackground = TextDarkPrimary,
  surface = ObsidianSurface,
  onSurface = TextDarkPrimary,
  surfaceVariant = ObsidianSurfaceVariant,
  onSurfaceVariant = TextDarkSecondary,
  outline = SlateBorderDark,
  error = ErrorRed,
)

private val LightColorScheme = lightColorScheme(
  primary = CobaltPrimary,
  onPrimary = Color.White,
  primaryContainer = CobaltContainerLight,
  onPrimaryContainer = Color(0xFF091B4C),
  secondary = TealSecondary,
  onSecondary = Color.White,
  secondaryContainer = TealContainerLight,
  onSecondaryContainer = Color(0xFF042F2E),
  tertiary = AmberTertiary,
  onTertiary = Color.White,
  tertiaryContainer = AmberContainerLight,
  onTertiaryContainer = Color(0xFF451A03),
  background = BlueprintBg,
  onBackground = TextLightPrimary,
  surface = BlueprintSurface,
  onSurface = TextLightPrimary,
  surfaceVariant = BlueprintSurfaceVariant,
  onSurfaceVariant = TextLightSecondary,
  outline = SlateBorderLight,
  error = ErrorRed,
)

private val WhmShapes = Shapes(
  extraSmall = RoundedCornerShape(6.dp),
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(18.dp),
  extraLarge = RoundedCornerShape(24.dp),
)

/** Корневая тема Material Design 3 приложения WHM Maker с поддержкой светлой и тёмной схем. */
@Composable
fun WhmMakerTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  MaterialTheme(
    colorScheme = colorScheme,
    typography = WhmTypography,
    shapes = WhmShapes,
    content = content,
  )
}
