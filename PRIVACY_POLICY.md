# Privacy Policy — Lisano

**Effective Date:** January 2, 2027  
**App Name:** Lisano  
**Package ID:** `com.watranslate.app`  
**Contact:** https://github.com/kubokabi/wa-auto-translate/issues

---

## English

### 1. Overview
Lisano is an on-screen chat and text translation utility designed to help users read and reply to messages across languages effortlessly. We respect your privacy and are committed to transparent, minimal data handling.

### 2. AccessibilityService API Disclosure
Lisano uses Android's `AccessibilityService` API strictly for its core user-initiated translation features:
- Reading visible text on screen **only** when the user explicitly drags and drops the floating capsule onto a message or text block.
- Detecting the primary language of visible messages to automatically select the right translation target.
- Reading text inside the active text input field and replacing it with the translated text **only** when the user explicitly taps the floating translate button.

**What Lisano NEVER does:**
- Lisano **never** clicks "Send" or performs automated actions on your behalf.
- Lisano **never** records keystrokes, passwords, banking credentials, or private messages to any developer-owned server.
- Users can disable the AccessibilityService with a single tap inside Lisano at any time.

### 3. Data Processing & Third-Party AI Providers
- All app settings, language preferences, and API keys are stored **locally on your device** using Android DataStore.
- When you trigger a translation, only the selected text snippet is sent directly from your device to the AI provider endpoint you configured (such as Google Gemini, OpenAI, Groq, OpenRouter, DeepSeek, or Anthropic Claude) using your own API key.
- Lisano does **not** operate any intermediary server that logs or stores your conversations.

### 4. Installed Apps List (`<queries>`)
Lisano queries launchable installed apps solely to display the **Allowed Apps** selection list inside the app so you can choose which applications may show the floating translation capsule. This list never leaves your device.

### 5. Advertising (Google AdMob)
Future versions of Lisano may display advertisements inside the Lisano app interface (never as overlays on top of third-party apps) via Google AdMob. Google AdMob may use device advertising identifiers in accordance with [Google's Privacy Policy](https://policies.google.com/privacy).

### 6. Children's Privacy
Lisano is not directed at children under the age of 13 and does not knowingly collect personal information from children.

### 7. Changes to This Policy
We may update this Privacy Policy from time to time. Updates will be published on this page with a revised effective date.

---

## Bahasa Indonesia

### 1. Ringkasan
**Lisano** adalah aplikasi penerjemah teks dan chat di layar yang membantu pengguna memahami serta membalas pesan lintas bahasa dengan cepat. Kami menjaga privasi pengguna dan tidak mengumpulkan data pribadi ke server pengembang.

### 2. Pengungkapan Penggunaan AccessibilityService
Lisano menggunakan layanan `AccessibilityService` Android **hanya** untuk fungsi inti terjemahan atas permintaan pengguna:
- Membaca teks yang terlihat di layar **hanya** saat pengguna menyeret (*drag & drop*) kapsul ke atas teks/pesan tersebut.
- Mendeteksi bahasa percakapan agar arah terjemahan menyesuaikan otomatis.
- Membaca teks di kotak ketik aktif dan menggantinya dengan hasil terjemahan **hanya** saat pengguna mengetuk kapsul terjemahan.

**Yang TIDAK PERNAH dilakukan Lisano:**
- Tidak pernah menekan tombol Kirim secara otomatis.
- Tidak pernah merekam kata sandi, data perbankan, atau menyimpan riwayat chat ke server mana pun.
- Layanan dapat dimatikan 1 kali ketuk langsung dari Beranda Lisano kapan saja.

### 3. Penyimpanan Data & Provider AI
- Pengaturan bahasa, daftar aplikasi diizinkan, dan API Key disimpan **100% lokal di perangkat Anda**.
- Saat Anda meminta terjemahan, hanya potongan teks yang dipilih yang dikirim langsung ke endpoint AI yang Anda atur (Gemini, OpenAI, Groq, OpenRouter, DeepSeek, Claude, dll.).

### 4. Daftar Aplikasi Terpasang
Lisano membaca daftar aplikasi yang terpasang **hanya** untuk menampilkan menu **Aplikasi Diizinkan** agar Anda bisa memilih aplikasi mana saja yang boleh memunculkan kapsul terjemahan. Data ini tidak pernah dikirim ke luar perangkat.

### 5. Iklan (Google AdMob)
Versi mendatang dapat menampilkan iklan secara wajar hanya di dalam halaman aplikasi Lisano (tidak pernah di atas aplikasi lain) melalui Google AdMob sesuai Kebijakan Privasi Google.
