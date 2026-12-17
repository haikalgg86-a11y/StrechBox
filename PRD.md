# Product Requirements Document (PRD): StretchBox

> **Peringatan Risiko Resolusi & Anti-Cheat:** Mengubah resolusi (`wm size`) atau DPI (`wm density`) ke nilai ekstrem tanpa mekanisme *auto-revert* bisa membuat layar gelap, sentuhan meleset, atau tombol sistem tidak bisa ditekan. Pastikan fitur **Watchdog Auto-Reset (15 detik)** selalu aktif sejak MVP. Selain itu, hindari fitur *memory hook* atau injeksi langsung ke proses game agar aman dari sistem *anti-cheat*.

---

## 1. Ringkasan Produk & Realitas Teknis Android

* **Nama Kerja:** StretchBox (Android Auto/Force Screen Stretch Utility)
* **Tujuan:** Memungkinkan pengguna mengubah rasio layar dan kepadatan piksel secara otomatis per game (*Auto-Stretch*) atau manual (*Force-Stretch*) guna mendapatkan tampilan lebih lebar (*stretched* / *iPad View*) dan meringankan beban GPU dengan resolusi render yang lebih rendah.
* **Target Platform:** Android 8.0+ (`minSdk 26`, `targetSdk 35`, `compileSdk 35`), dikembangkan dengan Kotlin + Jetpack Compose tanpa dependensi Google Play Services, *root* opsional (fokus utama **non-root via Shizuku / ADB**).
* **Batasan Teknis Penting (Wajib Dipahami Agen AI):** Android mengisolasi jendela setiap aplikasi via `WindowManager` dan `SurfaceFlinger`. Aplikasi biasa tidak bisa memaksa game lain merenggang (*stretch*) tanpa izin tingkat sistem. Karena itu, StretchBox menggunakan pendekatan bertingkat:

| Mekanisme | Status Hak Akses | Efek di Layar Game | Cakupan Game |
| :--- | :--- | :--- | :--- |
| **`wm size` + `wm density`** | Non-Root (Shizuku/ADB) | Mengubah resolusi & DPI logis layar secara global saat game berjalan. Di banyak ROM modern bisa memunculkan *black bars* (letterbox) jika rasio tidak cocok dengan panel. | Hampir semua game |
| **Freeform / Split-Screen Resize** | Non-Root (Shizuku/ADB) | Mengaktifkan flag `force_resizable_activities` & `enable_freeform_support`, lalu memicu resize jendela untuk memaksa *true stretch* / *iPad View* pada engine game tertentu. | Sebagian besar game kompetitif yang mendukung resize |
| **Root / Framebuffer Matrix** *(Roadmap v2)* | Root (Magisk/LSPosed) | Mengubah matriks skala `SurfaceFlinger` agar piksel benar-benar merenggang penuh tanpa garis hitam di semua rasio. | Universal |

*(PRD ini memfokuskan MVP pada kombinasi **Shizuku `wm size`/`wm density` + Resize Helper + Auto-Reset Watchdog**, serta menyiapkan arsitektur modular agar engine Root/Virtual Display bisa ditambahkan nanti).*

---

## 2. Kebutuhan Fungsional (Prioritas MoSCoW)

### A. Must-Have (MVP)

1. **Shizuku Privilege Bridge**

   * Mendeteksi 3 status: *Shizuku Not Installed*, *Installed but Not Running*, dan *Authorized*.
   * Menjalankan perintah shell sistem tanpa root melalui API Shizuku (`UserService` atau binding shell).
   * Menampilkan panduan ADB command line copy-paste jika Shizuku belum aktif.

2. **Database & Kalkulator Rasio Resolusi**

   * Membaca resolusi fisik panel asli (`Display.Mode` / `wm size` *Physical size*) dan DPI asli perangkat secara otomatis.
   * Preset rasio siap pakai: `Native`, `4:3`, `5:4`, `1:1`, `16:10`, dan `Custom W × H`.
   * Kalkulator proporsional otomatis: pengguna cukup memilih persentase resolusi (50%–100%) dan rasio target, lalu aplikasi menghitung `Width × Height` (dibulatkan ke kelipatan 2/8 yang aman untuk GPU) serta rekomendasi `DPI` agar elemen antarmuka tidak terlalu kecil atau terpotong.
   * Batas pengaman input (*sanity clamp*): menolak resolusi di bawah `480px` atau di atas `1.5×` resolusi fisik, serta membatasi DPI di rentang aman (`160–640`).

