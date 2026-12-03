package br.com.ademar.kasko.presentation.permissions

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/**
 * Explicação exibida antes do pedido de permissão do sistema (14.2): nome do recurso, motivo e
 * os botões "Continuar" e "Agora não". Fechar por fora ou pelo voltar equivale a "Agora não".
 */
@Composable
fun PermissionRationaleDialog(
    rationale: PermissionRationale,
    onContinue: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onNotNow,
        modifier = modifier,
        title = { Text(stringResource(rationale.titleRes)) },
        text = { Text(stringResource(rationale.messageRes)) },
        confirmButton = {
            Button(onClick = onContinue, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(rationale.continueRes))
            }
        },
        dismissButton = {
            TextButton(onClick = onNotNow, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(rationale.notNowRes))
            }
        },
    )
}
