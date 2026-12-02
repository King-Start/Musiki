# Lumora Android

Lumora adalah aplikasi Android musik berbasis streaming dan playlist. Katalog, feed rekomendasi, pencarian lagu/album/artis/playlist/podcast, kategori mood dan genre, chart, detail katalog, serta lirik menggunakan modul Innertube dari Ly.zip. Playback berjalan melalui Media3/ExoPlayer, dengan mini-player, pemutar layar penuh, antrean, shuffle/repeat, riwayat, favorit, playlist pribadi, equalizer, timer tidur, dan kecepatan playback. Pencarian suara menggunakan speech recognizer yang tersedia di perangkat.

Aplikasi tidak memindai atau memutar file audio lokal, tidak meminta izin akses media/audio, dan tidak menyematkan WebView atau halaman YouTube Music. Playlist pribadi menyimpan metadata lagu streaming saja, bukan salinan audio. Katalog, lirik, dan ketersediaan URL stream bergantung pada koneksi internet serta perubahan layanan pihak ketiga; sebagian katalog/lirik mungkin tidak tersedia di waktu tertentu. Login dan sinkronisasi library cloud tidak disediakan.

## Membuka dan membangun

Buka folder proyek ini di Android Studio dengan Android Gradle Plugin 8.7.3, JDK 17 atau lebih baru, dan Android SDK Platform 35. Setelah sinkronisasi Gradle selesai, jalankan konfigurasi `app` atau gunakan `./gradlew :app:assembleDebug`.

## Pemeriksaan di sandbox

Source Kotlin/Compose telah lolos `:app:compileDebugKotlin` dengan `processDebugResources` dikecualikan. APK penuh belum dapat dirakit pada sandbox ARM karena AAPT2 yang dipaketkan oleh Google/Maven hanya tersedia sebagai executable x86-64. Jalankan assemble penuh pada Android Studio atau lingkungan x86-64 untuk menghasilkan APK.
