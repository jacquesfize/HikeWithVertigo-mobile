package io.github.jacquesfize.hikewithvertigo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.jacquesfize.hikewithvertigo.core.Equipment
import io.github.jacquesfize.hikewithvertigo.core.LEVEL_WIDTH

/** Line drawings on a 24 x 24 grid, those of web/src/components/AppIcon.vue. */
internal enum class AppIcon(private val drawing: String) {
    FILE("M6 3h8l5 5v13H6zM14 3v5h5M12.5 18v-6.5M9.5 14l3-3 3 3"),
    GPX("M3 21h11a3.5 3.5 0 0 0 0-7H6M16.5 11c-3-3-4.5-4.5-4.5-6a4.5 4 0 0 1 9 0c0 1.5-1.5 3-4.5 6zM16.5 5h.01"),
    PRINT("M7 9V3h10v6M7 17H4V9h16v8h-3M7 14h10v7H7z"),
    IMAGE("M3 5h18v14H3zM3 16l5-5 4 4 3-3 6 6M15.5 9h.01"),
    PREVIOUS("M15 5l-7 7 7 7"),
    NEXT("M9 5l7 7-7 7"),
    DOWN("M5 9l7 7 7-7"),
    UP("M5 16l7-7 7 7"),
    WHOLE("M5.5 16.5a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM18.5 3.5a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM7.5 18.5H15a3.25 3.25 0 0 0 0-6.5H9a3.25 3.25 0 0 1 0-6.5h7.5"),
    FULLSCREEN("M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"),
    FULLSCREEN_EXIT("M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5"),
    CONTOURS("M10 3.5c5-1.5 11 2 11 7.5 0 6-5 10-10.5 9.5C5.5 20 3 16.5 3 12.5S6 4.7 10 3.5zM11.5 8.5c3-.7 5 .7 5 3 0 2.8-2.5 4.5-5 4.3s-4-1.6-4-3.3 1.5-3.4 4-4z"),
    PLANTS("M9 3l5 7h-2.5l4 6H2.5l4-6H4zM9 16v5M15.5 21h6l-1-3.5-2.5-1.5-2 2z"),
    DISTANCE("M3 12h18M7 8l-4 4 4 4M17 8l4 4-4 4"),
    ASCENT("M5 19L19 5M9 5h10v10"),
    DESCENT("M5 5l14 14M19 9v10H9"),
    ALTITUDE("M2 19L9 6l4.5 8L16 10l6 9z"),
    LOCATE("M12 6a6 6 0 1 0 0 12 6 6 0 0 0 0-12zM12 2v4M12 18v4M2 12h4M18 12h4M12 12h.01"),
    INFO("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 11v5.5M12 7.5h.01"),
    OFFLINE("M12 3v12M7 10l5 5 5-5M4 20h16"),
    MENU("M4 6h16M4 12h16M4 18h16"),
    CLOSE("M6 6l12 12M18 6L6 18"),
    WALK("M13.5 5.4a1.3 1.3 0 1 0 0-2.6 1.3 1.3 0 0 0 0 2.6zM12.5 8.5L10.5 14l3.5 2.5V21M10.5 14L8 21M12.5 8.5L8.5 10 7 13M12.5 8.5l2.5 3.5 3 1"),
    LAYERS("M12 3l9 5-9 5-9-5zM3 12.5l9 5 9-5M3 17l9 5 9-5"),
    PLUS("M12 5v14M5 12h14"),
    MINUS("M5 12h14"),
    PLAY("M8 5.5v13l10.5-6.5z"),
    PAUSE("M9 6v12M15 6v12");

    val image: ImageVector by lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            PathParser().parsePathString(drawing).toNodes(),
            stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
}

/** Decorative: the button around it carries the words. */
@Composable
internal fun AppIcon(icon: AppIcon, modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = Palette.Ink) =
    Icon(icon.image, null, modifier.size(size), tint)

private val EQUIPMENT_DRAWINGS = mapOf(
    // Carabiner, ladder, rope between two anchors, handrail, hanging footbridge, stone arch
    Equipment.VIA_FERRATA to "M7 13v3a5 5 0 0 0 10 0V8A5 5 0 0 0 7 8l4 5",
    Equipment.LADDER to "M8 3v18M16 3v18M8 7.5h8M8 12h8M8 16.5h8",
    Equipment.CABLE to "M7.5 17.5c6 0 3-11 9-11M2.5 17.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M16.5 6.5a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0",
    Equipment.ASSISTED to "M3 7h18M6 7v13M12 7v13M18 7v13",
    Equipment.BRIDGE to "M4 5v14M20 5v14M2 16h20M4 6c4 7 12 7 16 0M12 11.5V16",
    Equipment.ROAD_BRIDGE to "M2 7h20M3.5 7v12M20.5 7v12M6.5 19a5.5 7 0 0 1 11 0",
)
private val equipmentPaths by lazy { EQUIPMENT_DRAWINGS.mapValues { PathParser().parsePathString(it.value).toPath() } }

/** Draws the symbol alone, its grid of 24 units scaled by [scale] from [topLeft]. */
internal fun DrawScope.equipmentSymbol(kind: Equipment, topLeft: Offset, scale: Float, width: Float) = withTransform({
    translate(topLeft.x, topLeft.y)
    scale(scale, scale, Offset.Zero)
}) {
    drawPath(equipmentPaths.getValue(kind), Palette.Ink, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Same look as the marks on the 3D map. */
@Composable
internal fun EquipmentIcon(kind: Equipment) = Canvas(Modifier.size(20.dp)) { equipmentIcon(kind, size.width / 32) }

/** 32 [u] wide. */
internal fun DrawScope.equipmentIcon(kind: Equipment, u: Float) {
    val corner = Offset(u, u)
    val side = Size(30 * u, 30 * u)
    drawRoundRect(Color.White, corner, side, CornerRadius(6 * u))
    drawRoundRect(Palette.Ink, corner, side, CornerRadius(6 * u), Stroke(2 * u))
    equipmentSymbol(kind, Offset(4 * u, 4 * u), u, 2.4f)
}

/** A piece of trail as drawn on the profile: dark casing, colour and width by level. */
@Composable
internal fun LevelMark(level: Int, modifier: Modifier = Modifier) = Canvas(modifier.size(28.dp, 14.dp)) { levelMark(level, size.width / 28) }

/** 28 [u] wide, 14 high. */
internal fun DrawScope.levelMark(level: Int, u: Float) {
    val ends = Offset(5 * u, 7 * u) to Offset(23 * u, 7 * u)
    val width = LEVEL_WIDTH[level].toFloat() * 3.2f * u
    drawLine(Palette.Ink, ends.first, ends.second, width + 2 * u, StrokeCap.Round)
    drawLine(Palette.level(level), ends.first, ends.second, width, StrokeCap.Round)
}
