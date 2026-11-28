package io.github.hunterfenix.nimbus.core.ui.weather

import androidx.annotation.StringRes
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.ui.R

/** Generato da uno script insieme a strings.xml: un `when` esaustivo, il compilatore segnala codici mancanti. */
@StringRes
fun WeatherCode.labelRes(): Int = when (this) {
    WeatherCode.ClearSky -> R.string.wx_clear_sky
    WeatherCode.MainlyClear -> R.string.wx_mainly_clear
    WeatherCode.PartlyCloudy -> R.string.wx_partly_cloudy
    WeatherCode.Overcast -> R.string.wx_overcast
    WeatherCode.Fog -> R.string.wx_fog
    WeatherCode.DepositingRimeFog -> R.string.wx_depositing_rime_fog
    WeatherCode.DrizzleLight -> R.string.wx_drizzle_light
    WeatherCode.DrizzleModerate -> R.string.wx_drizzle_moderate
    WeatherCode.DrizzleDense -> R.string.wx_drizzle_dense
    WeatherCode.FreezingDrizzleLight -> R.string.wx_freezing_drizzle_light
    WeatherCode.FreezingDrizzleDense -> R.string.wx_freezing_drizzle_dense
    WeatherCode.RainSlight -> R.string.wx_rain_slight
    WeatherCode.RainModerate -> R.string.wx_rain_moderate
    WeatherCode.RainHeavy -> R.string.wx_rain_heavy
    WeatherCode.FreezingRainLight -> R.string.wx_freezing_rain_light
    WeatherCode.FreezingRainHeavy -> R.string.wx_freezing_rain_heavy
    WeatherCode.SnowSlight -> R.string.wx_snow_slight
    WeatherCode.SnowModerate -> R.string.wx_snow_moderate
    WeatherCode.SnowHeavy -> R.string.wx_snow_heavy
    WeatherCode.SnowGrains -> R.string.wx_snow_grains
    WeatherCode.RainShowersSlight -> R.string.wx_rain_showers_slight
    WeatherCode.RainShowersModerate -> R.string.wx_rain_showers_moderate
    WeatherCode.RainShowersViolent -> R.string.wx_rain_showers_violent
    WeatherCode.SnowShowersSlight -> R.string.wx_snow_showers_slight
    WeatherCode.SnowShowersHeavy -> R.string.wx_snow_showers_heavy
    WeatherCode.Thunderstorm -> R.string.wx_thunderstorm
    WeatherCode.ThunderstormHailSlight -> R.string.wx_thunderstorm_hail_slight
    WeatherCode.ThunderstormHailHeavy -> R.string.wx_thunderstorm_hail_heavy
    WeatherCode.Unknown -> R.string.wx_unknown
}
