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

## Pembaruan (VLC hangat, detail Offline, penanda Unduhan)
- LibVLC dibuat sekali (`VlcHolder`) dan dihangatkan di latar sejak app dibuka. Saat magnet masuk, video dibuka **paralel** dengan preload (tidak menunggu bar Buffer penuh); titik loading tetap tampil sampai video benar-benar main. Bila VLC error di awal (server belum siap), dibuka ulang otomatis maks 8x.
- Logo Unduhan sekarang tampil di semua halaman (bug id gradient SVG yang kembar di halaman tersembunyi diperbaiki).
- Penanda hijau "sudah masuk Unduhan" disimpan permanen (tidak hilang saat item diproses Download Manager).
- Library > Offline: detail film/serial meniru halaman detail utama (background, logo, tahun, durasi, rating IMDb, deskripsi Show More, Trailer, Play, genre, cast, thumbnail episode) lewat add-on terpasang. Panel kontrol bisa digulir; daftar folder disembunyikan secara default (Tampilkan/Sembunyikan); folder bawaan permanen.

## Pembaruan UI (navigasi, torrent, Unduhan)

- Tab bawah: Board, Discover, Library, **Offline** (ikon folder; terisi saat aktif, garis saat tidak), **Unduhan** (pojok kanan bawah, ikon unduhan). Calendar kini tab kedua di atas halaman Library (Library | Calendar). Addons dipindah ke **Settings → Addons**.
- Ikon Unduhan di kiri atas dihapus; search bar memanjang sampai tepi kiri.
- Magnet/torrent: UI player Stremio disembunyikan (hanya trailer yang memakainya). Ketuk magnet langsung menampilkan cover (background + logo) dan engine bekerja di belakang; tombol X dihapus (pakai Back). Panel info torrent dan tombol Setting tersembunyi secara bawaan (aktifkan lewat ⋮ di player).
- Unduhan: tekan lama item → mode multi-pilih dengan tombol **Pilih semua** dan **Hapus** di paling atas.
- Trailer: ketuk sekali menampilkan seek bar, lalu hilang otomatis.
