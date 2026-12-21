package ru.doctorakb.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

val OledBackground = Color(0xFF090B0E)
val GlassSurface = Color(0xFF12161D)
val ElectricCyan = Color(0xFF00E5FF)
val EmeraldGreen = Color(0xFF00E676)
val WarningAmber = Color(0xFFFFB300)
val ThermalCoral = Color(0xFFFF5252)
val GlassOutline = Color.White.copy(alpha = 0.08f)

private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

private fun premiumTypography() = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.tabular(), displayMedium = t.displayMedium.tabular(),
        displaySmall = t.displaySmall.tabular(), headlineLarge = t.headlineLarge.tabular(),
        headlineMedium = t.headlineMedium.tabular(), headlineSmall = t.headlineSmall.tabular(),
        titleLarge = t.titleLarge.tabular(), titleMedium = t.titleMedium.tabular(),
        titleSmall = t.titleSmall.tabular(), bodyLarge = t.bodyLarge.tabular(),
        bodyMedium = t.bodyMedium.tabular(), bodySmall = t.bodySmall.tabular(),
        labelLarge = t.labelLarge.tabular(), labelMedium = t.labelMedium.tabular(),
        labelSmall = t.labelSmall.tabular()
    )
}

@Composable
fun DoctorTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = ElectricCyan,
        onPrimary = Color(0xFF001418),
        secondary = EmeraldGreen,
        onSecondary = Color(0xFF002015),
        tertiary = WarningAmber,
        error = ThermalCoral,
        background = OledBackground,
        onBackground = Color(0xFFEAF1F7),
        surface = GlassSurface,
        surfaceContainerLow = GlassSurface,
        surfaceContainer = GlassSurface,
        surfaceContainerHigh = Color(0xFF171D26),
        onSurface = Color(0xFFEAF1F7),
        surfaceVariant = Color(0xFF1A2029),
        onSurfaceVariant = Color(0xFFA8B4C2),
        outline = GlassOutline
    )
    MaterialTheme(
        colorScheme = colors,
        typography = premiumTypography(),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(24.dp)
        ),
        content = content
    )
}
