package io.github.hunterfenix.nimbus.core.ui.weather

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.model.WeatherCode.Category
import io.github.hunterfenix.nimbus.core.ui.R

/** Icona per categoria; sereno e poco nuvoloso hanno la variante notturna. */
@DrawableRes
fun WeatherCode.iconRes(isDay: Boolean): Int = when (category) {
    Category.Clear -> if (isDay) R.drawable.ic_wx_clear_day else R.drawable.ic_wx_clear_night
    Category.PartlyCloudy -> if (isDay) R.drawable.ic_wx_partly_cloudy_day else R.drawable.ic_wx_partly_cloudy_night
    Category.Cloudy -> R.drawable.ic_wx_cloudy
    Category.Fog -> R.drawable.ic_wx_fog
    Category.Drizzle -> R.drawable.ic_wx_drizzle
    Category.Rain, Category.Showers -> R.drawable.ic_wx_rain
    Category.Snow -> R.drawable.ic_wx_snow
    Category.Thunderstorm -> R.drawable.ic_wx_thunderstorm
    Category.Unknown -> R.drawable.ic_wx_unknown
}

/**
 * Icona a colori fissi (non "tinted"): sole giallo e pioggia blu si leggono sia su fondo
 * chiaro sia scuro. [decorative] = true quando il testo accanto dice già la condizione,
 * così TalkBack non la legge due volte.
 */
@Composable
fun WeatherIcon(code: WeatherCode, isDay: Boolean, modifier: Modifier = Modifier, size: Dp = 32.dp, decorative: Boolean = false) {
    Image(
        painter = painterResource(code.iconRes(isDay)),
        contentDescription = if (decorative) null else stringResource(code.labelRes()),
        modifier = modifier.size(size),
    )
}
