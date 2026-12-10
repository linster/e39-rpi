package ca.stefanm.ibus.gui.apps.weather.impl.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Strongly typed weather icon set covering every Environment Canada condition (`00`–`48`),
 * rendered via resolution-independent Compose Canvas vectors so icons stay crisp at both
 * `320×170` (CardputerZero) and `400×234` / `1920×1080` (#171).
 */
enum class WeatherIcon {
    SUNNY,
    PARTLY_CLOUDY_DAY,
    MOSTLY_CLOUDY_DAY,
    CLEAR_NIGHT,
    PARTLY_CLOUDY_NIGHT,
    MOSTLY_CLOUDY_NIGHT,
    CLOUDY,
    SHOWERS_DAY,
    SHOWERS_NIGHT,
    MIXED_DAY,
    MIXED_NIGHT,
    FLURRIES_DAY,
    FLURRIES_NIGHT,
    THUNDERSTORM_DAY,
    THUNDERSTORM_NIGHT,
    LIGHT_RAIN,
    RAIN,
    HEAVY_RAIN,
    DRIZZLE,
    FREEZING_RAIN,
    RAIN_SNOW,
    LIGHT_SNOW,
    SNOW,
    HEAVY_SNOW,
    BLOWING_SNOW,
    ICE_CRYSTALS,
    HAIL,
    THUNDERSTORM,
    THUNDERSTORM_HAIL,
    FOG,
    HAZE,
    SMOKE,
    WINDY,
    FUNNEL_CLOUD,
    TORNADO,
    SANDSTORM,
    UNKNOWN,
}

/**
 * Exhaustive mapping for all Environment and Climate Change Canada weather icon codes (`00`–`48`)
 * matching `michaeldavie/env_canada` and ECCC's official citypage icon specification (#171).
 */
object EnvCanadaIconMapper {

    data class IconDescriptor(
        val code: Int,
        val description: String,
        val icon: WeatherIcon,
    ) {
        val formattedCode: String get() = "%02d".format(code)
    }

    val ALL_CODES: List<IconDescriptor> = listOf(
        // Daytime (00..28)
        IconDescriptor(0, "Sunny", WeatherIcon.SUNNY),
        IconDescriptor(1, "Mainly sunny", WeatherIcon.PARTLY_CLOUDY_DAY),
        IconDescriptor(2, "Partly cloudy", WeatherIcon.PARTLY_CLOUDY_DAY),
        IconDescriptor(3, "Mainly cloudy", WeatherIcon.MOSTLY_CLOUDY_DAY),
        IconDescriptor(4, "Increasing cloudiness", WeatherIcon.MOSTLY_CLOUDY_DAY),
        IconDescriptor(5, "Clearing", WeatherIcon.PARTLY_CLOUDY_DAY),
        IconDescriptor(6, "Chance of showers", WeatherIcon.SHOWERS_DAY),
        IconDescriptor(7, "Chance of rain or flurries", WeatherIcon.MIXED_DAY),
        IconDescriptor(8, "Chance of flurries", WeatherIcon.FLURRIES_DAY),
        IconDescriptor(9, "Chance of thunderstorms", WeatherIcon.THUNDERSTORM_DAY),
        IconDescriptor(10, "Cloudy", WeatherIcon.CLOUDY),
        IconDescriptor(11, "Light precipitation", WeatherIcon.LIGHT_RAIN),
        IconDescriptor(12, "Rain / showers", WeatherIcon.RAIN),
        IconDescriptor(13, "Heavy rain", WeatherIcon.HEAVY_RAIN),
        IconDescriptor(14, "Freezing rain", WeatherIcon.FREEZING_RAIN),
        IconDescriptor(15, "Rain and snow", WeatherIcon.RAIN_SNOW),
        IconDescriptor(16, "Light snow / flurries", WeatherIcon.LIGHT_SNOW),
        IconDescriptor(17, "Snow", WeatherIcon.SNOW),
        IconDescriptor(18, "Heavy snow", WeatherIcon.HEAVY_SNOW),
        IconDescriptor(19, "Thunderstorm", WeatherIcon.THUNDERSTORM),
        IconDescriptor(20, "Overcast", WeatherIcon.CLOUDY),
        IconDescriptor(21, "Overcast", WeatherIcon.CLOUDY),
        IconDescriptor(22, "Mix of sun and cloud", WeatherIcon.PARTLY_CLOUDY_DAY),
        IconDescriptor(23, "Haze", WeatherIcon.HAZE),
        IconDescriptor(24, "Fog / mist", WeatherIcon.FOG),
        IconDescriptor(25, "Drifting snow", WeatherIcon.BLOWING_SNOW),
        IconDescriptor(26, "Ice crystals", WeatherIcon.ICE_CRYSTALS),
        IconDescriptor(27, "Hail", WeatherIcon.HAIL),
        IconDescriptor(28, "Drizzle", WeatherIcon.DRIZZLE),
        // Nighttime (29..39)
        IconDescriptor(29, "Not available", WeatherIcon.UNKNOWN),
        IconDescriptor(30, "Clear (night)", WeatherIcon.CLEAR_NIGHT),
        IconDescriptor(31, "A few clouds (night)", WeatherIcon.PARTLY_CLOUDY_NIGHT),
        IconDescriptor(32, "Partly cloudy (night)", WeatherIcon.PARTLY_CLOUDY_NIGHT),
        IconDescriptor(33, "Mostly cloudy (night)", WeatherIcon.MOSTLY_CLOUDY_NIGHT),
        IconDescriptor(34, "Increasing cloudiness (night)", WeatherIcon.MOSTLY_CLOUDY_NIGHT),
        IconDescriptor(35, "Clearing (night)", WeatherIcon.PARTLY_CLOUDY_NIGHT),
        IconDescriptor(36, "Chance of showers (night)", WeatherIcon.SHOWERS_NIGHT),
        IconDescriptor(37, "Chance of rain or flurries (night)", WeatherIcon.MIXED_NIGHT),
        IconDescriptor(38, "Chance of flurries (night)", WeatherIcon.FLURRIES_NIGHT),
        IconDescriptor(39, "Chance of thunderstorms (night)", WeatherIcon.THUNDERSTORM_NIGHT),
        // Special / severe (40..48)
        IconDescriptor(40, "Blowing snow", WeatherIcon.BLOWING_SNOW),
        IconDescriptor(41, "Funnel cloud", WeatherIcon.FUNNEL_CLOUD),
        IconDescriptor(42, "Tornado", WeatherIcon.TORNADO),
        IconDescriptor(43, "Windy", WeatherIcon.WINDY),
        IconDescriptor(44, "Smoke", WeatherIcon.SMOKE),
        IconDescriptor(45, "Sandstorm / dust", WeatherIcon.SANDSTORM),
        IconDescriptor(46, "Thunderstorm with hail", WeatherIcon.THUNDERSTORM_HAIL),
        IconDescriptor(47, "Thunderstorm with dust", WeatherIcon.THUNDERSTORM),
        IconDescriptor(48, "Waterspout", WeatherIcon.TORNADO),
    )

    private val byCode: Map<Int, IconDescriptor> = ALL_CODES.associateBy { it.code }

    fun descriptor(code: Int?): IconDescriptor? = code?.let { byCode[it] }

    fun fromCode(code: Int?): WeatherIcon = descriptor(code)?.icon ?: WeatherIcon.UNKNOWN

    fun describe(code: Int?): String = descriptor(code)?.description ?: "Unknown"
}

/** Render an Environment Canada numeric icon code (`00`–`48`) as a crisp vector weather graphic. */
@Composable
fun WeatherIconGraphic(
    iconCode: Int?,
    modifier: Modifier = Modifier.size(36.dp),
) {
    WeatherIconGraphic(icon = EnvCanadaIconMapper.fromCode(iconCode), modifier = modifier)
}

/** Render a [WeatherIcon] via Compose Canvas (multi-color, legible on dark BMW themes). */
@Composable
fun WeatherIconGraphic(
    icon: WeatherIcon,
    modifier: Modifier = Modifier.size(36.dp),
) {
    val sunColor = Color(0xFFFFCA28)
    val moonColor = Color(0xFFFFE082)
    val cloudLight = Color(0xFFE3F2FD)
    val cloudMid = Color(0xFFB0BEC5)
    val cloudDark = Color(0xFF78909C)
    val rainColor = Color(0xFF4FC3F7)
    val snowColor = Color(0xFFFFFFFF)
    val iceColor = Color(0xFF80DEEA)
    val boltColor = Color(0xFFFFD54F)
    val fogColor = Color(0xFFCFD8DC)
    val hazeColor = Color(0xFFFFB74D)
    val smokeColor = Color(0xFFA1887F)
    val dangerColor = Color(0xFFEF5350)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = minOf(w, h)

        when (icon) {
            WeatherIcon.SUNNY -> drawSun(Offset(w * 0.5f, h * 0.5f), s * 0.24f, sunColor)
            WeatherIcon.PARTLY_CLOUDY_DAY -> {
                drawSun(Offset(w * 0.36f, h * 0.36f), s * 0.17f, sunColor)
                drawCloud(w * 0.22f, h * 0.42f, w * 0.66f, h * 0.38f, cloudLight)
            }
            WeatherIcon.MOSTLY_CLOUDY_DAY -> {
                drawSun(Offset(w * 0.32f, h * 0.32f), s * 0.14f, sunColor)
                drawCloud(w * 0.20f, h * 0.34f, w * 0.56f, h * 0.32f, cloudMid)
                drawCloud(w * 0.14f, h * 0.46f, w * 0.72f, h * 0.38f, cloudLight)
            }
            WeatherIcon.CLEAR_NIGHT -> drawMoon(Offset(w * 0.5f, h * 0.5f), s * 0.28f, moonColor)
            WeatherIcon.PARTLY_CLOUDY_NIGHT -> {
                drawMoon(Offset(w * 0.36f, h * 0.36f), s * 0.20f, moonColor)
                drawCloud(w * 0.22f, h * 0.44f, w * 0.66f, h * 0.36f, cloudLight)
            }
            WeatherIcon.MOSTLY_CLOUDY_NIGHT -> {
                drawMoon(Offset(w * 0.32f, h * 0.30f), s * 0.16f, moonColor)
                drawCloud(w * 0.18f, h * 0.36f, w * 0.56f, h * 0.32f, cloudMid)
                drawCloud(w * 0.14f, h * 0.48f, w * 0.72f, h * 0.36f, cloudLight)
            }
            WeatherIcon.CLOUDY -> {
                drawCloud(w * 0.24f, h * 0.28f, w * 0.58f, h * 0.34f, cloudMid)
                drawCloud(w * 0.12f, h * 0.42f, w * 0.74f, h * 0.40f, cloudLight)
            }
            WeatherIcon.SHOWERS_DAY -> {
                drawSun(Offset(w * 0.34f, h * 0.30f), s * 0.14f, sunColor)
                drawCloud(w * 0.18f, h * 0.32f, w * 0.68f, h * 0.34f, cloudLight)
                drawRainDrops(w, h, 3, rainColor)
            }
            WeatherIcon.SHOWERS_NIGHT -> {
                drawMoon(Offset(w * 0.34f, h * 0.30f), s * 0.16f, moonColor)
                drawCloud(w * 0.18f, h * 0.32f, w * 0.68f, h * 0.34f, cloudLight)
                drawRainDrops(w, h, 3, rainColor)
            }
            WeatherIcon.MIXED_DAY -> {
                drawSun(Offset(w * 0.32f, h * 0.28f), s * 0.13f, sunColor)
                drawCloud(w * 0.18f, h * 0.30f, w * 0.68f, h * 0.34f, cloudLight)
                drawRainDrops(w, h, 2, rainColor)
                drawSnowDots(w, h, 2, snowColor, offsetX = w * 0.12f)
            }
            WeatherIcon.MIXED_NIGHT -> {
                drawMoon(Offset(w * 0.32f, h * 0.28f), s * 0.15f, moonColor)
                drawCloud(w * 0.18f, h * 0.30f, w * 0.68f, h * 0.34f, cloudLight)
                drawRainDrops(w, h, 2, rainColor)
                drawSnowDots(w, h, 2, snowColor, offsetX = w * 0.12f)
            }
            WeatherIcon.FLURRIES_DAY -> {
                drawSun(Offset(w * 0.34f, h * 0.30f), s * 0.14f, sunColor)
                drawCloud(w * 0.18f, h * 0.32f, w * 0.68f, h * 0.34f, cloudLight)
                drawSnowDots(w, h, 3, snowColor)
            }
            WeatherIcon.FLURRIES_NIGHT -> {
                drawMoon(Offset(w * 0.34f, h * 0.30f), s * 0.16f, moonColor)
                drawCloud(w * 0.18f, h * 0.32f, w * 0.68f, h * 0.34f, cloudLight)
                drawSnowDots(w, h, 3, snowColor)
            }
            WeatherIcon.THUNDERSTORM_DAY -> {
                drawSun(Offset(w * 0.32f, h * 0.26f), s * 0.13f, sunColor)
                drawCloud(w * 0.16f, h * 0.28f, w * 0.70f, h * 0.34f, cloudDark)
                drawBolt(w * 0.48f, h * 0.56f, s * 0.34f, boltColor)
            }
            WeatherIcon.THUNDERSTORM_NIGHT -> {
                drawMoon(Offset(w * 0.32f, h * 0.26f), s * 0.15f, moonColor)
                drawCloud(w * 0.16f, h * 0.28f, w * 0.70f, h * 0.34f, cloudDark)
                drawBolt(w * 0.48f, h * 0.56f, s * 0.34f, boltColor)
            }
            WeatherIcon.DRIZZLE, WeatherIcon.LIGHT_RAIN -> {
                drawCloud(w * 0.14f, h * 0.22f, w * 0.72f, h * 0.38f, cloudMid)
                drawRainDrops(w, h, 2, rainColor)
            }
            WeatherIcon.RAIN -> {
                drawCloud(w * 0.14f, h * 0.20f, w * 0.72f, h * 0.38f, cloudDark)
                drawRainDrops(w, h, 3, rainColor)
            }
            WeatherIcon.HEAVY_RAIN -> {
                drawCloud(w * 0.12f, h * 0.18f, w * 0.76f, h * 0.38f, cloudDark)
                drawRainDrops(w, h, 4, rainColor)
            }
            WeatherIcon.FREEZING_RAIN -> {
                drawCloud(w * 0.14f, h * 0.20f, w * 0.72f, h * 0.36f, cloudDark)
                drawRainDrops(w, h, 2, iceColor)
                drawSnowDots(w, h, 2, iceColor, offsetX = w * 0.14f)
            }
            WeatherIcon.RAIN_SNOW -> {
                drawCloud(w * 0.14f, h * 0.20f, w * 0.72f, h * 0.36f, cloudMid)
                drawRainDrops(w, h, 2, rainColor)
                drawSnowDots(w, h, 2, snowColor, offsetX = w * 0.14f)
            }
            WeatherIcon.LIGHT_SNOW -> {
                drawCloud(w * 0.14f, h * 0.22f, w * 0.72f, h * 0.36f, cloudLight)
                drawSnowDots(w, h, 3, snowColor)
            }
            WeatherIcon.SNOW -> {
                drawCloud(w * 0.14f, h * 0.20f, w * 0.72f, h * 0.36f, cloudLight)
                drawSnowDots(w, h, 4, snowColor)
            }
            WeatherIcon.HEAVY_SNOW -> {
                drawCloud(w * 0.12f, h * 0.18f, w * 0.76f, h * 0.36f, cloudMid)
                drawSnowDots(w, h, 5, snowColor)
            }
            WeatherIcon.BLOWING_SNOW -> {
                drawWindLines(w, h * 0.75f, cloudLight)
                drawSnowDots(w, h, 4, snowColor)
            }
            WeatherIcon.ICE_CRYSTALS -> {
                drawSnowDots(w, h * 0.72f, 4, iceColor)
                drawSnowDots(w, h, 3, snowColor)
            }
            WeatherIcon.HAIL -> {
                drawCloud(w * 0.14f, h * 0.20f, w * 0.72f, h * 0.36f, cloudDark)
                drawHail(w, h, iceColor)
            }
            WeatherIcon.THUNDERSTORM -> {
                drawCloud(w * 0.12f, h * 0.18f, w * 0.76f, h * 0.38f, cloudDark)
                drawBolt(w * 0.48f, h * 0.52f, s * 0.38f, boltColor)
                drawRainDrops(w, h, 2, rainColor)
            }
            WeatherIcon.THUNDERSTORM_HAIL -> {
                drawCloud(w * 0.12f, h * 0.18f, w * 0.76f, h * 0.36f, cloudDark)
                drawBolt(w * 0.42f, h * 0.50f, s * 0.36f, boltColor)
                drawHail(w, h, iceColor)
            }
            WeatherIcon.FOG -> {
                drawCloud(w * 0.16f, h * 0.16f, w * 0.68f, h * 0.34f, cloudLight)
                drawHorizontalBars(w, h, fogColor, startY = 0.60f)
            }
            WeatherIcon.HAZE -> {
                drawSun(Offset(w * 0.5f, h * 0.36f), s * 0.16f, hazeColor)
                drawHorizontalBars(w, h, hazeColor, startY = 0.58f)
            }
            WeatherIcon.SMOKE -> {
                drawCloud(w * 0.16f, h * 0.18f, w * 0.68f, h * 0.36f, smokeColor)
                drawHorizontalBars(w, h, smokeColor, startY = 0.62f)
            }
            WeatherIcon.WINDY -> drawWindLines(w, h, cloudLight)
            WeatherIcon.FUNNEL_CLOUD -> drawTornado(w, h, cloudMid)
            WeatherIcon.TORNADO -> drawTornado(w, h, dangerColor)
            WeatherIcon.SANDSTORM -> {
                drawWindLines(w, h * 0.85f, hazeColor)
                drawSnowDots(w, h, 4, hazeColor)
            }
            WeatherIcon.UNKNOWN -> {
                drawCircle(
                    color = cloudMid,
                    radius = s * 0.32f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = Stroke(width = s * 0.08f),
                )
            }
        }
    }
}

