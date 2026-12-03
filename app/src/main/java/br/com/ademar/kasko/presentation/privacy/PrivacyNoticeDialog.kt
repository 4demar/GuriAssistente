package br.com.ademar.kasko.presentation.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import br.com.ademar.kasko.R
import br.com.ademar.kasko.presentation.components.MinTouchTarget
import br.com.ademar.kasko.presentation.theme.KaskoTheme

/**
 * Aviso de privacidade do modo `ONLINE_CLOUD` (16.7, 16.8). Informa que o texto das conversas vai
 * para o Google AI Studio (Gemini), que o free tier pode usar os dados para melhoria de produtos
 * do Google e que o modo local fica no aparelho.
 *
 * O aceite é sempre explícito: tocar fora não fecha o diálogo. O botão voltar conta como
 * "Agora não", nunca como aceite.
 */
@Composable
fun PrivacyNoticeDialog(
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onDecline,
        modifier = modifier,
        properties = DialogProperties(dismissOnClickOutside = false, dismissOnBackPress = true),
        title = { Text(stringResource(R.string.privacy_notice_title)) },
        text = {
            // Rolável para fontes grandes do sistema.
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val style = MaterialTheme.typography.bodyMedium
                Text(stringResource(R.string.privacy_notice_body_cloud), style = style)
                Text(stringResource(R.string.privacy_notice_body_free_tier), style = style)
                Text(stringResource(R.string.privacy_notice_body_local), style = style)
                Text(stringResource(R.string.privacy_notice_body_decline), style = style)
            }
        },
        confirmButton = {
            Button(onClick = onAccept, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.privacy_notice_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                Text(stringResource(R.string.privacy_notice_decline))
            }
        },
    )
}

@Preview
@Composable
private fun PrivacyNoticeDialogPreview() {
    KaskoTheme {
        PrivacyNoticeDialog(onAccept = {}, onDecline = {})
    }
}
