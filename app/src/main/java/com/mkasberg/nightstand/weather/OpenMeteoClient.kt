package com.mkasberg.nightstand.weather

import com.mkasberg.nightstand.model.TemperatureUnit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Raw 7-day daily + current forecast from Open-Meteo, always in Celsius so unit changes need no refetch. */
data class OpenMeteoDailyRaw(
    val dateIso: String,
    val highC: Double?,
    val lowC: Double?,
    val code: Int?,
    val precipChance: Int?,
    val windKmh: Double?,
)

data class OpenMeteoForecast(
    val currentTempC: Double?,
    val currentCode: Int?,
    val isDay: Boolean,
    val todayHighC: Double?,
    val todayLowC: Double?,
    val todayCode: Int?,
    val tomorrowHighC: Double?,
    val tomorrowLowC: Double?,
    val tomorrowCode: Int?,
    val weeklyRaw: List<OpenMeteoDailyRaw> = emptyList(),
) {
    fun toWeekly(unit: TemperatureUnit): List<WeeklyDay> = weeklyRaw.map { d ->
        val (icon, desc) = WmoCodeMapper.map(d.code ?: 3, true)
        WeeklyDay(
            dateIso = d.dateIso,
            high = d.highC?.let { ForecastMapper.convert(Temperature(it, TemperatureUnit.C), unit) },
            low = d.lowC?.let { ForecastMapper.convert(Temperature(it, TemperatureUnit.C), unit) },
            icon = icon,
            description = desc,
            precipChance = d.precipChance,
            windKmh = d.windKmh?.let { Math.round(it).toInt() },
        )
    }

    fun toForecast(unit: TemperatureUnit): Forecast? {
        val tCode = todayCode ?: currentCode ?: return null
        val tmCode = tomorrowCode ?: tCode
        val (todayIcon, todayDesc) = WmoCodeMapper.map(tCode, isDay)
        val (tomorrowIcon, tomorrowDesc) = WmoCodeMapper.map(tmCode, true)
        return Forecast(
            today = DayForecast(
                high = todayHighC?.let { ForecastMapper.convert(Temperature(it, TemperatureUnit.C), unit) },
                low = todayLowC?.let { ForecastMapper.convert(Temperature(it, TemperatureUnit.C), unit) },
                icon = todayIcon,
                shortForecast = todayDesc,
                description = todayDesc,
            ),
            tomorrow = DayForecast(
                high = tomorrowHighC?.let { ForecastMapper.convert(Temperature(it, TemperatureUnit.C), unit) },
                low = tomorrowLowC?.let { ForecastMapper.convert(Temperature(it, TemperatureUnit.C), unit) },
                icon = tomorrowIcon,
                shortForecast = tomorrowDesc,
                description = tomorrowDesc,
            ),
            unit = unit,
            current = currentTempC?.let { ForecastMapper.convert(Temperature(it, TemperatureUnit.C), unit) },
            weekly = toWeekly(unit),
        )
    }
}

/**
 * Client for the free, keyless Open-Meteo forecast API (`api.open-meteo.com`).
 * Works globally, including India and anywhere outside NWS coverage.
 */
