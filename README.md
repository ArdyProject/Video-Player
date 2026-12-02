# CinePlay Video - Native Android Video Player

Aplikasi pemutar video native Android berbasis **Kotlin** dan **AndroidX Media3 (ExoPlayer)**, siap di-push ke GitHub dan di-build otomatis menjadi Debug APK menggunakan GitHub Actions.

## Fitur Utama
- **Splash / Loading Screen**: Menampilkan ikon aplikasi dengan animasi masuk dan efek **Loading Spectrum** interaktif (`0%` - `100%`) sebelum masuk ke dashboard.
- **Popup Info Developer**: Muncul otomatis setelah loading screen selesai (dan dapat dibuka ulang via ikon info di dashboard).
- **Real-Time Audio Beat Spectrum**: Menggunakan `SpectrumAudioProcessor` (128-point Radix-2 FFT + Bass Beat Transient Detection) langsung dari pipeline PCM audio ExoPlayer tanpa memerlukan izin mikrofon tambahan.
- **Auto-Next Playlist & Smart Resume**: Otomatis memutar video berikutnya di daftar, menyimpan progres terakhir diputar (`Terakhir: MM:SS / MM:SS`), dan menampilkan kartu **Lanjutkan Menonton** serta Spectrum Progress Bar di dashboard utama.
- **Validasi Media & Input**: Validasi URL streaming (`http`/`https`), keterbacaan URI lokal, durasi valid, serta penanganan error otomatis tanpa crash.

## Cara Build Debug APK via GitHub Actions
1. Ekstrak file ZIP ini dan push seluruh isinya ke repository GitHub Anda (`main` atau `master`).
2. Buka tab **Actions** pada repository GitHub Anda.
3. Workflow **Build Android Debug APK** akan berjalan otomatis setiap kali ada `push` (atau jalankan manual via **Run workflow**).
4. Setelah selesai, unduh file APK pada bagian **Artifacts** dengan nama `NativeVideoPlayer-debug-apk`.
