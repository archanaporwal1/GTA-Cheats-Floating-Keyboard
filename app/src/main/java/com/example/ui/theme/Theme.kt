package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkColorScheme =
  darkColorScheme(
    primary = NeonEmerald,
    onPrimary = OnNeonEmerald,
    primaryContainer = NeonEmeraldContainer,
    onPrimaryContainer = OnNeonEmeraldContainer,
    secondary = AmberGold,
    onSecondary = OnAmberGold,
    secondaryContainer = AmberGoldContainer,
    onSecondaryContainer = OnAmberGoldContainer,
    tertiary = CyanPulse,
    onTertiary = OnCyanPulse,
    tertiaryContainer = CyanPulseContainer,
    onTertiaryContainer = OnCyanPulseContainer,
    error = CrimsonAlert,
    onError = OnCrimsonAlert,
    errorContainer = CrimsonAlertContainer,
    onErrorContainer = OnCrimsonAlertContainer,
    background = ObsidianBg,
    onBackground = ObsidianOnSurface,
    surface = ObsidianSurface,
    onSurface = ObsidianOnSurface,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = ObsidianOnSurfaceVariant,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceVariant,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    outline = ObsidianOutline,
  )

private val LightColorScheme =
  lightColorScheme(
    primary = LightEmerald,
    onPrimary = OnLightEmerald,
    primaryContainer = LightEmeraldContainer,
    onPrimaryContainer = OnLightEmeraldContainer,
    secondary = LightAmber,
    onSecondary = OnLightAmber,
    secondaryContainer = LightAmberContainer,
    onSecondaryContainer = OnLightAmberContainer,
    tertiary = LightCyan,
    onTertiary = OnLightCyan,
    tertiaryContainer = LightCyanContainer,
    onTertiaryContainer = OnLightCyanContainer,
    error = LightCrimson,
    onError = OnLightCrimson,
    errorContainer = LightCrimsonContainer,
    onErrorContainer = OnLightCrimsonContainer,
    background = LightBg,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightBg,
    surfaceContainer = LightSurfaceVariant,
    surfaceContainerHigh = LightSurfaceHigh,
    outline = LightOutline,
  )

val TacticalShapes =
  Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

@Composable
fun GtaCheatsTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window
      if (window != null) {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !darkTheme
        controller.isAppearanceLightNavigationBars = !darkTheme
      }
    }
  }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = TacticalShapes,
    content = content,
  )
}