3. **Per-Game Auto-Stretch Engine**

   * Memindai daftar aplikasi terpasang dan memfilter game secara otomatis (`ApplicationInfo.CATEGORY_GAME`), dilengkapi tab *"All Apps"* untuk menambah game yang tidak terlabeli kategori game oleh sistem.
   * Profil unik per package name: `enabled`, `resolutionW`, `resolutionH`, `dpi`, `orientationLock` (Default / Landscape), `triggerResizeHack` (On/Off), dan `revertDelayMs`.
   * Layanan latar belakang (`ForegroundService`) berbasis `UsageStatsManager` (interval polling adaptif 1–2 detik saat layar menyala, berhenti saat layar mati) untuk mendeteksi perpindahan aplikasi di *foreground*.
   * Otomatis menerapkan profil saat game terbuka dan **otomatis mengembalikan ke resolusi native** saat pengguna kembali ke *home launcher* atau aplikasi ditutup.

4. **Watchdog & Failsafe Recovery (Kritis)**

   * **Dialog Konfirmasi 15 Detik:** Setiap kali tombol *Test / Apply* manual ditekan, muncul hitung mundur layar penuh dengan tombol besar **"Pertahankan"**. Jika waktu habis tanpa disentuh, sistem otomatis mengeksekusi reset ke resolusi & DPI native.
   * **Persistent Notification:** Saat resolusi non-native aktif, tampilkan notifikasi dengan tombol aksi instan **`Reset Screen Now`**.
   * **Quick Settings Tile (`TileService`):** Satu ketukan di panel notifikasi Android untuk mematikan Auto-Stretch / Reset layar secara instan kapan saja.
   * **Boot Recovery:** `BroadcastReceiver` (`BOOT_COMPLETED`) yang mengecek flag status `lastAppliedState` dan menjalankan auto-reset jika perangkat sempat *reboot* saat resolusi masih diubah.

### B. Should-Have (Versi 1.1)

* **Floating Mini-Control (Opsional):** Tombol melayang kecil (`SYSTEM_ALERT_WINDOW`) untuk berpindah antara *Native*, *Stretched*, dan *Split/Resize Trigger* langsung di dalam game. Nonaktif secara bawaan demi mencegah konflik sentuhan/overlay.
* **Diagnostic Console / Shell Log:** Layar riwayat 50 perintah shell terakhir beserta *exit code*, *stdout*, dan *stderr*.
* **Backup & Restore Profil (JSON):** Ekspor/impor konfigurasi per game via Storage Access Framework (`SAF`).

### C. Could-Have (Versi 2.0)

* **Adapter Engine Root (`su`):** Eksekusi perintah tingkat `SurfaceFlinger` / skrip kustom bagi perangkat *rooted*.
* **Shortcut Launcher Game:** Ikon langsung di *home screen* untuk meluncurkan game sambil menerapkan profil stretch terlebih dahulu.

### D. Won't-Have (Di Luar Cakupan MVP)

* Injeksi memori ke proses game, modifikasi file `.obb`/`.pak`, atau fitur *aim assist / macro* (berisiko *banned* oleh *anti-cheat*).
* Dukungan multi-monitor / HDMI casting desktop.

---

## 3. Kebutuhan Non-Fungsional

* **Efisiensi Daya:** Polling `UsageStatsManager` wajib berhenti otomatis saat menerima `ACTION_SCREEN_OFF` dan aktif lagi saat `ACTION_SCREEN_ON`.
* **Keamanan & Privasi:** Tidak ada izin `INTERNET` yang dibutuhkan pada aplikasi inti (100% *offline-first*).
* **Ukuran APK:** Target kurang dari `10 MB` (tanpa aset berat, tanpa *analytics SDK*).
* **Kompatibilitas OS:** Wajib menangani perilaku izin notifikasi (`POST_NOTIFICATIONS` Android 13+), tipe layanan latar belakang (`FOREGROUND_SERVICE_SPECIAL_USE` Android 14+), dan pembatasan baterai (*Battery Optimization Exemption prompt*).

---

## 4. Panduan Desain UI/UX (Clean Utility Dark Mode)

