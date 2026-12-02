# CinePlay Video - Native Android Video Player

Aplikasi pemutar video native Android berbasis **Kotlin** dan **AndroidX Media3 (ExoPlayer)**, siap di-push ke GitHub dan di-build otomatis menjadi Debug APK menggunakan GitHub Actions.

## Fitur Utama
- **Pemutar Lokal & Streaming**: Mendukung file lokal perangkat (`MediaStore` & Storage Access Framework) maupun streaming URL (`MP4`, `HLS/.m3u8`, `DASH/.mpd`).
- **Kontrol Gestur**:
  - *Double-tap* sisi kiri/kanan layar untuk mundur/maju 10 detik.
  - *Swipe* vertikal di sisi kiri untuk mengatur kecerahan layar (*Brightness*).
  - *Swipe* vertikal di sisi kanan untuk mengatur volume audio.
- **Kontrol Pemutaran Lengkap**: Kecepatan putar (`0.5x` - `2.0x`), mode rasio aspek (`Fit`, `Fill`, `Zoom`), rotasi layar manual/otomatis, kunci layar (*Screen Lock*), dan *Picture-in-Picture* (PiP).
- **Integrasi Intent Sistem**: Bisa dipilih sebagai pemutar video default saat membuka file video dari File Manager.

## Cara Build Debug APK via GitHub Actions
1. Ekstrak file ZIP ini dan push seluruh isinya ke repository GitHub Anda (`main` atau `master`).
2. Buka tab **Actions** pada repository GitHub Anda.
3. Workflow **Build Android Debug APK** akan berjalan otomatis setiap kali ada `push` (atau bisa dijalankan manual via tombol **Run workflow**).
4. Setelah selesai, unduh file APK pada bagian **Artifacts** dengan nama `NativeVideoPlayer-debug-apk`.
