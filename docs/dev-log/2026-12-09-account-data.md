# Ekspor dan hapus semua data user

**Tanggal:** 9 Desember 2026
**Branch:** `feat/account-data`

Bagian pertama dari fitur "hapus akun + ekspor data". Auth-service dan frontend menyusul di PR terpisah.

## Endpoint baru

| Method | Path | Fungsi |
| --- | --- | --- |
| GET | `/api/career/account/export` | Semua data user dalam satu JSON |
| DELETE | `/api/career/account` | Hapus semua data user, termasuk file CV |

Keduanya butuh access token. Pemilik data selalu diambil dari token, bukan dari request.

## Isi ekspor

- `applications`: semua lamaran
- `steps`: tahap tiap lamaran
- `notes`: catatan
- `history`: riwayat perubahan status
- `stepTemplates`: template tahap beserta nama tahapnya
- `cv`: nama file, ukuran, dan tanggal upload. File PDF-nya diunduh lewat tombol yang sudah ada.
- `cvBuilder`: isi CV builder

Kolom `owner_user_id` dibuang dari ekspor, karena isinya sama di semua baris. `object_key` (lokasi file di R2) juga tidak ikut, karena itu detail internal.

## Cara hapus

1. Dalam satu transaksi, hapus lamaran, template, draf CV builder, dan hitungan upload/download user itu.
   - Tahap, catatan, dan riwayat ikut terhapus otomatis bersama lamarannya (`ON DELETE CASCADE`).
   - Isi template juga ikut terhapus bersama templatenya.
2. Lalu `CvService.forget(owner)`:
   - masukkan file CV ke daftar "akan dihapus" dan hapus barisnya dari tabel `cvs`;
   - coba hapus file di R2 saat itu juga.
   - Kalau R2 sedang tidak bisa dihubungi, file tetap di daftar dan dihapus oleh tugas pembersih berikutnya (setiap 10 menit). Jadi file tidak pernah tertinggal.

Memanggil hapus dua kali tetap aman. Panggilan kedua tidak menemukan apa-apa untuk dihapus.

## Kenapa endpoint hapus memakai token user

Penghapusan akun dimulai dari auth-service. Auth mengecek password dulu, lalu memanggil endpoint ini dengan access token milik user itu sendiri. Dengan cara ini:

- tidak perlu kunci rahasia baru antara auth dan career;
- career tetap hanya bisa menghapus data pemilik token.

User juga bisa memanggil endpoint ini langsung lewat gateway, tapi hanya untuk datanya sendiri.

## Teknis

- JSON ekspor dibuat oleh Postgres (`jsonb_agg`, `to_jsonb`). Jadi kalau nanti ada kolom baru, kolom itu otomatis ikut terekspor tanpa perlu mengubah kode Java.
- `JsonMapper.readTree` mengubah teks JSON dari Postgres menjadi objek, supaya bisa dibungkus `ApiResponse` seperti endpoint lain.

## Verifikasi

- `mvnw test`: 136 tes lulus (sebelumnya 130).
- `AccountDataIntegrationTest` (6 tes, Postgres asli):
  - ekspor hanya berisi data pemilik token;
  - ekspor user baru berisi daftar kosong, bukan error;
  - hapus hanya menghilangkan data pemilik token, data user lain utuh;
  - file CV terhapus dari penyimpanan;
  - hapus dua kali tetap aman;
  - kalau penyimpanan mati, file dihapus belakangan;
  - tanpa token dijawab 401.

## Deploy

Aman di-deploy duluan. Belum ada yang memanggil endpoint ini sampai auth dan frontend diperbarui.
