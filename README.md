# Stremio v1

Satu app: UI stremio-web (WebView) sebagai tampilan utama + engine KataKlik (TorrServer + LibVLC + terjemah klik-kata + Download Manager).

- Klik stream torrent di UI -> diputar engine KataKlik. Ext.to: tetap di-parsing dulu (daftar file), file yang dipilih diputar engine.
- Library > Unduhan (UI) -> Download Manager engine: item paling bawah diambil, dihapus dari UI, diproses (maks 2 sekaligus), selesai satu -> ambil lagi.
- Settings > paling bawah "Engine": Download Manager, TorrServer, pengaturan player, riwayat kata.
- Package `com.stremio.v3` (UI) dan `com.gidic.app` (engine) dalam satu modul `app`. targetSdk 28 (syarat menjalankan binary TorrServer).

Build: upload `Stremio-v1.zip` ke root repo (workflow `.github/workflows/blank.yml` terpasang sekali) -> APK di Releases.

## Pembaruan terbaru
- Library > Offline: tombol **+ Add** (pilih folder). Default pindai = daftar folder film/unduhan umum (internal + SD card). Izin "akses semua file" diminta saat tab Offline dibuka, bukan saat app dibuka.
- Player torrent: magnet langsung masuk player (tanpa layar Home), loading tiga titik, seek bar/kontrol tersembunyi sampai video main, info torrent tetap jalan sampai player ditutup.
- Panel info: tombol mode Soft / Default / Fast / Ultra Fast (menggantikan baris Peers), Download akumulasi (mis. 25/600 MB), bar **Buffer** (sisa MB sampai video main).

## Pembaruan (logo Unduhan, Download, Magnet)
- Logo kiri atas diganti logo **Unduhan** (SVG inline kecil). Ditekan = halaman Unduhan; tab Unduhan di Library dihapus.
- Halaman Unduhan: progres Download Manager di paling atas (bar, MB, %, kecepatan, ETA), lalu antrean. Tombol **Pause/Play** di kiri, **Delete** di kanan (ketuk dua kali; menghapus file aslinya). Cancel digabung ke Delete. Pause melanjutkan dari byte terakhir.
- Halaman hasil parsing Ext: tombol abu-abu **Magnet** (putar langsung tanpa menunggu daftar file), tombol **Play** lebar penuh, tombol kecil **Download** di bawah Play (film) atau di paling bawah daftar (serial, buka popup checklist season/episode + Semua).
