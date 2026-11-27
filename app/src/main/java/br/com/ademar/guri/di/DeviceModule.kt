package br.com.ademar.guri.di

import br.com.ademar.guri.data.connectivity.AndroidConnectivityMonitor
import br.com.ademar.guri.data.device.AndroidPermissionChecker
import br.com.ademar.guri.data.device.ConfirmationGatewayImpl
import br.com.ademar.guri.data.device.PermissionChecker
import br.com.ademar.guri.data.device.actions.AndroidDeviceActionExecutor
import br.com.ademar.guri.data.device.contacts.AndroidContactSource
import br.com.ademar.guri.data.device.contacts.ContactSource
import br.com.ademar.guri.data.device.phone.AndroidPhoneIntents
import br.com.ademar.guri.data.device.phone.AndroidRegionCallingCodeProvider
import br.com.ademar.guri.data.device.phone.PhoneIntents
import br.com.ademar.guri.data.device.phone.RegionCallingCodeProvider
import br.com.ademar.guri.domain.repository.ConfirmationGateway
import br.com.ademar.guri.domain.repository.ConnectivityMonitor
import br.com.ademar.guri.domain.repository.DeviceActionExecutor
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Ações no dispositivo, conectividade e confirmação de chamadas (Requisitos 8.1, 8.17, 8.18, 17.3).
 *
 * O escopo vem das implementações: [AndroidDeviceActionExecutor], [AndroidConnectivityMonitor]
 * e [ConfirmationGatewayImpl] são `@Singleton` (a UI e o executor precisam da mesma instância
 * do gateway de confirmação).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DeviceModule {

    @Binds
    abstract fun bindDeviceActionExecutor(impl: AndroidDeviceActionExecutor): DeviceActionExecutor

    @Binds
    abstract fun bindConnectivityMonitor(impl: AndroidConnectivityMonitor): ConnectivityMonitor

    @Binds
    abstract fun bindConfirmationGateway(impl: ConfirmationGatewayImpl): ConfirmationGateway

    @Binds
    abstract fun bindPermissionChecker(impl: AndroidPermissionChecker): PermissionChecker

    @Binds
    abstract fun bindContactSource(impl: AndroidContactSource): ContactSource

    @Binds
    abstract fun bindRegionCallingCodeProvider(impl: AndroidRegionCallingCodeProvider): RegionCallingCodeProvider

    @Binds
    abstract fun bindPhoneIntents(impl: AndroidPhoneIntents): PhoneIntents
}
