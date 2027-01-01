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
import com.watranslate.app.update.AppUpdater
import com.watranslate.app.update.ReleaseInfo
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

                var availableUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
                var isCheckingUpdate by remember { mutableStateOf(false) }
                var updateDownloadProgress by remember { mutableStateOf<Int?>(null) }
                var isTestingGemini by remember { mutableStateOf(false) }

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

                fun runUpdateCheck(silent: Boolean) {
                    scope.launch {
                        isCheckingUpdate = true
                        val result = AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
                        isCheckingUpdate = false
                        result.fold(
                            onSuccess = { release ->
                                availableUpdate = release
                                if (!silent) {
                                    feedback = if (release != null) {
                                        "Update v${release.versionName} tersedia"
                                    } else {
                                        "Sudah versi terbaru (v${BuildConfig.VERSION_NAME})"
                                    }
                                }
                            },
                            onFailure = { err ->
                                if (!silent) {
                                    feedback = "Gagal cek update: ${err.localizedMessage}"
                                }
                            }
                        )
                    }
                }

                LaunchedEffect(Unit) {
                    downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                    runUpdateCheck(silent = true)
                }

                fun triggerDownload(langCode: String) {
                    scope.launch {
                        downloadingModels = downloadingModels + langCode
                        val result = app.mlKitEngine.downloadModel(langCode)
                        downloadingModels = downloadingModels - langCode
                        downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                        feedback = result.fold(
                            onSuccess = { "Model ${SupportedLanguages.label(langCode)} siap" },
                            onFailure = { "Gagal unduh: ${it.localizedMessage}" }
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
                    currentVersion = BuildConfig.VERSION_NAME,
                    availableUpdate = availableUpdate,
                    isCheckingUpdate = isCheckingUpdate,
                    updateDownloadProgress = updateDownloadProgress,
                    isTestingGemini = isTestingGemini,
                    onToggleEnabled = { enabled ->
                        scope.launch { app.preferencesRepository.setEnabled(enabled) }
                    },
                    onToggleOnlyWhenTyping = { onlyTyping ->
                        scope.launch { app.preferencesRepository.setShowOnlyWhenTyping(onlyTyping) }
                    },
                    onCheckUpdate = { runUpdateCheck(silent = false) },
                    onInstallUpdate = { release ->
                        if (!AppUpdater.canInstallPackages(this)) {
                            feedback = "Izinkan install dari sumber ini, lalu tap Update lagi"
                            AppUpdater.openInstallUnknownAppsSettings(this)
                            return@MainScreen
                        }
                        scope.launch {
                            updateDownloadProgress = 0
                            val result = AppUpdater.downloadApk(
                                context = this@MainActivity,
                                downloadUrl = release.downloadUrl,
                                onProgress = { pct -> updateDownloadProgress = pct }
                            )
                            updateDownloadProgress = null
                            result.fold(
                                onSuccess = { apkFile ->
                                    AppUpdater.launchApkInstaller(this@MainActivity, apkFile)
                                },
                                onFailure = { err ->
                                    feedback = "Gagal unduh update: ${err.localizedMessage}"
                                }
                            )
                        }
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
                            feedback = "Model ${SupportedLanguages.label(code)} dihapus"
                        }
                    },
                    onDownloadStarterPack = {
                        scope.launch {
                            val targets = listOf("id", "ar").filter { it !in downloadedModels }
                            downloadingModels = downloadingModels + targets
                            var allOk = true
                            for (code in targets) {
                                val res = app.mlKitEngine.downloadModel(code)
                                if (res.isFailure) allOk = false
                                downloadingModels = downloadingModels - code
                            }
                            downloadedModels = app.mlKitEngine.getDownloadedModelCodes()
                            feedback = if (allOk) "Indonesia + Arab siap offline" else "Sebagian model gagal diunduh"
                        }
                    },
                    onSelectEngine = { engine ->
                        scope.launch { app.preferencesRepository.setEngineType(engine) }
                    },
                    onSelectGeminiModel = { model ->
                        scope.launch { app.preferencesRepository.setGeminiModel(model) }
                    },
                    onSaveGeminiKey = { key ->
                        scope.launch {
                            app.preferencesRepository.setGeminiApiKey(key)
                            feedback = "API Key tersimpan"
                        }
                    },
                    onTestGeminiKey = { key, model ->
                        scope.launch {
                            isTestingGemini = true
                            val res = app.geminiEngine.testConnection(key, model)
                            isTestingGemini = false
                            feedback = res.fold(
                                onSuccess = { "OK ($model): $it" },
                                onFailure = { "Gagal: ${it.localizedMessage}" }
                            )
                        }
                    }
                )
            }
        }
    }
}
