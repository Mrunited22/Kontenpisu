# KontenPisu

Aplikasi Android ruang kontrol 5 tim konten. Tiap tim: 1 akun Muse +
Facebook, Instagram, TikTok, Threads (25 slot terpisah).

- Halaman Tim, Antrean, Jadwal, Hasil
- Tab melayang otomatis per tim (tanpa centang/pin): membuka akun
  apa pun di satu tim menampilkan tepat 5 tab tim itu urutan Muse,
  Facebook, Instagram, TikTok, Threads; masuk tim lain mengganti set
  tabnya. Kelima halaman satu tim tetap hidup (1 aktif + 4 parkir),
  pindah tab tanpa restart/reload; titik hijau kecil menandai halaman
  yang hidup. Tekan lama tab menutup halaman itu saja, bukan logout
  (login tetap tersimpan). Menutup tab aktif pindah ke tab hidup lain
  di tim yang sama, atau kembali ke dashboard bila tidak ada. Mode
  hemat baterai bawaan mati; bila dinyalakan halaman parkir dikurangi
- Checklist upload + link hasil, bank caption/hashtag per tim
- Pengingat 15 menit sebelum jadwal
- Upload/download semua slot; kamera, mikrofon, lokasi hanya untuk
  origin resmi platform dan ditanya izinnya
- Backup terenkripsi password (format sama keluarga Pisu); backup
  Musepisu lama bisa diimport, akun Muse 1-5 masuk Tim 1-5
- PIN opsional, mode gelap, hemat baterai

Posting tidak otomatis dari aplikasi ini. Tiap Muse mengurus medsos
timnya sesudah pemilik menyetujui clip dan caption.

Build: GitHub Actions, workflow di docs/build.yml disalin ke
.github/workflows/build.yml oleh pemilik repo.
