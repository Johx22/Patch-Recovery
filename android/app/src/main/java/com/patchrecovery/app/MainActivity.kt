package com.patchrecovery.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.patchrecovery.app.ui.HomeScreen
import com.patchrecovery.app.ui.PatchViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val systemDark = isSystemInDarkTheme()
            var isDarkMode by rememberSaveable { mutableStateOf(systemDark) }
            val colorScheme = if (isDarkMode) darkColorScheme() else lightColorScheme()

            MaterialTheme(colorScheme = colorScheme) {
                val vm: PatchViewModel = viewModel()
                val uiState by vm.uiState.collectAsState()
                HomeScreen(
                    uiState = uiState,
                    isDarkMode = isDarkMode,
                    onToggleDarkMode = { isDarkMode = !isDarkMode },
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
