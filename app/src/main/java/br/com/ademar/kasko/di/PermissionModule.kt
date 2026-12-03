package br.com.ademar.guri.di

import br.com.ademar.guri.domain.permission.PermissionManager
import br.com.ademar.guri.presentation.permissions.AndroidPermissionManager
import br.com.ademar.guri.presentation.permissions.PermissionFlagStore
import br.com.ademar.guri.presentation.permissions.SharedPreferencesPermissionFlagStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Permissões de runtime (Requisito 14). [AndroidPermissionManager] é `@Singleton`: a interface
 * do domínio e a classe concreta (usada pela `MainActivity` para ligar o host e pela UI para a
 * explicação prévia) apontam para a mesma instância.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class PermissionModule {

    @Binds
    abstract fun bindPermissionManager(impl: AndroidPermissionManager): PermissionManager

    @Binds
    abstract fun bindPermissionFlagStore(impl: SharedPreferencesPermissionFlagStore): PermissionFlagStore
}
