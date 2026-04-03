package xyz.zt.maxitv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import xyz.zt.maxitv.ui.TvScreen
import xyz.zt.maxitv.ui.theme.MaxiTVTheme

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalTvMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaxiTVTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    TvScreen()
                }
            }
        }
    }
}
