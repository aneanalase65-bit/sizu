# DbxComp 3.5.4 — eksperimen Sumber C melalui Shizuku

## Perubahan
- Jalur C tidak lagi memanggil `su`.
- DbxComp meminta izin Shizuku, lalu menjalankan `ShizukuCaptureUserService` sebagai proses UserService.
- UserService mencoba membuka `AudioSource.REMOTE_SUBMIX` (nilai tersembunyi 8) dan mengirim PCM ke mesin audio yang sudah ada.
- A dan B serta mesin DSP tidak diubah.
- Kegagalan membuka REMOTE_SUBMIX dilaporkan sebagai pesan status; tidak ada klaim bahwa akses Shell pasti diizinkan.

## Pengujian pada Samsung Galaxy M31 / Android 12
1. Pasang APK hasil build ini.
2. Pastikan Shizuku sedang berjalan dan statusnya aktif.
3. Buka DbxComp, pilih hanya sumber C, lalu tekan START.
4. Saat diminta, berikan izin DbxComp di Shizuku.
5. Ulangi START. Putar audio dari aplikasi biasa dan periksa indikator C serta hasil rekaman.
6. Catat pesan Toast/Logcat bila gagal. Pesan `REMOTE_SUBMIX ... tidak diizinkan` berarti UID Shell pada firmware ini tidak memperoleh izin yang diperlukan; Shizuku tidak dapat menyulap izin signature/privileged menjadi izin biasa.

## Batas pengujian
Ini adalah build sumber untuk eksperimen, bukan APK yang sudah tervalidasi. Lingkungan ini tidak menyediakan Android SDK/Gradle untuk menjalankan kompilasi atau menguji pada M31. `CAPTURE_AUDIO_OUTPUT` pada Android 12 didefinisikan sebagai izin signature/privileged/role dan tidak ditujukan bagi aplikasi pihak ketiga. Karena itu, hasil yang mungkin adalah penolakan oleh firmware meskipun Shizuku aktif. Tujuan build ini adalah menguji secara langsung, bukan menjanjikan keberhasilan.
