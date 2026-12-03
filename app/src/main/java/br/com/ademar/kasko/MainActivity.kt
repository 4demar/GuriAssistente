package br.com.ademar.kasko

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import br.com.ademar.kasko.presentation.navigation.KaskoNavHost
import br.com.ademar.kasko.presentation.permissions.ActivityPermissionRequestHost
import br.com.ademar.kasko.presentation.permissions.AndroidPermissionManager
import br.com.ademar.kasko.presentation.theme.KaskoTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Activity única do app: hospeda a navegação Compose ([KaskoNavHost]). */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var permissionManager: AndroidPermissionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Registra o launcher da Activity Result API antes de STARTED. Nada é pedido aqui (14.1).
        ActivityPermissionRequestHost.attach(this, permissionManager)
        enableEdgeToEdge()
        setContent {
            // Sem preferência salva o tema é escuro, independente do sistema (13.1).
            KaskoTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    KaskoNavHost(permissionManager = permissionManager)
                }
            }
        }
    }
}
