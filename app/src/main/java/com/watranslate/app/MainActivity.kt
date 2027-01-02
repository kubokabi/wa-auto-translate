package com.watranslate.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import com.watranslate.app.util.InstalledAppItem
import com.watranslate.app.util.InstalledAppsProvider
import com.watranslate.app.util.PermissionUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as WaTranslateApp

        setContent {
            WaTranslateTheme {
                val scope = rememberCoroutineScope()
                val settings by app.preferencesRepository.settingsFlow.collectAsState(initial = UserSettings())
                val serviceAlive by WhatsAppAccessibilityService.serviceAliveFlow.collectAsState()
                var hasOverlay by remember { mutableStateOf(PermissionUtils.hasOverlayPermission(this)) }
                var hasAccessibilitySetting by remember {
                    mutableStateOf(PermissionUtils.isAccessibilityServiceEnabled(this))
                }
                val hasAccessibility = hasAccessibilitySetting && serviceAlive

                var availableUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
                var showUpdateDialog by remember { mutableStateOf(false) }
                var isCheckingUpdate by remember { mutableStateOf(false) }
                var updateStatusText by remember { mutableStateOf<String?>(null) }
                var updateStatusResetJob by remember { mutableStateOf<Job?>(null) }
                var updateDownloadProgress by remember { mutableStateOf<Int?>(null) }
                var isTestingAi by remember { mutableStateOf(false) }
                var testSuccess by remember { mutableStateOf(false) }
                var testErrorText by remember { mutableStateOf<String?>(null) }
                var isSavingAi by remember { mutableStateOf(false) }
                var saveSuccess by remember { mutableStateOf(false) }
                var testResetJob by remember { mutableStateOf<Job?>(null) }
                var saveResetJob by remember { mutableStateOf<Job?>(null) }
                var installedApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
                var isLoadingApps by remember { mutableStateOf(false) }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasOverlay = PermissionUtils.hasOverlayPermission(this@MainActivity)
                            hasAccessibilitySetting = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                fun runUpdateCheck(silent: Boolean) {
                    updateStatusResetJob?.cancel()
                    scope.launch {
                        isCheckingUpdate = true
                        if (!silent) updateStatusText = null
                        val result = AppUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
                        isCheckingUpdate = false
                        result.fold(
                            onSuccess = { release ->
                                availableUpdate = release
                                if (release != null && !silent) {
                                    showUpdateDialog = true
                                } else if (!silent) {
                                    updateStatusText = "Terbaru"
                                    updateStatusResetJob = scope.launch {
                                        delay(2500L)
                                        updateStatusText = null
                                    }
                                }
                            },
                            onFailure = {
                                if (!silent) {
                                    updateStatusText = "Gagal cek"
                                    updateStatusResetJob = scope.launch {
                                        delay(2500L)
                                        updateStatusText = null
                                    }
                                }
                            }
                        )
                    }
                }

                LaunchedEffect(Unit) {
                    runUpdateCheck(silent = true)
                    isLoadingApps = true
                    installedApps = InstalledAppsProvider.loadLaunchableApps(this@MainActivity)
                    isLoadingApps = false
                }

                MainScreen(
                    settings = settings,
                    hasOverlayPermission = hasOverlay,
                    hasAccessibilityPermission = hasAccessibility,
                    currentVersion = BuildConfig.VERSION_NAME,
                    availableUpdate = availableUpdate,
                    showUpdateDialog = showUpdateDialog,
                    isCheckingUpdate = isCheckingUpdate,
                    updateStatusText = updateStatusText,
                    updateDownloadProgress = updateDownloadProgress,
                    isTestingAi = isTestingAi,
                    testSuccess = testSuccess,
                    testErrorText = testErrorText,
                    isSavingAi = isSavingAi,
                    saveSuccess = saveSuccess,
                    installedApps = installedApps,
                    isLoadingApps = isLoadingApps,
                    onToggleAllowAllApps = { allowAll ->
                        scope.launch { app.preferencesRepository.setAllowAllApps(allowAll) }
                    },
                    onToggleAllowedApp = { pkg, allowed ->
                        scope.launch {
                            app.preferencesRepository.toggleAllowedAppPackage(
                                pkg = pkg,
                                allowed = allowed,
                                allInstalledPackages = installedApps.map { it.packageName }.toSet()
                            )
                        }
                    },
                    onToggleEnabled = { enabled ->
                        scope.launch {
                            app.preferencesRepository.setEnabled(enabled)
                            if (!enabled) {
                                WhatsAppAccessibilityService.disableServiceNow()
                                delay(350L)
                                hasAccessibilitySetting = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity)
                            } else {
                                hasAccessibilitySetting = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity)
                                val alive = hasAccessibilitySetting && WhatsAppAccessibilityService.isServiceAlive()
                                if (!alive) {
                                    PermissionUtils.openAccessibilitySettings(this@MainActivity)
                                }
                            }
                        }
                    },
                    onSwapLanguages = {
                        scope.launch {
                            val oldNative = settings.nativeLanguage
                            val oldTarget = settings.defaultTargetLanguage
                            app.preferencesRepository.setNativeLanguage(oldTarget)
                            app.preferencesRepository.setDefaultTargetLanguage(oldNative)
                        }
                    },
                    onCheckUpdate = { runUpdateCheck(silent = false) },
                    onDismissUpdateDialog = { showUpdateDialog = false },
                    onInstallUpdate = { release ->
                        if (!AppUpdater.canInstallPackages(this)) {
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
                                onFailure = {
                                    updateStatusText = "Gagal unduh"
                                    updateStatusResetJob = scope.launch {
                                        delay(2500L)
                                        updateStatusText = null
                                    }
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
                        scope.launch { app.preferencesRepository.setTranslationStyle(style) }
                    },
                    onAiDraftChanged = {
                        testResetJob?.cancel()
                        saveResetJob?.cancel()
                        testSuccess = false
                        testErrorText = null
                        saveSuccess = false
                    },
                    onSaveAiConfig = { url, model, key ->
                        saveResetJob?.cancel()
                        scope.launch {
                            isSavingAi = true
                            saveSuccess = false
                            app.preferencesRepository.setAiEndpointUrl(url)
                            app.preferencesRepository.setGeminiModel(model)
                            app.preferencesRepository.setGeminiApiKey(key)
                            delay(280L)
                            isSavingAi = false
                            saveSuccess = true
                            saveResetJob = scope.launch {
                                delay(2000L)
                                saveSuccess = false
                            }
                        }
                    },
                    onTestAiConfig = { url, model, key ->
                        testResetJob?.cancel()
                        scope.launch {
                            isTestingAi = true
                            testSuccess = false
                            testErrorText = null
                            val res = app.geminiEngine.testConnection(key, model, url)
                            isTestingAi = false
                            res.fold(
                                onSuccess = {
                                    testSuccess = true
                                    testResetJob = scope.launch {
                                        delay(2000L)
                                        testSuccess = false
                                    }
                                },
                                onFailure = {
                                    testSuccess = false
                                    testErrorText = it.localizedMessage ?: "Koneksi gagal"
                                    testResetJob = scope.launch {
                                        delay(3000L)
                                        testErrorText = null
                                    }
                                }
                            )
                        }
                    }
                )
            }
        }
    }
}
