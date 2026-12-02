# CinePlay Video - Native Android Video Player

Aplikasi pemutar video native Android berbasis **Kotlin** dan **AndroidX Media3 (ExoPlayer)**, siap di-push ke GitHub dan di-build otomatis menjadi Debug APK menggunakan GitHub Actions.

## Fitur Utama
- **Validasi Input & Media**: Validasi format URL (`http`/`https` dengan `Patterns.WEB_URL`), pengecekan keterbacaan URI lokal (`content://` & `file://`), durasi/ukuran file valid, serta penanganan error otomatis tanpa crash.
- **Putar Video Selanjutnya Otomatis (Auto-Next)**: Otomatis melanjutkan ke video berikutnya di playlist saat video selesai, lengkap dengan tombol Previous/Next dan toggle Auto-Next di layar pemutar.
- **Spectrum Progress Bar & Lanjut Menonton**:
  - Setiap kartu video di dashboard menampilkan **Spectrum Progress Bar** beserta informasi menit terakhir ditonton (`Terakhir: MM:SS / MM:SS`) dan lencana `Lanjut ▶`.
  - Kartu **Lanjutkan Menonton** di bagian atas dashboard untuk membuka ulang video terakhir tepat di menit terakhir diputar.
  - Spectrum Progress interaktif secara *real-time* di dalam layar pemutar video.
- **Kontrol Gestur & Layar Penuh**: Double-tap ±10 detik, swipe vertikal kecerahan (kiri) & volume (kanan), kecepatan putar (`0.5x`–`2.0x`), rasio aspek (`Fit`, `Fill`, `Zoom`), rotasi layar, kunci layar, dan Picture-in-Picture (PiP).

## Cara Build Debug APK via GitHub Actions
1. Ekstrak file ZIP ini dan push seluruh isinya ke repository GitHub Anda (`main` atau `master`).
2. Buka tab **Actions** pada repository GitHub Anda.
3. Workflow **Build Android Debug APK** akan berjalan otomatis setiap kali ada `push` (atau jalankan manual via **Run workflow**).
4. Setelah selesai, unduh file APK pada bagian **Artifacts** dengan nama `NativeVideoPlayer-debug-apk`.
