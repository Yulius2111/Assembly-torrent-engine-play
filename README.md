# Stremio v1

Satu app: UI stremio-web (WebView) sebagai tampilan utama + engine KataKlik (TorrServer + LibVLC + terjemah klik-kata + Download Manager).

- Klik stream torrent di UI -> diputar engine KataKlik. Ext.to: tetap di-parsing dulu (daftar file), file yang dipilih diputar engine.
- Library > Unduhan (UI) -> Download Manager engine: item paling bawah diambil, dihapus dari UI, diproses (maks 2 sekaligus), selesai satu -> ambil lagi.
- Settings > paling bawah "Engine": Download Manager, TorrServer, pengaturan player, riwayat kata.
- Package `com.stremio.v3` (UI) dan `com.gidic.app` (engine) dalam satu modul `app`. targetSdk 28 (syarat menjalankan binary TorrServer).

Build: upload `Stremio-v1.zip` ke root repo (workflow `.github/workflows/blank.yml` terpasang sekali) -> APK di Releases.
