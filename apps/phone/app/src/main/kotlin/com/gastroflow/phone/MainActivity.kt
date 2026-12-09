package com.gastroflow.phone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.gastroflow.phone.ui.AppViewModel
import com.gastroflow.phone.ui.PhoneApp

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels {
        val container = (application as GastroFlowApp).container
        AppViewModel.factory(container.floor, container.settings, container::startSession)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { PhoneApp(viewModel, onExit = ::finish) }
    }
}
