package com.stretchbox.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object StretchColors {
    val Background = Color(0xFF09090B)
    val Surface = Color(0xFF121215)
    val SurfaceElevated = Color(0xFF1A1A1F)
    val Border = Color(0xFF27272A)
    val TextPrimary = Color(0xFFFAFAFA)
    val TextSecondary = Color(0xFFA1A1AA)
    val ActiveGreen = Color(0xFF22C55E)
    val WatchdogAmber = Color(0xFFF59E0B)
    val ErrorRed = Color(0xFFEF4444)
}

val MonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    color = StretchColors.TextPrimary,
)

private val StretchDarkColorScheme = darkColorScheme(
    primary = StretchColors.ActiveGreen,
    onPrimary = StretchColors.Background,
    secondary = StretchColors.WatchdogAmber,
    onSecondary = StretchColors.Background,
    error = StretchColors.ErrorRed,
    onError = StretchColors.TextPrimary,
    background = StretchColors.Background,
    onBackground = StretchColors.TextPrimary,
    surface = StretchColors.Surface,
    onSurface = StretchColors.TextPrimary,
    surfaceVariant = StretchColors.SurfaceElevated,
    onSurfaceVariant = StretchColors.TextSecondary,
    outline = StretchColors.Border,
    outlineVariant = StretchColors.Border,
)

private val StretchTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = StretchColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = StretchColors.TextPrimary,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = StretchColors.TextPrimary,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = StretchColors.TextSecondary,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = StretchColors.TextSecondary,
    ),
)

@Composable
fun StretchBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StretchDarkColorScheme,
        typography = StretchTypography,
        content = content,
    )
}

@Composable
fun HairlineCard(
    modifier: Modifier = Modifier,
    containerColor: Color = StretchColors.Surface,
    borderColor: Color = StretchColors.Border,
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}
