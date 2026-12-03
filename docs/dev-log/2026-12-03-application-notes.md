# Catatan per lamaran (backend)

**Tanggal:** 3 Desember 2026
**Branch:** `feat/application-notes`
**Status:** 78 test lulus. Belum di-deploy. Tampilan di website menyusul di PR terpisah.

## Apa yang dibuat

User bisa menulis, mengubah, dan menghapus catatan bebas di setiap lamaran.

| Method | Path | Fungsi |
|---|---|---|
| GET | `/api/career/applications/{id}/notes` | Daftar, terbaru dulu |
| POST | `/api/career/applications/{id}/notes` | Tambah |
| PUT | `/api/career/applications/{id}/notes/{noteId}` | Ubah, wajib `version` |
| DELETE | `/api/career/applications/{id}/notes/{noteId}?version=n` | Hapus permanen |

Migrasi `V5` membuat tabel `application_notes`.

## Keputusan

- **Pemilik diambil dari token.** Setiap query memakai ID lamaran dan ID pemilik. Catatan orang lain dibalas 404.
- **Teks biasa, maksimal 5.000 karakter.** Baris baru disimpan. Server tidak mengubah tag HTML, jadi website harus menampilkannya sebagai teks.
- **Karakter NUL ditolak (400)**, karena PostgreSQL tidak bisa menyimpannya.
- **Maksimal 100 catatan per lamaran.** Baris lamaran dikunci saat menulis, jadi batas ini tetap berlaku untuk permintaan yang datang bersamaan.
- **`version` mencegah perubahan saling menimpa.** Versi lama dibalas 409.
- **Tidak menulis ke riwayat.** Kalau server kembali ke image lama, image itu tidak bisa membaca jenis event baru.
- **Versi lamaran tidak naik.** Menulis catatan tidak membuat perubahan status berikutnya gagal. Hanya `updatedAt` lamaran yang berubah.

## Test

`ApplicationNoteIntegrationTest` (8 test, PostgreSQL asli): urutan, baris baru, ubah, hapus, versi lama, batas 100 saat bersamaan, data milik user lain, dan input salah.

## Deploy

Deploy backend ini sebelum website. Migrasinya hanya menambah tabel, jadi image lama tetap bisa berjalan. Gateway tidak berubah.
