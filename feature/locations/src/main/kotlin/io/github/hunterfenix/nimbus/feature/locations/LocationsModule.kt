package io.github.hunterfenix.nimbus.feature.locations

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val locationsFeatureModule = module {
    viewModel { LocationsViewModel(get(), get(), settings = get(), exporter = get()) }
}