class OpenMeteoClient(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl = "https://api.open-meteo.com/".toHttpUrl(),
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    @Serializable
    private data class Response(
        val current: Current? = null,
        val daily: Daily? = null,
    )

    @Serializable
    private data class Current(
        @SerialName("temperature_2m") val temperature2m: Double? = null,
        @SerialName("weather_code") val weatherCode: Int? = null,
        @SerialName("is_day") val isDay: Int? = null,
    )

    @Serializable
    private data class Daily(
        val time: List<String> = emptyList(),
        @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
        @SerialName("temperature_2m_max") val temperature2mMax: List<Double?> = emptyList(),
        @SerialName("temperature_2m_min") val temperature2mMin: List<Double?> = emptyList(),
        @SerialName("precipitation_probability_max") val precipitationProbabilityMax: List<Int?> = emptyList(),
        @SerialName("wind_speed_10m_max") val windSpeed10mMax: List<Double?> = emptyList(),
    )

    @Serializable
    private data class AirQualityResponse(
        val current: AirQualityCurrent? = null,
    )

    @Serializable
    private data class AirQualityCurrent(
        @SerialName("us_aqi") val usAqi: Int? = null,
        @SerialName("european_aqi") val europeanAqi: Int? = null,
        @SerialName("pm2_5") val pm25: Double? = null,
        val pm10: Double? = null,
        val ozone: Double? = null,
        @SerialName("nitrogen_dioxide") val no2: Double? = null,
        @SerialName("sulphur_dioxide") val so2: Double? = null,
        @SerialName("carbon_monoxide") val co: Double? = null,
    )

    /** Best-effort detailed US AQI + pollutant lookup from Open-Meteo's keyless air quality API. */
    suspend fun fetchAirQualityDetails(
        lat: Double,
        lon: Double,
        aqBaseUrl: HttpUrl = "https://air-quality-api.open-meteo.com/".toHttpUrl(),
    ): AirQualityDetails? {
        val url = aqBaseUrl.newBuilder().addPathSegments("v1/air-quality")
            .addQueryParameter("latitude", lat.toString())
            .addQueryParameter("longitude", lon.toString())
            .addQueryParameter("current", "us_aqi,european_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,sulphur_dioxide,carbon_monoxide")
            .build()
        return client.newCall(Request.Builder().url(url).build()).await().use { resp ->
            if (!resp.isSuccessful) return@use null
            val c = json.decodeFromString(AirQualityResponse.serializer(), resp.body.string()).current ?: return@use null
            val aqi = c.usAqi ?: return@use null
            AirQualityDetails(
                usAqi = aqi,
                europeanAqi = c.europeanAqi,
                pm25 = c.pm25,
                pm10 = c.pm10,
                ozone = c.ozone,
                no2 = c.no2,
                so2 = c.so2,
                co = c.co,
            )
        }
    }

    /** Backwards-compatible wrapper returning only the US AQI integer. */
    suspend fun fetchAirQuality(
        lat: Double,
        lon: Double,
        aqBaseUrl: HttpUrl = "https://air-quality-api.open-meteo.com/".toHttpUrl(),
    ): Int? = fetchAirQualityDetails(lat, lon, aqBaseUrl)?.usAqi

    suspend fun fetchForecast(lat: Double, lon: Double): OpenMeteoForecast {
        val url = baseUrl.newBuilder().addPathSegments("v1/forecast")
            .addQueryParameter("latitude", lat.toString())
            .addQueryParameter("longitude", lon.toString())
            .addQueryParameter("current", "temperature_2m,weather_code,is_day")
            .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,wind_speed_10m_max")
            .addQueryParameter("timezone", "auto")
            .addQueryParameter("forecast_days", "7")
            .addQueryParameter("temperature_unit", "celsius")
            .build()
        return client.newCall(Request.Builder().url(url).build()).await().use { resp ->
            if (!resp.isSuccessful) throw IOException("Open-Meteo HTTP ${resp.code} for $url")
            val parsed = json.decodeFromString(Response.serializer(), resp.body.string())
            val d = parsed.daily
            val weeklyRaw = d?.time.orEmpty().mapIndexed { i, dateIso ->
                OpenMeteoDailyRaw(
                    dateIso = dateIso,
                    highC = d?.temperature2mMax?.getOrNull(i),
                    lowC = d?.temperature2mMin?.getOrNull(i),
                    code = d?.weatherCode?.getOrNull(i),
                    precipChance = d?.precipitationProbabilityMax?.getOrNull(i),
                    windKmh = d?.windSpeed10mMax?.getOrNull(i),
                )
            }
            OpenMeteoForecast(
                currentTempC = parsed.current?.temperature2m,
                currentCode = parsed.current?.weatherCode,
                isDay = (parsed.current?.isDay ?: 1) != 0,
                todayHighC = d?.temperature2mMax?.getOrNull(0),
                todayLowC = d?.temperature2mMin?.getOrNull(0),
                todayCode = d?.weatherCode?.getOrNull(0),
                tomorrowHighC = d?.temperature2mMax?.getOrNull(1),
                tomorrowLowC = d?.temperature2mMin?.getOrNull(1),
                tomorrowCode = d?.weatherCode?.getOrNull(1),
                weeklyRaw = weeklyRaw,
            )
        }
    }
}

/** Maps WMO weather interpretation codes (used by Open-Meteo) to [WeatherIcon] and a short label. */
object WmoCodeMapper {
    fun map(code: Int, isDaytime: Boolean = true): Pair<WeatherIcon, String> {
        val clearIcon = if (isDaytime) WeatherIcon.SUNNY else WeatherIcon.CLEAR_NIGHT
        return when (code) {
            0 -> clearIcon to if (isDaytime) "Clear sky" else "Clear night"
            1 -> clearIcon to "Mainly clear"
            2 -> WeatherIcon.PARTLY_CLOUDY to "Partly cloudy"
            3 -> WeatherIcon.CLOUDY to "Overcast"
            45 -> WeatherIcon.FOG to "Fog"
            48 -> WeatherIcon.FOG to "Depositing rime fog"
            51 -> WeatherIcon.RAIN to "Light drizzle"
            53 -> WeatherIcon.RAIN to "Moderate drizzle"
            55 -> WeatherIcon.RAIN to "Dense drizzle"
            56, 57 -> WeatherIcon.SLEET to "Freezing drizzle"
            61 -> WeatherIcon.RAIN to "Light rain"
            63 -> WeatherIcon.RAIN to "Moderate rain"
            65 -> WeatherIcon.RAIN to "Heavy rain"
            66, 67 -> WeatherIcon.SLEET to "Freezing rain"
            71 -> WeatherIcon.SNOW to "Light snow"
            73 -> WeatherIcon.SNOW to "Moderate snow"
            75 -> WeatherIcon.SNOW to "Heavy snow"
            77 -> WeatherIcon.SNOW to "Snow grains"
            80 -> WeatherIcon.SHOWERS to "Light showers"
            81 -> WeatherIcon.SHOWERS to "Moderate showers"
            82 -> WeatherIcon.SHOWERS to "Heavy showers"
            85, 86 -> WeatherIcon.SNOW to "Snow showers"
            95 -> WeatherIcon.THUNDERSTORM to "Thunderstorm"
            96, 99 -> WeatherIcon.THUNDERSTORM to "Thunderstorm with hail"
            else -> WeatherIcon.CLOUDY to "Cloudy"
        }
    }
}
