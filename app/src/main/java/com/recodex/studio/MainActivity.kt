package com.recodex.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import com.recodex.studio.ui.RecodexApp
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.theme.RecodexTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RecodexTheme {
                val vm: WorkspaceViewModel = viewModel()
                RecodexApp(vm)
            }
        }
    }
}
