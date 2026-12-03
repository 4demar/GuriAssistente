package br.com.ademar.kasko.presentation.components

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * `true` enquanto "remover animações" do sistema estiver ativo
 * (`Settings.Global.ANIMATOR_DURATION_SCALE == 0`) (13.9).
 *
 * Observa a configuração com um [ContentObserver], então a mudança vale sem reiniciar o app.
 */
@Composable
fun rememberReducedMotion(): State<Boolean> {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val state = remember(resolver) { mutableStateOf(isAnimationDisabled(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                state.value = isAnimationDisabled(resolver)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        // Relê ao (re)registrar, caso a configuração tenha mudado entre a leitura e o registro.
        state.value = isAnimationDisabled(resolver)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return state
}

private fun isAnimationDisabled(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
