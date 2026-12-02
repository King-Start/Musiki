# Lumora Android

Lumora adalah aplikasi musik berbasis streaming dengan katalog dan pencarian YouTube Music melalui Innertube, pemutar latar berbasis Media3, pustaka, favorit, dan playlist yang menyimpan metadata lagu streaming. UI terang Lumora kini memakai pola katalog musik dengan kartu album, daftar lagu, mini-player, navigasi bawah, pustaka, dan pengaturan seperti pada screenshot referensi. Aplikasi ini tidak menampilkan WebView/halaman YouTube Music, tidak memindai atau memutar koleksi audio lokal, dan tidak meminta izin akses audio perangkat.

## Membuka dan membangun

Buka folder proyek ini di Android Studio versi yang mendukung Android Gradle Plugin 8.7.3, gunakan JDK 17 atau lebih baru, dan pasang Android SDK Platform 35. Setelah sinkronisasi Gradle selesai, jalankan konfigurasi `app` atau gunakan `./gradlew :app:assembleDebug`.

Koneksi internet diperlukan untuk katalog, pencarian, dan pemutaran stream. Hasil stream bergantung pada ketersediaan sumber dan perubahan layanan pihak ketiga.
