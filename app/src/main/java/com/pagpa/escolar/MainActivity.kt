package com.pagpa.escolar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.pagpa.escolar.ui.navigation.PagpaNavHost
import com.pagpa.escolar.ui.theme.PagpaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PagpaTheme {
                PagpaNavHost()
            }
        }
    }
}
