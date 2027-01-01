package com.watranslate.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.watranslate.app.data.UserSettings
import com.watranslate.app.translation.EngineType
import com.watranslate.app.translation.SupportedLanguages
import com.watranslate.app.update.ReleaseInfo

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    settings: UserSettings,
    hasOverlayPermission: Boolean,
    hasAccessibilityPermission: Boolean,
    downloadedModels: Set<String>,
    downloadingModels: Set<String>,
    feedbackMessage: String?,
    currentVersion: String,
    availableUpdate: ReleaseInfo?,
    isCheckingUpdate: Boolean,
    updateDownloadProgress: Int?,
    onToggleEnabled: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: (ReleaseInfo) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onSelectNativeLanguage: (String) -> Unit,
    onSelectDefaultTargetLanguage: (String) -> Unit,
    onDownloadModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onDownloadStarterPack: () -> Unit,
    onSelectEngine: (EngineType) -> Unit,
    onSaveGeminiKey: (String) -> Unit
) {
    val allReady = hasOverlayPermission && hasAccessibilityPermission
    var apiKeyDraft by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = null,
                            tint = Color.White
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "WA Translate",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Auto-Translate WhatsApp • Gratis & Privat",
                                color = Color(0xFFD8F3DC),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!feedbackMessage.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE6F4EA)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = feedbackMessage,
                        modifier = Modifier.padding(12.dp),
                        color = Color(0xFF0F5132),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // 0. Banner Update Tersedia (Auto-Update In-App tanpa Uninstall)
            if (availableUpdate != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2FE)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.SystemUpdate,
                                contentDescription = null,
                                tint = Color(0xFF0369A1)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Update Tersedia: v${availableUpdate.versionName}",
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0C4A6E),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = availableUpdate.changelog,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF075985)
                        )
                        Spacer(Modifier.height(10.dp))
                        if (updateDownloadProgress != null) {
                            LinearProgressIndicator(
                                progress = { updateDownloadProgress / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Mengunduh update... $updateDownloadProgress%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF0369A1)
                            )
                        } else {
                            Button(
                                onClick = { onInstallUpdate(availableUpdate) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                            ) {
                                Text("Unduh & Update Sekarang (Tanpa Hapus Data)")
                            }
                        }
                    }
                }
            }

            // 1. Master Toggle Card
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (settings.isEnabled && allReady) "Auto-Translate Aktif" else "Status Layanan",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (allReady) {
                                "Buka WhatsApp untuk mulai menerjemahkan chat otomatis."
                            } else {
                                "Aktifkan 2 izin di bawah agar floating overlay berjalan di WA."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = settings.isEnabled,
                        onCheckedChange = onToggleEnabled
                    )
                }
            }

            // 2. Setup 2 Izin Wajib
            SectionCard(title = "1. Izin Wajib Android (Sekali Saja)") {
                PermissionRow(
                    title = "Tampil di Atas Aplikasi Lain",
                    subtitle = "Untuk menampilkan kartu terjemahan melayang di atas layar WA.",
                    granted = hasOverlayPermission,
                    onClick = onOpenOverlaySettings
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                PermissionRow(
                    title = "Layanan Aksesibilitas (WA Translate)",
                    subtitle = "Untuk membaca pesan masuk WA & mengisi hasil terjemahan ketikan.",
                    granted = hasAccessibilityPermission,
                    onClick = onOpenAccessibilitySettings
                )
                if (!hasAccessibilityPermission) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFFFF8E1), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Column {
                            Text(
                                text = "Tips Android 13+: Jika tombol aksesibilitas terkunci ('Pengaturan terbatas'), buka Info Aplikasi → titik tiga pojok kanan atas → Izinkan pengaturan terbatas.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF795548)
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = onOpenAppInfoSettings) {
                                Text("Buka Info Aplikasi")
                            }
                        }
                    }
                }
            }

            // 3. Pengaturan Bahasa
            SectionCard(title = "2. Bahasa Utama & Default Balasan") {
                Text(
                    text = "Bahasa Utama Kamu (pesan masuk diterjemahkan ke sini):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("id", "en", "ms", "ar").forEach { code ->
                        FilterChip(
                            selected = settings.nativeLanguage == code,
                            onClick = { onSelectNativeLanguage(code) },
                            label = { Text(SupportedLanguages.label(code)) }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Bahasa Target Default (otomatis berubah sesuai bahasa lawan bicara di tiap chat):",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ar", "en", "zh", "ja", "ko", "tr", "fr", "de").forEach { code ->
                        FilterChip(
                            selected = settings.defaultTargetLanguage == code,
                            onClick = { onSelectDefaultTargetLanguage(code) },
                            label = { Text(SupportedLanguages.label(code)) }
                        )
                    }
                }
            }

            // 4. Model Offline ML Kit (100% Gratis)
            SectionCard(title = "3. Model Bahasa Offline (100% Gratis)") {
                Text(
                    text = "Unduh sekali (~30 MB/bahasa), setelah itu terjemahan berjalan full offline tanpa kuota & tanpa limit.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                val starterReady = "id" in downloadedModels && "ar" in downloadedModels
                if (!starterReady) {
                    Button(
                        onClick = onDownloadStarterPack,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Unduh Paket Cepat: Indonesia + Arab")
                    }
                    Spacer(Modifier.height(10.dp))
                }

                val featured = SupportedLanguages.all.take(10)
                featured.forEachIndexed { idx, lang ->
                    val isDownloaded = lang.code in downloadedModels
                    val isDownloading = lang.code in downloadingModels
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${lang.nameId} (${lang.nativeName})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (isDownloaded) "Siap offline" else "Belum diunduh",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDownloaded) Color(0xFF15803D) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        when {
                            isDownloading -> {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            }
                            isDownloaded -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Terunduh",
                                        tint = Color(0xFF15803D),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    IconButton(onClick = { onDeleteModel(lang.code) }) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Hapus model",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            else -> {
                                OutlinedButton(onClick = { onDownloadModel(lang.code) }) {
                                    Text("Unduh")
                                }
                            }
                        }
                    }
                    if (idx < featured.lastIndex) {
                        HorizontalDivider(color = Color(0xFFF0F2F1))
                    }
                }
            }

            // 5. Engine Terjemahan (Default ML Kit Offline, Opsional Gemini API)
            SectionCard(title = "4. Engine Terjemahan") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.engineType == EngineType.ML_KIT,
                        onClick = { onSelectEngine(EngineType.ML_KIT) },
                        label = { Text("ML Kit Offline (Gratis)") }
                    )
                    FilterChip(
                        selected = settings.engineType == EngineType.GEMINI,
                        onClick = { onSelectEngine(EngineType.GEMINI) },
                        label = { Text("Gemini AI (Opsional)") }
                    )
                }
                if (settings.engineType == EngineType.GEMINI) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it },
                        label = { Text("Gemini API Key Pribadi") },
                        placeholder = { Text("AIza...") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onSaveGeminiKey(apiKeyDraft) },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Simpan API Key")
                    }
                }
            }

            // 6. Pembaruan Aplikasi (Auto-Update)
            SectionCard(title = "5. Versi & Update Aplikasi") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Versi Terpasang: v$currentVersion",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Update langsung menimpa versi lama tanpa uninstall & tanpa hilang data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    } else {
                        OutlinedButton(onClick = onCheckUpdate) {
                            Text("Cek Update")
                        }
                    }
                }
            }

            // 7. Info Keamanan & Anti-Banned
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFFEDF7F3)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Aman & Anti-Banned WhatsApp",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "• Bekerja di WhatsApp resmi (tanpa modifikasi/root).\n" +
                                "• Tidak pernah menekan tombol Kirim otomatis.\n" +
                                "• Mode ML Kit berjalan 100% offline di HP kamu — isi chat tidak dikirim ke server mana pun.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF1F2937)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SectionCard(
    title: String? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(10.dp))
            }
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = if (granted) Color(0xFF15803D) else Color(0xFFD97706),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(10.dp))
        if (granted) {
            Text(
                text = "Aktif",
                color = Color(0xFF15803D),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.labelMedium
            )
        } else {
            Button(onClick = onClick) {
                Text("Aktifkan")
            }
        }
    }
}
