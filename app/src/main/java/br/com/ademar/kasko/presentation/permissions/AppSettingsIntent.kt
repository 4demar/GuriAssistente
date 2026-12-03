package br.com.ademar.kasko.presentation.permissions

import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Atalho para a tela de configurações do Kasko no sistema (14.4), usado quando a permissão
 * está negada permanentemente e a caixa de diálogo do sistema não aparece mais.
 */
fun appSettingsIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
