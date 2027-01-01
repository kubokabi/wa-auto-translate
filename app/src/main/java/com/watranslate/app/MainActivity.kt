package com.watranslate.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.DisposableEffect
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
import com.watranslate.app.accessibility.WhatsAppAccessibilityService
import com.watranslate.app.data.UserSettings
import com.watranslate.app.ui.MainScreen
import com.watranslate.app.ui.theme.WaTranslateTheme
import com.watranslate.app.update.AppUpdater
import com.watranslate.app.update.ReleaseInfo
import com.watranslate.app.util.PermissionUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WaTranslateApp

        setContent {
            WaTranslateTheme {
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }
                val settings by app.preferencesRepository.settingsFlow.collectAsState(initial = UserSettings())
                val chatMessages by app.chatHistoryRepository.messagesFlow.collectAsState()
                var hasOverlay by remember { mutableStateOf(PermissionUtils.hasOverlayPermission(this)) }
                var hasAccessibility by remember { mutableStateOf(PermissionUtils.isAccessibilityServiceEnabled(this)) }

                var availableUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
                var showUpdateDialog by remember { mutableStateOf(false) }
                var isCheckingUpdate by remember { mutableStateOf(false) }
                var updateDownloadProgress by remember { mutableStateOf<Int?>(null) }
                var isTestingAi by remember { mutableStateOf(false) }
                var isSendingChat by remember { mutableStateOf(false) }

                fun showMessage(msg: String) {
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(msg)
                    }
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasOverlay = PermissionUtils.hasOverlayPermission(this@MainActivity)
                            hasAccessibility = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                fun runUpdateCheck(silent: Boolean) {
                    scope.launch {
                        isCheckingUpdate = true
                        if (!silent) showMessage("Mengecek update...")
                        val result = AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
                        isCheckingUpdate = false
                        result.fold(
                            onSuccess = { release ->
                                availableUpdate = release
                                if (release != null && !silent) {
                                    showUpdateDialog = true
                                } else if (!silent) {
                                    showMessage("Sudah versi terbaru (v${BuildConfig.VERSION_NAME})")
                                }
                            },
                            onFailure = { err ->
                                if (!silent) {
                                    showMessage("Gagal cek update: ${err.localizedMessage}")
                                }
                            }
                        )
                    }
                }

                LaunchedEffect(Unit) {
                    runUpdateCheck(silent = true)
                }

                MainScreen(
                    settings = settings,
                    chatMessages = chatMessages,
                    isSendingChat = isSendingChat,
                    hasOverlayPermission = hasOverlay,
                    hasAccessibilityPermission = hasAccessibility,
                    currentVersion = BuildConfig.VERSION_NAME,
                    availableUpdate = availableUpdate,
                    showUpdateDialog = showUpdateDialog,
                    isCheckingUpdate = isCheckingUpdate,
                    updateDownloadProgress = updateDownloadProgress,
                    isTestingAi = isTestingAi,
                    snackbarHostState = snackbarHostState,
                    onToggleEnabled = { enabled ->
                        scope.launch {
                            app.preferencesRepository.setEnabled(enabled)
                            if (!enabled) {
                                val disabled = WhatsAppAccessibilityService.disableServiceNow()
                                delay(250L)
                                hasAccessibility = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity)
                                showMessage(
                                    if (disabled || !hasAccessibility) {
                                        "ATrans & Aksesibilitas mati (aman untuk m-banking)"
                                    } else {
                                        "Layanan ATrans dimatikan"
                                    }
                                )
                            } else {
                                hasAccessibility = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity)
                                if (!hasAccessibility) {
                                    showMessage("Geser ON Aksesibilitas ATrans")
                                    PermissionUtils.openAccessibilitySettings(this@MainActivity)
                                } else {
                                    showMessage("Layanan ATrans aktif")
                                }
                            }
                        }
                    },
                    onToggleOnlyWhenTyping = { onlyTyping ->
                        scope.launch { app.preferencesRepository.setShowOnlyWhenTyping(onlyTyping) }
                    },
                    onCheckUpdate = { runUpdateCheck(silent = false) },
                    onDismissUpdateDialog = { showUpdateDialog = false },
                    onInstallUpdate = { release ->
                        if (!AppUpdater.canInstallPackages(this)) {
                            showMessage("Izinkan install dari sumber ini, lalu tap Update lagi")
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
                                    showMessage("Gagal unduh update: ${err.localizedMessage}")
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
                    onSelectTranslationStyle = { style ->
                        scope.launch {
                            app.preferencesRepository.setTranslationStyle(style)
                            showMessage(if (style == "polite") "Gaya: Sopan" else "Gaya: Faktual (Apa Adanya)")
                        }
                    },
                    onSaveAiConfig = { url, model, key ->
                        scope.launch {
                            app.preferencesRepository.setAiEndpointUrl(url)
                            app.preferencesRepository.setGeminiModel(model)
                            app.preferencesRepository.setGeminiApiKey(key)
                            showMessage("Pengaturan AI tersimpan")
                        }
                    },
                    onTestAiConfig = { url, model, key ->
                        scope.launch {
                            isTestingAi = true
                            val res = app.geminiEngine.testConnection(key, model, url)
                            isTestingAi = false
                            showMessage(
                                res.fold(
                                    onSuccess = { "Berhasil: $it" },
                                    onFailure = { "Gagal: ${it.localizedMessage}" }
                                )
                            )
                        }
                    },
                    onSendChatMessage = { prompt ->
                        scope.launch {
                            isSendingChat = true
                            app.chatHistoryRepository.addMessage(isUser = true, text = prompt)
                            val history = app.chatHistoryRepository.messagesFlow.value
                            val res = app.geminiEngine.sendChat(
                                history = history,
                                apiKey = settings.geminiApiKey,
                                model = settings.geminiModel,
                                endpointUrl = settings.aiEndpointUrl
                            )
                            isSendingChat = false
                            res.fold(
                                onSuccess = { reply ->
                                    app.chatHistoryRepository.addMessage(isUser = false, text = reply)
                                },
                                onFailure = { err ->
                                    showMessage("Gagal: ${err.localizedMessage}")
                                }
                            )
                        }
                    },
                    onClearChatHistory = {
                        scope.launch {
                            app.chatHistoryRepository.clearHistory()
                            showMessage("Riwayat chat dihapus")
                        }
                    },
                    onCopyText = { text ->
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("ATrans", text))
                        showMessage("Disalin")
                    }
                )
            }
        }
    }
}
