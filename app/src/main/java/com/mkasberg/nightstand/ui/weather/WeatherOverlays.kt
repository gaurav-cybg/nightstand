package com.mkasberg.nightstand.ui.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mkasberg.nightstand.ui.components.NsIcon
import com.mkasberg.nightstand.ui.components.NsIconView
import com.mkasberg.nightstand.ui.theme.LocalAccent
import com.mkasberg.nightstand.ui.theme.OutfitFamily
import com.mkasberg.nightstand.ui.theme.pd
import com.mkasberg.nightstand.ui.theme.ps
import com.mkasberg.nightstand.weather.AirQualityDetails
import com.mkasberg.nightstand.weather.Forecast
import com.mkasberg.nightstand.weather.WeeklyDay
import java.time.LocalDate
import java.time.format.TextStyle as JavaTextStyle
import java.util.Locale

private val OverlayScrim = Color(0xCC06060C)
private val CardBgTop = Color(0xF01C1B26)
private val CardBgBottom = Color(0xF0111018)
private val TileBg = Color(0x28FFFFFF)
private val SubtleBorder = Color(0x26FFFFFF)

/** Returns a vibrant semantic color for a US AQI value. */
fun aqiColor(aqi: Int): Color = when {
    aqi <= 50 -> Color(0xFF4ADE80)
    aqi <= 100 -> Color(0xFFFACC15)
    aqi <= 150 -> Color(0xFFFB923C)
    aqi <= 200 -> Color(0xFFF87171)
    aqi <= 300 -> Color(0xFFC084FC)
    else -> Color(0xFFFB7185)
}

@Composable
private fun OverlayShell(
    title: String,
    subtitle: String?,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(OverlayScrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(24.pd))
                .background(Brush.verticalGradient(listOf(CardBgTop, CardBgBottom)))
                .border(1.dp, SubtleBorder, RoundedCornerShape(24.pd))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .padding(horizontal = 24.pd, vertical = 20.pd),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        title,
                        style = TextStyle(
                            color = Color.White,
                            fontFamily = OutfitFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 24.ps,
                        ),
                        maxLines = 1,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            subtitle,
                            style = TextStyle(color = Color.White.copy(alpha = 0.6f), fontSize = 14.ps),
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    Modifier
                        .size(44.pd)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.1f))
                        .clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    NsIconView(NsIcon.CLOSE, Color.White, size = 20.pd)
                }
            }
            Spacer(Modifier.height(18.pd))
            content()
        }
    }
}

