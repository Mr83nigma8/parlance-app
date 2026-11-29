package app.parlance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import app.parlance.core.common.BuildEdition
import app.parlance.core.designsystem.theme.ParlanceTheme
import app.parlance.navigation.ParlanceNavHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var edition: BuildEdition

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ParlanceTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ParlanceNavHost(edition = edition, versionName = BuildConfig.VERSION_NAME)
                }
            }
        }
    }
}
