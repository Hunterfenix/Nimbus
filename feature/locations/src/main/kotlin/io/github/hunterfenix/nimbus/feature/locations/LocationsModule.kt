package io.github.hunterfenix.nimbus.feature.locations

import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val locationsFeatureModule = module {
    // Nomi delle località nella lingua mostrata dall'app, non nella prima lingua del telefono.
    viewModel {
        val context = androidContext()
        LocationsViewModel(get(), get(), language = { AppLocales.resolve(context.resources).language }, settings = get(), exporter = get())
    }
}