private fun DrawScope.drawSun(center: Offset, radius: Float, color: Color) {
    drawCircle(color = color, radius = radius, center = center)
    val rayInner = radius * 1.32f
    val rayOuter = radius * 1.78f
    val strokeW = (radius * 0.24f).coerceAtLeast(1.5f)
    for (i in 0 until 8) {
        val angle = i * (PI / 4.0)
        val start = Offset(
            center.x + (cos(angle) * rayInner).toFloat(),
            center.y + (sin(angle) * rayInner).toFloat(),
        )
        val end = Offset(
            center.x + (cos(angle) * rayOuter).toFloat(),
            center.y + (sin(angle) * rayOuter).toFloat(),
        )
        drawLine(color = color, start = start, end = end, strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

private fun DrawScope.drawMoon(center: Offset, radius: Float, color: Color) {
    val path = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius))
    }
    val cutout = Path().apply {
        val offset = radius * 0.42f
        val r2 = radius * 0.86f
        addOval(androidx.compose.ui.geometry.Rect(center.x + offset - r2, center.y - offset * 0.45f - r2, center.x + offset + r2, center.y - offset * 0.45f + r2))
    }
    val crescent = Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, path, cutout)
    drawPath(crescent, color = color)
}

private fun DrawScope.drawCloud(left: Float, top: Float, width: Float, height: Float, color: Color) {
    val baseTop = top + height * 0.42f
    val baseH = height * 0.58f
    drawRoundRect(
        color = color,
        topLeft = Offset(left, baseTop),
        size = Size(width, baseH),
        cornerRadius = CornerRadius(baseH * 0.5f, baseH * 0.5f),
    )
    drawCircle(color = color, radius = height * 0.34f, center = Offset(left + width * 0.32f, top + height * 0.46f))
    drawCircle(color = color, radius = height * 0.42f, center = Offset(left + width * 0.58f, top + height * 0.38f))
}

