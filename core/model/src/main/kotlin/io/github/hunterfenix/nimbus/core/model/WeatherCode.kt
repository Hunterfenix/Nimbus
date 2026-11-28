package io.github.hunterfenix.nimbus.core.model

/**
 * Codici WMO 4677 "present weather" (sottoinsieme WW usato da Open-Meteo).
 * Il modello non "osserva" il tempo: il codice è derivato da nubi, precipitazione,
 * temperatura e convezione previste, quindi va letto come sintesi, non come verità.
 */
enum class WeatherCode(val wmo: Int, val category: Category) {
    ClearSky(0, Category.Clear),
    MainlyClear(1, Category.Clear),
    PartlyCloudy(2, Category.PartlyCloudy),
    Overcast(3, Category.Cloudy),
    Fog(45, Category.Fog),
    DepositingRimeFog(48, Category.Fog),
    DrizzleLight(51, Category.Drizzle),
    DrizzleModerate(53, Category.Drizzle),
    DrizzleDense(55, Category.Drizzle),
    FreezingDrizzleLight(56, Category.Drizzle),
    FreezingDrizzleDense(57, Category.Drizzle),
    RainSlight(61, Category.Rain),
    RainModerate(63, Category.Rain),
    RainHeavy(65, Category.Rain),
    FreezingRainLight(66, Category.Rain),
    FreezingRainHeavy(67, Category.Rain),
    SnowSlight(71, Category.Snow),
    SnowModerate(73, Category.Snow),
    SnowHeavy(75, Category.Snow),
    SnowGrains(77, Category.Snow),
    RainShowersSlight(80, Category.Showers),
    RainShowersModerate(81, Category.Showers),
    RainShowersViolent(82, Category.Showers),
    SnowShowersSlight(85, Category.Snow),
    SnowShowersHeavy(86, Category.Snow),
    Thunderstorm(95, Category.Thunderstorm),
    ThunderstormHailSlight(96, Category.Thunderstorm),
    ThunderstormHailHeavy(99, Category.Thunderstorm),
    Unknown(-1, Category.Unknown);

    enum class Category { Clear, PartlyCloudy, Cloudy, Fog, Drizzle, Rain, Showers, Snow, Thunderstorm, Unknown }

    companion object {
        private val byWmo = entries.associateBy { it.wmo }

        /** Codici nuovi o null → [Unknown], mai un crash: le API evolvono. */
        fun fromWmo(code: Int?): WeatherCode = code?.let { byWmo[it] } ?: Unknown
    }
}
