package br.com.ademar.guri

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import br.com.ademar.guri.presentation.permissions.ActivityPermissionRequestHost
import br.com.ademar.guri.presentation.permissions.AndroidPermissionManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Activity única do app. O conteúdo é provisório até a navegação Compose (tarefa 17.x).
 */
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
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(text = "G.U.R.I.")
                    }
                }
            }
        }
    }
}