private fun DrawScope.drawRainDrops(w: Float, h: Float, count: Int, color: Color) {
    val stroke = (minOf(w, h) * 0.07f).coerceAtLeast(1.5f)
    val startX = w * 0.26f
    val span = w * 0.48f
    for (i in 0 until count) {
        val frac = if (count == 1) 0.5f else i.toFloat() / (count - 1).toFloat()
        val x = startX + span * frac
        drawLine(
            color = color,
            start = Offset(x, h * 0.64f),
            end = Offset(x - w * 0.06f, h * 0.84f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawSnowDots(w: Float, h: Float, count: Int, color: Color, offsetX: Float = 0f) {
    val r = (minOf(w, h) * 0.055f).coerceAtLeast(1.5f)
    val startX = w * 0.24f + offsetX
    val span = (w * 0.52f - offsetX).coerceAtLeast(w * 0.2f)
    for (i in 0 until count) {
        val frac = if (count == 1) 0.5f else i.toFloat() / (count - 1).toFloat()
        val x = startX + span * frac
        val y = if (i % 2 == 0) h * 0.72f else h * 0.84f
        drawCircle(color = color, radius = r, center = Offset(x, y))
    }
}

private fun DrawScope.drawHail(w: Float, h: Float, color: Color) {
    val r = (minOf(w, h) * 0.06f).coerceAtLeast(2f)
    listOf(0.32f to 0.72f, 0.56f to 0.82f, 0.72f to 0.70f).forEach { (fx, fy) ->
        drawCircle(color = color, radius = r, center = Offset(w * fx, h * fy))
    }
}

private fun DrawScope.drawBolt(cx: Float, top: Float, height: Float, color: Color) {
    val p = Path().apply {
        moveTo(cx + height * 0.14f, top)
        lineTo(cx - height * 0.16f, top + height * 0.52f)
        lineTo(cx + height * 0.04f, top + height * 0.52f)
        lineTo(cx - height * 0.10f, top + height)
        lineTo(cx + height * 0.24f, top + height * 0.40f)
        lineTo(cx + height * 0.02f, top + height * 0.40f)
        close()
    }
    drawPath(p, color = color)
}

private fun DrawScope.drawHorizontalBars(w: Float, h: Float, color: Color, startY: Float) {
    val stroke = (minOf(w, h) * 0.065f).coerceAtLeast(1.5f)
    for (i in 0..2) {
        val y = h * (startY + i * 0.13f)
        val inset = if (i % 2 == 1) w * 0.22f else w * 0.14f
        drawLine(
            color = color,
            start = Offset(inset, y),
            end = Offset(w - inset, y),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawWindLines(w: Float, h: Float, color: Color) {
    val stroke = (minOf(w, h) * 0.07f).coerceAtLeast(1.5f)
    listOf(0.34f to 0.76f, 0.52f to 0.88f, 0.70f to 0.68f).forEach { (fy, endFx) ->
        drawLine(
            color = color,
            start = Offset(w * 0.14f, h * fy),
            end = Offset(w * endFx, h * fy),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawTornado(w: Float, h: Float, color: Color) {
    val stroke = (minOf(w, h) * 0.08f).coerceAtLeast(2f)
    val rows = listOf(
        Triple(0.18f, 0.82f, 0.24f),
        Triple(0.26f, 0.74f, 0.40f),
        Triple(0.36f, 0.66f, 0.56f),
        Triple(0.44f, 0.60f, 0.72f),
        Triple(0.48f, 0.54f, 0.86f),
    )
    rows.forEach { (x1, x2, y) ->
        drawLine(
            color = color,
            start = Offset(w * x1, h * y),
            end = Offset(w * x2, h * y),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}
