package com.gastroflow.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.gastroflow.tv.ui.AppScreen
import com.gastroflow.tv.ui.BoardViewModel
import com.gastroflow.tv.ui.theme.GastroTheme

class MainActivity : ComponentActivity() {
    private val viewModel: BoardViewModel by viewModels {
        val container = (application as GastroFlowApp).container
        BoardViewModel.factory(container.orders, container.settings)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GastroTheme {
                AppScreen(viewModel)
            }
        }
    }
}
