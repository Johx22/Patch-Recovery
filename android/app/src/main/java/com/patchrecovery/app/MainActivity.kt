package com.patchrecovery.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.patchrecovery.app.ui.HomeScreen
import com.patchrecovery.app.ui.PatchViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                val vm: PatchViewModel = viewModel()
                val uiState by vm.uiState.collectAsState()
                HomeScreen(
                    uiState = uiState,
                    onFileSelected = vm::onFileSelected,
                    onImageTypeSelected = vm::onImageTypeSelected,
                    onStartPatching = vm::startPatching,
                    onCancelPatching = vm::cancelPatching,
                    onExportVbmeta = vm::exportVbmetaDisabled
                )
            }
        }
    }
}
