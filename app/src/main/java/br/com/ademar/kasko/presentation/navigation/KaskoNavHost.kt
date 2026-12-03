package br.com.ademar.kasko.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import br.com.ademar.kasko.presentation.assistant.AssistantScreen
import br.com.ademar.kasko.presentation.permissions.AndroidPermissionManager
import br.com.ademar.kasko.presentation.permissions.PermissionRationaleDialog
import br.com.ademar.kasko.presentation.settings.apikey.ApiKeyScreen
import br.com.ademar.kasko.presentation.settings.model.ModelManagementScreen
import br.com.ademar.kasko.presentation.settings.voice.VoiceSettingsScreen

/** Rotas do app. A [ASSISTANT] é o destino inicial; as demais ficam a 2 toques dela (13.7). */
object KaskoRoutes {
    const val ASSISTANT = "assistant"
    const val API_KEY = "settings/api-key"
    const val MODELS = "settings/models"
    const val VOICE = "settings/voice"
}

/**
 * Navegação do app (13.7). Voltar de uma tela de configuração retorna à Assistant_Screen com a
 * mesma entrada da pilha, então o `AssistantViewModel` e as mensagens exibidas são preservados.
 *
 * A explicação prévia de permissão (14.2) é exibida aqui, acima de qualquer tela, porque o
 * [AndroidPermissionManager] é único no app e pode ser acionado por qualquer ViewModel.
 */
@Composable
fun KaskoNavHost(
    permissionManager: AndroidPermissionManager,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(navController = navController, startDestination = KaskoRoutes.ASSISTANT, modifier = modifier) {
        composable(KaskoRoutes.ASSISTANT) {
            AssistantScreen(
                onOpenApiKey = { navController.navigateSingleTop(KaskoRoutes.API_KEY) },
                onOpenModels = { navController.navigateSingleTop(KaskoRoutes.MODELS) },
                onOpenVoiceSettings = { navController.navigateSingleTop(KaskoRoutes.VOICE) },
            )
        }
        composable(KaskoRoutes.API_KEY) { ApiKeyScreen(onBack = navController::popBackStack) }
        composable(KaskoRoutes.MODELS) { ModelManagementScreen(onBack = navController::popBackStack) }
        composable(KaskoRoutes.VOICE) { VoiceSettingsScreen(onBack = navController::popBackStack) }
    }

    val rationale by permissionManager.rationale.collectAsStateWithLifecycle()
    rationale?.let {
        PermissionRationaleDialog(
            rationale = it,
            onContinue = permissionManager::onRationaleContinue,
            onNotNow = permissionManager::onRationaleNotNow,
        )
    }
}

private fun NavHostController.navigateSingleTop(route: String) {
    navigate(route) { launchSingleTop = true }
}
