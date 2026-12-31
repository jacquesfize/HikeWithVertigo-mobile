package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.jacquesfize.hikewithvertigo.R
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_COLORS

/** Same values as web/src/styles/main.css. */
internal object Palette {
    val Ground = Color(0xFFEEF2EC)
    val Panel = Color.White
    val Line = Color(0xFFCFD8CB)
    val Ink = Color(0xFF12343B)
    val InkSoft = Color(0xFF3B5A61)
    /** Text on it is white and bold (2.7:1, below WCAG AA: a deliberate choice). */
    val Primary = Color(0xFF6AB04C)
    /** Same hue, dark enough for text and outlines on white. */
    val PrimaryDark = Color(0xFF3F7429)
    /** Share of the route that is exposed. */
    val Exposed = Color(0xFFE67E22)
    /** Below the curve of the profile. */
    val Hill = Color(0xFFE3E9E0)
    /** The person, on the map and the profile. */
    val Here = Color(0xFF1F5FE0)
    val Scrim = Color(0x8C12343B)
    fun level(level: Int) = Color(LEVEL_COLORS[level])
}

/** One radius everywhere. */
internal val Corners = RoundedCornerShape(5.dp)

@OptIn(ExperimentalTextApi::class)
private val Overpass = FontFamily(
    listOf(400, 500, 600, 700, 800).map {
        Font(R.font.overpass, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

internal object Type {
    /** Figures of equal width, so that they do not jump while the finger follows the profile. */
    val Body = TextStyle(
        color = Palette.Ink, fontFamily = Overpass, fontSize = 16.sp, lineHeight = 1.4.em, fontFeatureSettings = "tnum",
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
    val Small = Body.copy(fontSize = 14.sp)
    val Tiny = Body.copy(fontSize = 12.sp)
    val Title = Body.copy(fontSize = 18.sp, lineHeight = 1.25.em, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)
    val Hero = Body.copy(fontSize = 32.sp, lineHeight = 1.1.em, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.02).em)
}

/** Light only, like the web app. */
@Composable
internal fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Palette.Primary, onPrimary = Color.White, background = Palette.Ground, onBackground = Palette.Ink,
            surface = Palette.Panel, onSurface = Palette.Ink, onSurfaceVariant = Palette.InkSoft, outline = Palette.Line,
        ),
        shapes = Shapes(Corners, Corners, Corners, Corners, Corners),
        typography = Typography(bodyLarge = Type.Body, bodyMedium = Type.Body, labelLarge = Type.Body),
    ) {
        CompositionLocalProvider(LocalTextStyle provides Type.Body, content = content)
    }
}
