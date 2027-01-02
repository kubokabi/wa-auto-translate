package com.watranslate.app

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
                val snackbarHostState = remember { SnackbarHostState() }
                val settings by app.preferencesRepository.settingsFlow.collectAsState(initial = UserSettings())
                var hasOverlay by remember { mutableStateOf(PermissionUtils.hasOverlayPermission(this)) }
                var hasAccessibility by remember {
                    mutableStateOf(
                        PermissionUtils.isAccessibilityServiceEnabled(this) &&
                            WhatsAppAccessibilityService.isServiceAlive()
                    )
                }

                var availableUpdate by remember { mutableStateOf<ReleaseInfo?>(null) }
                var showUpdateDialog by remember { mutableStateOf(false) }
                var isCheckingUpdate by remember { mutableStateOf(false) }
                var updateDownloadProgress by remember { mutableStateOf<Int?>(null) }
                var isTestingAi by remember { mutableStateOf(false) }
                var testSuccess by remember { mutableStateOf(false) }
                var isSavingAi by remember { mutableStateOf(false) }
                var saveSuccess by remember { mutableStateOf(false) }
                var testResetJob by remember { mutableStateOf<Job?>(null) }
                var saveResetJob by remember { mutableStateOf<Job?>(null) }
                var installedApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
                var isLoadingApps by remember { mutableStateOf(false) }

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
                            hasAccessibility = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity) &&
                                WhatsAppAccessibilityService.isServiceAlive()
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
                    updateDownloadProgress = updateDownloadProgress,
                    isTestingAi = isTestingAi,
                    testSuccess = testSuccess,
                    isSavingAi = isSavingAi,
                    saveSuccess = saveSuccess,
                    installedApps = installedApps,
                    isLoadingApps = isLoadingApps,
                    snackbarHostState = snackbarHostState,
                    onToggleAllowAllApps = { allowAll ->
                        scope.launch { app.preferencesRepository.setAllowAllApps(allowAll) }
                    },
                    onToggleAllowedApp = { pkg, allowed ->
                        scope.launch {
                            if (settings.allowAllApps && !allowed) {
                                val allExceptThis = installedApps.map { it.packageName }.toMutableSet()
                                allExceptThis.remove(pkg)
                                app.preferencesRepository.setAllowAllApps(false)
                                app.preferencesRepository.setAllowedAppPackages(allExceptThis)
                            } else {
                                val updated = settings.allowedAppPackages.toMutableSet()
                                if (allowed) updated.add(pkg) else updated.remove(pkg)
                                app.preferencesRepository.setAllowedAppPackages(updated)
                            }
                        }
                    },
                    onToggleEnabled = { enabled ->
                        scope.launch {
                            app.preferencesRepository.setEnabled(enabled)
                            if (!enabled) {
                                WhatsAppAccessibilityService.disableServiceNow()
                                delay(350L)
                                hasAccessibility = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity) &&
                                    WhatsAppAccessibilityService.isServiceAlive()
                                showMessage("Lisano & Aksesibilitas mati (aman untuk m-banking)")
                            } else {
                                val alive = PermissionUtils.isAccessibilityServiceEnabled(this@MainActivity) &&
                                    WhatsAppAccessibilityService.isServiceAlive()
                                hasAccessibility = alive
                                if (!alive) {
                                    showMessage("Aktifkan Aksesibilitas Lisano")
                                    PermissionUtils.openAccessibilitySettings(this@MainActivity)
                                } else {
                                    showMessage("Layanan Lisano aktif di semua aplikasi")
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
                            showMessage(if (style == "polite") "Gaya: Native Sopan" else "Gaya: Native Faktual")
                        }
                    },
                    onAiDraftChanged = {
                        testResetJob?.cancel()
                        saveResetJob?.cancel()
                        testSuccess = false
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
                            delay(300L)
                            isSavingAi = false
                            saveSuccess = true
                            showMessage("Pengaturan AI tersimpan")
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
                                    showMessage("Gagal: ${it.localizedMessage}")
                                }
                            )
                        }
                    }
                )
            }
        }
    }
}
