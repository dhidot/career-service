# CRUD Lamaran + Status + Riwayat (P5, PR 1)

**Tanggal:** 30 November 2026
**Branch:** `feat/applications-crud`
**Status:** Selesai di kode, siap review. Tahapan custom per lamaran menyusul di PR 2.

---

## Jadi, sebenarnya ini ngapain?

Sebelumnya career-service hanya bisa **menampilkan** lamaran yang sudah ada di database. Sekarang user bisa **mengelola** lamarannya sendiri:

| Aksi | Contoh |
|---|---|
| **Tambah** | "Saya baru melamar ke Bank B, posisi Backend Engineer, hybrid, 20 Nov" |
| **Lihat detail** | Membuka satu lamaran |
| **Ubah** | Memperbaiki nama posisi, menambah link lowongan |
| **Ganti status** | APPLIED → IN_PROCESS → OFFER (bebas, tidak harus berurutan) |
| **Arsip** | Menyimpan lamaran lama supaya tidak memenuhi daftar, dan bisa dikembalikan |
| **Riwayat** | "Dibuat 20 Nov, status berubah ke IN_PROCESS 25 Nov, ..." |
| **Cari & filter** | Cari "bank", atau tampilkan hanya yang berstatus OFFER |

Ada tiga pengaman yang berjalan di belakang layar:
1. **Hanya pemilik yang bisa melihat dan mengubah.** Lamaran milik orang lain dibalas "tidak ditemukan", jadi keberadaannya pun tidak bocor.
2. **Perubahan dari dua tab tidak saling menimpa.** Kalau di tab A kamu sudah mengubah lamaran, lalu tab B (yang masih memegang data lama) mencoba menyimpan, tab B ditolak dengan pesan "diubah di tempat lain, muat ulang".
3. **Riwayat selalu cocok dengan data.** Perubahan dan catatan riwayatnya disimpan bersamaan; tidak mungkin satu tersimpan tanpa yang lain.

---

## Yang berubah

| File | Perubahan |
|---|---|
| `V2__create_application_events.sql` | Tabel riwayat yang tidak bisa diubah (CREATED, UPDATED, STATUS_CHANGED, ARCHIVED, UNARCHIVED), FK ke lamaran dengan `ON DELETE CASCADE` |
| `JobApplication` | Perilaku di dalam entity: `create`, `updateDetails`, `changeStatus`, `setArchived`. Masing-masing mengembalikan `false` kalau tidak ada yang berubah. |
| `ApplicationService` (baru) | Aturan bisnis: muat berdasarkan pemilik, cek versi, simpan perubahan + event dalam satu transaksi |
| `ApplicationController` | 7 endpoint (lihat README) |
| `ApplicationRequests`, `ApplicationDetails` | Validasi input dan normalisasi (trim; field opsional yang kosong menjadi `null`) |
| `JobApplicationRepository` | `findByIdAndOwnerUserId` + Specification untuk filter dan pencarian |
| `GlobalExceptionHandler`, `ApiException` | 400 (dengan field yang salah), 404, 409, JSON rusak, dan race condition saat flush |
| `TimeConfig` | Bean `Clock` |

---

## Keputusan teknis dan alasannya

### 1. `PUT` (ganti utuh) untuk ubah data, bukan `PATCH`
Form edit selalu mengirim semua field. Dengan `PATCH`, ada ambiguitas: apakah `jobUrl` yang tidak dikirim berarti "dikosongkan" atau "tidak diubah"? Dengan `PUT`, yang dikirim adalah keadaan akhirnya. Status dan arsip punya endpoint sendiri karena masing-masing punya event tersendiri di riwayat. Dokumen arah produk sudah diperbarui.

### 2. Optimistic lock dua lapis
- **Lapis 1, versi dari client:** setiap perubahan wajib menyertakan `version` yang terakhir dilihat client. Kalau berbeda dengan yang ada di database → **409**.
- **Lapis 2, `@Version` JPA:** kalau dua request lolos lapis 1 pada milidetik yang sama, update kedua gagal saat flush (`ObjectOptimisticLockingFailureException`) → juga **409**.

