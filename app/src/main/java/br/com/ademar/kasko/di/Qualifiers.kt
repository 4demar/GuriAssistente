package br.com.ademar.kasko.di

import javax.inject.Qualifier

/** DataStore de configurações do usuário (`settings.preferences_pb`). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SettingsDataStore

/** DataStore da API Key cifrada (`secure.preferences_pb`). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SecureDataStore
