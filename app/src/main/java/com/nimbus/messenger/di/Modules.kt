package com.nimbus.messenger.di

import org.koin.core.module.Module

/** Aggregated Koin module list started in [com.nimbus.messenger.NimbusApp]. */
val appModules: List<Module> = listOf(
    networkModule,
    dataModule,
    domainModule,
    workerModule,
    viewModelModule
)
