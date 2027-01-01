package com.watranslate.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.watranslate.app.data.UserSettings
import com.watranslate.app.translation.SupportedLanguages
import com.watranslate.app.ui.MainScreen
import com.watranslate.app.ui.theme.WaTranslateTheme
import com.watranslate.app.util.PermissionUtils
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WaTranslateApp

        setContent {
            WaTranslateTheme {
                val scope = rememberCoroutineScope()
                val settings by app.preferencesRepository.settingsFlow.collectAsState(initial = UserSettings())
                var hasOverlay by remember { mutableStateOf(PermissionUtils.hasOverlayPermission(this)) }
                var hasAccessibility by remember { mutableStateOf(PermissionUtils.isAccessibilityServiceEnabled(this)) }
                var downloadedModels by remember { mutableStateOf<Set<String>>(emptySet()) }
                var downloadingModels by remember { mutableStateOf<Set<String>>(emptySet()) }
                var feedback by remember { mutableStateOf<String?>(null) }

                val lifecycleOwner = LocalLifecycleOwner.current
                LaunchedEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasOverlay = PermissionUtils.hasOverlayPermission(this@MainActivity)
                            hasAccessibility = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity)
                            scope.launch {
                                downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                }

                LaunchedEffect(Unit) {
                    downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                }

                fun triggerDownload(langCode: String) {
                    scope.launch {
                        downloadingModels = downloadingModels + langCode
                        feedback = "Mengunduh model ${SupportedLanguages.label(langCode)}..."
                        val result = app.mlKitEngine.downloadModel(langCode)
                        downloadingModels = downloadingModels - langCode
                        downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                        feedback = result.fold(
                            onSuccess = { "Model ${SupportedLanguages.label(langCode)} siap dipakai offline!" },
                            onFailure = { "Gagal mengunduh model: ${it.localizedMessage}" }
                        )
                    }
                }

                MainScreen(
                    settings = settings,
                    hasOverlayPermission = hasOverlay,
                    hasAccessibilityPermission = hasAccessibility,
                    downloadedModels = downloadedModels,
                    downloadingModels = downloadingModels,
                    feedbackMessage = feedback,
                    onToggleEnabled = { enabled ->
                        scope.launch { app.preferencesRepository.setEnabled(enabled) }
                    },
                    onOpenOverlaySettings = { PermissionUtils.openOverlaySettings(this) },
                    onOpenAccessibilitySettings = { PermissionUtils.openAccessibilitySettings(this) },
                    onOpenAppInfoSettings = { PermissionUtils.openAppInfoSettings(this) },
                    onSelectNativeLanguage = { code ->
                        scope.launch { app.preferencesRepository.setNativeLanguage(code) }
                    },
                    onSelectDefaultTargetLanguage = { code ->
                        scope.launch { app.preferencesRepository.setDefaultTargetLanguage(code) }
                    },
                    onDownloadModel = { code -> triggerDownload(code) },
                    onDeleteModel = { code ->
                        scope.launch {
                            app.mlKitEngine.deleteModel(code)
                            downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                            feedback = "Model ${SupportedLanguages.label(code)} dihapus."
                        }
                    },
                    onDownloadStarterPack = {
                        scope.launch {
                            val targets = listOf("id", "ar").filter { it !in downloadedModels }
                            downloadingModels = downloadingModels + targets
                            feedback = "Mengunduh paket offline Indonesia + Arab..."
                            var allOk = true
                            for (code in targets) {
                                val res = app.mlKitEngine.downloadModel(code)
                                if (res.isFailure) allOk = false
                                downloadingModels = downloadingModels - code
                            }
                            downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                            feedback = if (allOk) {
                                "Paket Indonesia + Arab berhasil diunduh! Siap dipakai offline."
                            } else {
                                "Sebagian model gagal diunduh. Pastikan koneksi internet aktif."
                            }
                        }
                    },
                    onSelectEngine = { engine ->
                        scope.launch { app.preferencesRepository.setEngineType(engine) }
                    },
                    onSaveGeminiKey = { key ->
                        scope.launch {
                            app.preferencesRepository.setGeminiApiKey(key)
                            feedback = "Gemini API Key tersimpan."
                        }
                    }
                )
            }
        }
    }
}
