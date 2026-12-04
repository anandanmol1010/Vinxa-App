package com.anmol.vinxa

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.anmol.vinxa.navigation.VinxaNavHost
import com.anmol.vinxa.ui.theme.VinxaTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            VinxaTheme {
                VinxaNavHost()
            }
        }
    }
}
