package com.gastroflow.watch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.gastroflow.watch.ui.AppViewModel
import com.gastroflow.watch.ui.WatchApp

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels {
        val container = (application as GastroFlowApp).container
        AppViewModel.factory(container.tasks, container.settings)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WatchApp(viewModel) }
    }
}