/** Sleek 7-day forecast popup sized for the Echo Show 5 (960 x 480 landscape). */
@Composable
fun WeeklyForecastOverlay(
    forecast: Forecast,
    locationName: String?,
    onClose: () -> Unit,
) {
    val accent = LocalAccent.current
    val unitLabel = "°${forecast.unit.name}"
    val days = forecast.weekly
    val subtitle = buildString {
        if (!locationName.isNullOrBlank()) append(locationName).append(" · ")
        append("Now ${forecast.current?.toString() ?: "—"}$unitLabel · ${forecast.today.shortForecast}")
    }
    OverlayShell(title = "7-Day Forecast", subtitle = subtitle, onClose = onClose) {
        if (days.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(160.pd), contentAlignment = Alignment.Center) {
                Text(
                    "7-day forecast will appear after the next weather refresh.",
                    style = TextStyle(color = Color.White.copy(alpha = 0.65f), fontSize = 16.ps),
                )
            }
        } else {
            val minTemp = days.mapNotNull { it.low }.minOrNull() ?: 0
            val maxTemp = days.mapNotNull { it.high }.maxOrNull() ?: 1
            val span = (maxTemp - minTemp).coerceAtLeast(1)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.pd),
            ) {
                days.take(7).forEachIndexed { index, day ->
                    DayCard(
                        day = day,
                        isToday = index == 0,
                        minTemp = minTemp,
                        span = span,
                        accentColor = accent.accent,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayCard(
    day: WeeklyDay,
    isToday: Boolean,
    minTemp: Int,
    span: Int,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val label = if (isToday) "TODAY" else shortDayName(day.dateIso).uppercase()
    val borderColor = if (isToday) accentColor.copy(alpha = 0.7f) else SubtleBorder
    val bgColor = if (isToday) accentColor.copy(alpha = 0.14f) else TileBg
    Column(
        modifier
            .clip(RoundedCornerShape(16.pd))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(16.pd))
            .padding(vertical = 12.pd, horizontal = 6.pd),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.pd),
    ) {
        Text(
            label,
            style = TextStyle(
                color = if (isToday) accentColor else Color.White.copy(alpha = 0.8f),
                fontSize = 13.ps,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        WeatherIconView(day.icon, 42.pd)
        Text(
            "${day.high?.toString() ?: "—"}°",
            style = TextStyle(
                color = Color.White,
                fontFamily = OutfitFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.ps,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        // Mini thermal range bar
        val lo = day.low ?: minTemp
        val hi = day.high ?: (minTemp + span)
        val topFrac = ((hi - minTemp).toFloat() / span).coerceIn(0.15f, 1f)
        val botFrac = ((lo - minTemp).toFloat() / span).coerceIn(0f, topFrac)
        Box(
            Modifier
                .width(6.pd)
                .height(34.pd)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.14f)),
        ) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(((topFrac - botFrac).coerceAtLeast(0.18f) * 34.0).pd)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.verticalGradient(listOf(Color(0xFFFFB86C), Color(0xFF7AA2F7)))),
            )
        }
        Text(
            "${day.low?.toString() ?: "—"}°",
            style = TextStyle(
                color = Color.White.copy(alpha = 0.65f),
                fontFamily = OutfitFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 17.ps,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        val extra = buildString {
            if (day.precipChance != null) append("💧${day.precipChance}%")
            if (day.windKmh != null && isToday.not() && isEmpty()) append("${day.windKmh} km/h")
        }
        Text(
            extra.ifEmpty { day.description },
            style = TextStyle(
                color = if (day.precipChance != null && day.precipChance >= 30) Color(0xFF7DB8F5) else Color.White.copy(alpha = 0.55f),
                fontSize = 12.ps,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun shortDayName(dateIso: String): String =
    runCatching { LocalDate.parse(dateIso).dayOfWeek.getDisplayName(JavaTextStyle.SHORT, Locale.getDefault()) }
        .getOrDefault(dateIso.takeLast(5))

/** Detailed Air Quality modal showing US AQI, health guidance, European AQI, and 6 pollutant tiles. */
@Composable
fun AqiDetailOverlay(
    details: AirQualityDetails?,
    fallbackAqi: Int?,
    locationName: String?,
    onClose: () -> Unit,
) {
    val usAqi = details?.usAqi ?: fallbackAqi
    val color = if (usAqi != null) aqiColor(usAqi) else Color(0xFF94A3B8)
    val label = details?.label ?: usAqi?.let { AirQualityDetails.categoryLabel(it) } ?: "Unavailable"
    val advice = details?.advice ?: "Detailed pollutant breakdown will load on the next refresh."

    OverlayShell(
        title = "Air Quality",
        subtitle = locationName ?: "Current readings",
        onClose = onClose,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.pd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left hero AQI badge
            Column(
                Modifier
                    .width(230.pd)
                    .clip(RoundedCornerShape(20.pd))
                    .background(color.copy(alpha = 0.12f))
                    .border(1.5.dp, color.copy(alpha = 0.55f), RoundedCornerShape(20.pd))
                    .padding(horizontal = 18.pd, vertical = 18.pd),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "US AQI",
                    style = TextStyle(color = color, fontSize = 13.ps, fontWeight = FontWeight.Bold),
                )
                Text(
                    usAqi?.toString() ?: "—",
                    style = TextStyle(
                        color = Color.White,
                        fontFamily = OutfitFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 64.ps,
                        fontFeatureSettings = "tnum",
                    ),
                )
                Text(
                    label,
                    style = TextStyle(color = color, fontSize = 19.ps, fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(6.pd))
                Text(
                    advice,
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.5.ps,
                        textAlign = TextAlign.Center,
                        lineHeight = 17.ps,
                    ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (details?.europeanAqi != null) {
                    Spacer(Modifier.height(10.pd))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.1f))
                            .padding(horizontal = 12.pd, vertical = 4.pd),
                    ) {
                        Text(
                            "EU AQI · ${details.europeanAqi}",
                            style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 12.5.ps, fontWeight = FontWeight.Medium),
                        )
                    }
                }
            }

            // Right 3x2 pollutant grid
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.pd),
            ) {
                val items = listOf(
                    Pollutant("PM2.5", "Fine particles", details?.pm25, "µg/m³", Color(0xFF7DB8F5)),
                    Pollutant("PM10", "Coarse particles", details?.pm10, "µg/m³", Color(0xFF93C5FD)),
                    Pollutant("O₃", "Ozone", details?.ozone, "µg/m³", Color(0xFF4ADE80)),
                    Pollutant("NO₂", "Nitrogen dioxide", details?.no2, "µg/m³", Color(0xFFFACC15)),
                    Pollutant("SO₂", "Sulphur dioxide", details?.so2, "µg/m³", Color(0xFFFB923C)),
                    Pollutant("CO", "Carbon monoxide", details?.co, "µg/m³", Color(0xFFC084FC)),
                )
                items.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.pd)) {
                        row.forEach { p ->
                            PollutantCard(p, Modifier.weight(1f))
                        }
                    }
                }
                Text(
                    "Source: Open-Meteo Air Quality API · Refreshed every 30 min",
                    style = TextStyle(color = Color.White.copy(alpha = 0.42f), fontSize = 12.ps),
                    modifier = Modifier.padding(top = 4.pd),
                )
            }
        }
    }
}

private data class Pollutant(
    val code: String,
    val name: String,
    val value: Double?,
    val unit: String,
    val accent: Color,
)

@Composable
private fun PollutantCard(p: Pollutant, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.pd))
            .background(TileBg)
            .border(1.dp, SubtleBorder, RoundedCornerShape(16.pd))
            .padding(horizontal = 14.pd, vertical = 12.pd),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.pd)) {
            Box(Modifier.size(8.pd).clip(CircleShape).background(p.accent))
            Text(p.code, style = TextStyle(color = Color.White, fontSize = 15.ps, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.height(6.pd))
        Text(
            p.value?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
            style = TextStyle(
                color = Color.White,
                fontFamily = OutfitFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.ps,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
        )
        Text(
            "${p.unit} · ${p.name}",
            style = TextStyle(color = Color.White.copy(alpha = 0.55f), fontSize = 11.ps),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
