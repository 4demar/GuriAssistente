package br.com.ademar.guri.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import br.com.ademar.guri.presentation.assistant.AssistantScreen
import br.com.ademar.guri.presentation.permissions.AndroidPermissionManager
import br.com.ademar.guri.presentation.permissions.PermissionRationaleDialog
import br.com.ademar.guri.presentation.settings.apikey.ApiKeyScreen
import br.com.ademar.guri.presentation.settings.model.ModelManagementScreen
import br.com.ademar.guri.presentation.settings.voice.VoiceSettingsScreen

/** Rotas do app. A [ASSISTANT] é o destino inicial; as demais ficam a 2 toques dela (13.7). */
object GuriRoutes {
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
fun GuriNavHost(
    permissionManager: AndroidPermissionManager,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(navController = navController, startDestination = GuriRoutes.ASSISTANT, modifier = modifier) {
        composable(GuriRoutes.ASSISTANT) {
            AssistantScreen(
                onOpenApiKey = { navController.navigateSingleTop(GuriRoutes.API_KEY) },
                onOpenModels = { navController.navigateSingleTop(GuriRoutes.MODELS) },
                onOpenVoiceSettings = { navController.navigateSingleTop(GuriRoutes.VOICE) },
            )
        }
        composable(GuriRoutes.API_KEY) { ApiKeyScreen(onBack = navController::popBackStack) }
        composable(GuriRoutes.MODELS) { ModelManagementScreen(onBack = navController::popBackStack) }
        composable(GuriRoutes.VOICE) { VoiceSettingsScreen(onBack = navController::popBackStack) }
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