### 3. Perubahan "kosong" tidak dihitung
Mengirim status yang sama, atau form yang tidak diubah, tidak membuat event dan tidak menaikkan versi. Dengan begitu riwayat hanya berisi perubahan nyata, dan tab lain tidak mendapat 409 tanpa alasan.

### 4. Kepemilikan di setiap query, termasuk riwayat
`findByIdAndOwnerUserId` untuk lamaran, dan riwayat juga difilter dengan `owner_user_id`. Repository sengaja tidak punya query "cari berdasarkan id saja".

### 5. Pencarian memakai JPA Specification dengan escape
- Predikat hanya ditambahkan kalau filternya diisi, jadi tidak ada parameter `null` yang membingungkan Postgres.
- `%` dan `_` adalah wildcard di SQL `LIKE`. Tanpa escape, mengetik `%` akan menampilkan semua lamaran, dan `_` cocok dengan karakter apa pun. Keduanya di-escape sehingga dianggap karakter biasa.

### 6. Validasi input untuk produk publik
- Nama perusahaan dan posisi wajib diisi, maksimal 150 karakter (di-trim dulu).
- `jobUrl` **hanya http(s)**. Ini memblokir `javascript:alert(1)`, yang bisa dieksekusi kalau suatu saat ditampilkan sebagai link di frontend.
- `appliedAt` tidak boleh lebih dari 1 hari di masa depan (toleransi zona waktu user).
- Enum tidak dikenal atau JSON rusak dibalas 400 dengan pesan umum, tanpa detail internal.
- `ownerUserId` di body **diabaikan**. Pemilik selalu diambil dari token.

---

## Verifikasi

### Test: **34/34** (sebelumnya 21, +13)
`ApplicationCrudIntegrationTest` (Postgres sungguhan + JWKS sungguhan):
- Buat lamaran: field dinormalisasi, status default WISHLIST, event CREATED, `ownerUserId` tidak dikembalikan
- `ownerUserId` palsu di body diabaikan; pemilik di DB tetap user dari token
- **Bob mencoba lamaran Alice di kelima endpoint → semuanya 404**, dan data Alice tidak berubah
- id tidak dikenal → 404; id bukan UUID → 400
- Ubah data menaikkan versi dan mencatat UPDATED
- **Versi basi → 409, dan data tidak berubah**
- Ganti status mencatat `fromStatus` dan `toStatus`; status apa pun boleh diikuti status apa pun
- Perubahan kosong: tanpa event, tanpa kenaikan versi
- Arsip memindahkan antar daftar, bisa dikembalikan, dan tercatat di riwayat
- Filter status, pencarian perusahaan/posisi, data Bob tidak ikut, `%` dan `_` dianggap karakter biasa
- Validasi: nama kosong/terlalu panjang, `javascript:` URL, enum salah, JSON rusak, tanggal masa depan, `version` hilang
- Tanpa token → 401

### Cek balik
| Mutasi | Test yang gagal |
|---|---|
| Pengecekan versi dihapus | `staleVersionIs409AndChangesNothing` |
| Escape `%`/`_` dihapus | `filtersByStatusAndSearchesCompanyOrPosition` |

---

## Berikutnya

1. **Deploy career-service ke EC2** setelah PR ini di-merge:
   - ukur memori dan putuskan ukuran server,
   - buat `career_db` + user DB khusus,
   - atur akses pull GHCR,
   - `compose.career.yaml` **tanpa port publik** + timer CD,
   - tambah route `/api/career/*` di Caddy ke gateway.
2. **PR 2: tahapan custom per lamaran** (`application_steps`, event tahapan).
3. BFF + halaman lamaran + Kanban + dashboard.

**Catatan untuk produk publik (nanti):** batas jumlah lamaran per user, untuk mencegah satu akun mengisi database tanpa batas.
