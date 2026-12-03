package br.com.ademar.kasko.presentation.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.model.CallTarget
import br.com.ademar.kasko.domain.model.PendingConfirmation
import br.com.ademar.kasko.presentation.theme.KaskoTheme

/** Altura mínima dos alvos de toque (13.8). */
internal val MinTouchTarget = 48.dp

/**
 * Diálogo de confirmação de ligação (16.11): mostra o nome do contato (quando houver) e o
 * número, com "Confirmar" e "Cancelar". Fechar o diálogo por fora ou pelo voltar conta como
 * cancelamento (16.12). O prazo de 10 s é controlado fora deste componente.
 */
@Composable
fun ConfirmationDialog(
    confirmation: PendingConfirmation,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val target = confirmation.target
    val name = target.displayName?.takeIf { it.isNotBlank() }
    val message = if (name != null) {
        stringResource(R.string.call_confirmation_message_named, name, target.number)
    } else {
        stringResource(R.string.call_confirmation_message_number, target.number)
    }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = modifier,
        title = { Text(stringResource(R.string.call_confirmation_title)) },
        text = { Text(message) },
        confirmButton = {
            Button(onClick = onConfirm, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.call_confirmation_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.call_confirmation_cancel))
            }
        },
    )
}

@Preview
@Composable
private fun ConfirmationDialogPreview() {
    KaskoTheme {
        ConfirmationDialog(
            confirmation = PendingConfirmation(CallTarget("Mãe", "+55 51 99999-0000"), deadlineMillis = 0L),
            onConfirm = {},
            onCancel = {},
        )
    }
}