Gunakan tampilan utilitas teknis yang ringkas, kontras tinggi, dan menghindari efek visual berlebihan (tanpa *glow* neon atau kartu kaca bertumpuk).

* **Palet Warna:**
  * Latar utama (OLED): `#09090B`
  * Permukaan kartu / container: `#121215` dan `#1A1A1F`
  * Garis pemisah (*hairline* `1dp`): `#27272A`
  * Teks utama / sekunder: `#FAFAFA` / `#A1A1AA`
  * Aksen status fungsional: Hijau aktif `#22C55E`, Kuning watchdog `#F59E0B`, Merah reset/error `#EF4444`
* **Tipografi:** Sans-serif bersih untuk navigasi & teks, serta font *monospace* khusus untuk angka `W × H`, `DPI`, rasio, dan *shell log*.
* **Struktur Layar (4 Halaman Utama via Bottom Bar):**
  1. **Status (Dashboard):** Indikator status Shizuku & Izin Usage Access, perbandingan `Native` vs `Active Resolution`, tombol darurat **`Reset ke Native`**, dan toggle utama **`Auto-Stretch Engine`**.
  2. **Games:** Pencarian, filter (*Games* / *All Apps*), daftar aplikasi dengan sakelar *Auto-Apply* dan lencana rasio aktif (mis. `4:3 • 1080×1440`). Mengetuk game membuka *Bottom Sheet* konfigurasi profil.
  3. **Lab Rasio (Presets):** Wireframe pratinjau perbandingan kotak rasio *Native* vs *Target*, preset tombol (`4:3`, `5:4`, `1:1`, `16:10`, `Custom`), slider skala resolusi + DPI, dan tombol **`Test 15 Detik`**.
  4. **Settings & Logs:** Pengaturan metode deteksi *foreground*, jeda *revert*, *Boot Auto-Reset*, izin *Battery Exemption*, Floating HUD, dan *Live Shell Log*.

---

## 5. Arsitektur Teknis & Struktur Proyek (Tanpa Android Studio)

* **Stack Utama:** Kotlin, Jetpack Compose (Material 3), Navigation Compose, Kotlin Coroutines + StateFlow, DataStore Preferences / JSON, serta library `Shizuku API` (`dev.rikka.shizuku:api` & `dev.rikka.shizuku:provider`).
* **Pola Arsitektur:** MVVM + Repository dengan pemisahan ketat antara antarmuka Compose dan `ShellExecutor` interface agar engine `Shizuku` bisa ditukar ke mode *Mock/Dry-Run* saat pengujian atau mode *Root* di masa depan.

```text
StretchBox/
├── .github/workflows/build-apk.yml   # Build APK otomatis tanpa Android Studio
├── AGENTS.md                         # Aturan coding & batasan untuk Antigravity
├── docs/PRD.md                       # Dokumen ini
├── gradle/libs.versions.toml
├── build.gradle.kts
├── settings.gradle.kts
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        └── java/com/stretchbox/app/
            ├── MainActivity.kt
            ├── core/
            │   ├── DisplayMetricsHelper.kt   # Baca ukuran fisik panel & kalkulator rasio/DPI
            │   ├── ResolutionValidator.kt    # Sanity clamp WxH & DPI
            │   └── WatchdogManager.kt        # Auto-revert timer 15s & state pemulihan
            ├── shell/
            │   ├── ShellExecutor.kt          # Interface (applySize, applyDensity, reset, exec)
            │   ├── ShizukuShellExecutor.kt   # Implementasi via Shizuku UserService/Process
            │   └── CommandLogger.kt          # Ring buffer 50 log perintah terakhir
            ├── data/
            │   ├── Models.kt                 # GameProfile, RatioPreset, EngineState
            │   ├── ProfileRepository.kt      # Penyimpanan JSON + DataStore
            │   └── InstalledAppsRepository.kt # Scan daftar game & ikon
            ├── service/
            │   ├── AutoStretchService.kt     # ForegroundService + UsageStats polling adaptif
            │   ├── ScreenStateReceiver.kt    # Pause/resume polling saat layar mati/nyala
            │   ├── BootRecoveryReceiver.kt   # Pemulihan otomatis pasca reboot
            │   ├── ResetTileService.kt       # Quick Settings Tile
            │   └── FloatingHudService.kt     # Overlay opsional (v1.1)
            └── ui/
                ├── theme/
                ├── dashboard/
                ├── games/
                ├── lab/
                └── settings/
```

