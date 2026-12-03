package br.com.ademar.kasko.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import br.com.ademar.kasko.R
import br.com.ademar.kasko.domain.model.AssistantMode
import br.com.ademar.kasko.presentation.assistant.ChatMessageUi
import br.com.ademar.kasko.presentation.theme.KaskoTheme
import br.com.ademar.kasko.presentation.theme.kaskoColors

/**
 * Balão de uma mensagem da conversa (13.5): usuário à direita, Kasko à esquerda, com cores
 * diferentes. Mensagens do Kasko levam o rótulo do autor com um ponto na cor do modo em que foram
 * geradas (13.4). O texto usa `sp` e acompanha a escala de fonte do sistema.
 */
@Composable
fun MessageBubble(
    message: ChatMessageUi,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.kaskoColors
    val author = stringResource(if (message.isUser) R.string.message_author_user else R.string.message_author_kasko)
    val modeLabel = stringResource(message.mode.labelRes())
    val description = if (message.isUser) {
        stringResource(R.string.message_description, author, message.text)
    } else {
        stringResource(R.string.message_description, "$author ($modeLabel)", message.text)
    }
    val shape = if (message.isUser) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 4.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    } else {
        RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .semantics(mergeDescendants = true) { contentDescription = description },
            shape = shape,
            color = if (message.isUser) colors.userBubble else colors.assistantBubble,
            contentColor = if (message.isUser) colors.onUserBubble else colors.onAssistantBubble,
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (!message.isUser) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val accent = colors.modeColor(message.mode)
                        Spacer(
                            modifier = Modifier
                                .size(8.dp)
                                .background(accent, CircleShape),
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = author,
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                        )
                    }
                    Spacer(modifier = Modifier.size(4.dp))
                }
                Text(text = message.text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0E1A)
@Composable
private fun MessageBubblePreview() {
    KaskoTheme {
        Column {
            MessageBubble(ChatMessageUi(1, isUser = true, text = "Que horas são?", mode = AssistantMode.ONLINE_CLOUD))
            MessageBubble(ChatMessageUi(2, isUser = false, text = "São 14h30, tchê.", mode = AssistantMode.OFFLINE_EDGE))
        }
    }
}