---

## 6. Alur Build APK Tanpa Android Studio

* **Jalur A — Cloud Build via GitHub Actions (Disarankan):** Gunakan `.github/workflows/build-apk.yml` (Ubuntu runner, JDK 17, Android SDK `compileSdk 35`) yang menjalankan `./gradlew assembleDebug` setiap kali kode di-*push* ke GitHub, lalu unggah `app-debug.apk` sebagai *Build Artifact*.
* **Jalur B — Build Lokal via CLI:** Pasang **JDK 17** dan **Android Command-Line Tools** (`sdkmanager` untuk `platform-tools`, `platforms;android-35`, dan `build-tools`), atur `ANDROID_HOME`, lalu kompilasi dengan `gradlew.bat assembleDebug`.

---

## 7. Template `AGENTS.md` (Untuk Antigravity Desktop + Hydrogen High)

```markdown
# AGENTS.md — StretchBox

## Prinsip Inti
- Platform: Android (Kotlin, Jetpack Compose Material 3, minSdk 26, targetSdk 35, compileSdk 35).
- Build tanpa Android Studio: Wajib menyediakan Gradle Wrapper lengkap + `.github/workflows/build-apk.yml`.
- Non-Root First: Gunakan Shizuku API (`dev.rikka.shizuku:api` & `provider`) sebagai executor utama untuk `wm size`, `wm density`, dan `settings put global force_resizable_activities`.
- Verifikasi Versi Dependensi: Sebelum menuliskan versi di `libs.versions.toml`, pastikan kompatibilitas antara Kotlin, Compose Compiler, AGP, dan Shizuku API.

## Aturan Keamanan Wajib
1. Setiap perintah `wm size` / `wm density` manual wajib lewat `WatchdogManager` (auto-revert 15 detik jika tidak dikonfirmasi pengguna).
2. Selalu simpan `physicalWidth`, `physicalHeight`, dan `physicalDensity` asli sebelum menerapkan profil apa pun.
3. Jangan tambahkan izin `INTERNET` maupun SDK analitik.
4. Gunakan tema OLED dark utilitarian (#09090B, #121215, border #27272A, aksen hijau #22C55E / kuning #F59E0B / merah #EF4444) dan font monospace untuk angka resolusi/DPI.
```

---

## 8. Tahapan Eksekusi Prompt Bertahap

1. **Fase 1 (Kerangka & CI):** *"Baca `AGENTS.md` dan `docs/PRD.md`. Buat kerangka proyek Gradle Kotlin DSL lengkap, `AndroidManifest.xml` (izin Usage Access, Shizuku provider, Foreground Service, dan Notification), serta `.github/workflows/build-apk.yml`."*
2. **Fase 2 (Core Engine & Shizuku):** *"Implementasikan paket `core/` (`DisplayMetricsHelper`, `ResolutionValidator`, `WatchdogManager`) dan `shell/` (`ShellExecutor`, `ShizukuShellExecutor`, `CommandLogger`). Sertakan penyimpanan resolusi asli sebelum diubah dan auto-reset gagal-aman."*
3. **Fase 3 (Data & Auto-Detect Service):** *"Implementasikan `data/` (`Models`, `ProfileRepository`, `InstalledAppsRepository`) dan `service/` (`AutoStretchService` dengan pause polling saat layar mati, `ScreenStateReceiver`, `BootRecoveryReceiver`, `ResetTileService`)."*
4. **Fase 4 (UI Jetpack Compose):** *"Bangun seluruh layar di paket `ui/` (Dashboard Status, Games & Profile Sheet, Lab Rasio dengan wireframe pratinjau perbandingan, Dialog Konfirmasi Watchdog 15 detik, dan Settings + Live Shell Log) mengikuti palet warna di `AGENTS.md`."*
5. **Fase 5 (Dry-Run & Kompilasi):** *"Lakukan audit static check (import, izin Android 13–15, lifecycle service, null safety), lalu jalankan `assembleDebug` atau siapkan push ke GitHub Actions dan perbaiki seluruh error build yang muncul."*

---

## 9. Perintah Penyelamat (Darurat saat Uji Coba)

Jika layar tidak terbaca saat pengujian profil ekstrem, sambungkan HP ke PC via USB Debugging dan jalankan:

```bash
adb shell wm size reset
adb shell wm density reset
```