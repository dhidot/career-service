# Tahapan custom per lamaran (P5, PR 2 backend)

**Tanggal:** 30 November 2026
**Branch:** `feat/application-steps`
**Status:** Selesai di kode. UI di halaman detail menyusul di PR frontend.

---

## Jadi, sebenarnya ini ngapain?

Setiap perusahaan punya proses rekrutmen yang berbeda. Dengan fitur ini, user bisa menyusun **tahapan sendiri per lamaran**:

```
Bank B   : Psikotes → Interview HR → Interview User → MCU → Offering
Startup C: Take-home test → Technical interview → Culture fit
```

Setiap tahap punya:
- **nama** bebas,
- **state**: `PENDING` (belum), `IN_PROGRESS` (sedang), `PASSED` (lulus), `FAILED` (gagal), `SKIPPED` (dilewati),
- **jadwal** (opsional; interview = tahap yang punya jadwal),
- **lokasi atau link** (opsional),
- **catatan** (opsional).

Tahapan bisa ditambah, diubah, dihapus, dan **diurutkan ulang**. Semua perubahan tercatat di riwayat lamaran, misalnya "Psikotes: Pending → Passed".

**Yang sengaja tidak dilakukan:** tahapan **tidak** mengubah status utama secara otomatis. Kalau tahap "Interview User" ditandai FAILED, status lamaran tetap seperti sebelumnya. Nanti UI hanya **menyarankan** ("Tandai lamaran sebagai Rejected?"), dan user yang memutuskan. Alasannya, gagal di satu tahap belum tentu berarti lamarannya berakhir (misalnya masih dialihkan ke posisi lain).

---

## Endpoint

| Method | Path | Isi |
|---|---|---|
| GET | `/applications/{id}/steps` | Daftar tahap sesuai urutan |
| POST | `/applications/{id}/steps` | Tambah di akhir (maksimal 30) |
| PUT | `/applications/{id}/steps/{stepId}` | Ubah tahap (wajib `version`) |
| DELETE | `/applications/{id}/steps/{stepId}?version=n` | Hapus tahap |
| PUT | `/applications/{id}/steps/order` | Urutan baru, berisi **semua** id tahap |

---

## Keputusan teknis dan alasannya

### 1. Kunci baris lamaran (`SELECT ... FOR UPDATE`) untuk setiap perubahan tahap
Contoh masalahnya: dua tab menambah tahap pada saat yang sama. Keduanya membaca "posisi terakhir = 2", lalu sama-sama menyimpan di posisi 3. Batas 30 tahap juga bisa terlewati dengan cara yang sama.

Solusinya, setiap operasi tahap mengunci **baris lamaran induknya** terlebih dahulu. Request kedua menunggu sampai yang pertama selesai, lalu membaca data yang sudah terbaru. Kuncinya hanya per lamaran, jadi lamaran lain tidak ikut menunggu.

Di database tetap ada jaring pengaman: `UNIQUE (application_id, position)`. Kalau constraint itu sampai terlanggar, error-nya dibalas **409** dengan pesan umum, tanpa membocorkan nama constraint.

### 2. Constraint posisi yang ditunda sampai commit (`DEFERRABLE INITIALLY DEFERRED`)
Saat mengurutkan ulang A,B,C menjadi C,A,B, Hibernate meng-update baris satu per satu. Di tengah proses, untuk sesaat ada dua tahap di posisi yang sama. Constraint biasa akan langsung menolak. Dengan constraint yang ditunda, pengecekan dilakukan **saat commit**, ketika urutannya sudah lengkap dan benar.

### 3. Pengurutan ulang wajib mengirim daftar **lengkap**
Client mengirim semua id tahap dalam urutan baru. Kalau daftarnya tidak cocok dengan isi database (ada tahap yang baru ditambah atau dihapus dari tab lain), request dibalas **409**. Dengan begitu tahap tidak hilang atau salah tempat secara diam-diam. Id ganda dibalas 400.

### 4. Perubahan tahap tidak menaikkan `version` lamaran
Kasusnya: halaman detail memegang lamaran versi 0. User menambah tahap, lalu mengganti status. Kalau menambah tahap ikut menaikkan versi lamaran, ganti status tadi akan ditolak 409, padahal tidak ada konflik sungguhan.

Karena itu `updatedAt` lamaran diperbarui lewat query `UPDATE` langsung yang **tidak** menyentuh `version`. Hasilnya, lamaran tetap naik ke atas di daftar (aktivitas terbaru), tapi status masih bisa diganti dengan versi yang dipegang halaman. Setiap tahap tetap punya `version` sendiri untuk mendeteksi konflik antar tab.

### 5. Riwayat menyimpan nama tahap saat kejadian
Event tahap menyimpan `step_name`, `from_step_state`, dan `to_step_state`. Kalau tahap diganti nama atau dihapus, riwayat lama tetap terbaca ("Psikotes dihapus"). Satu perubahan yang mengubah state **dan** field lain menghasilkan dua event: `STEP_STATE_CHANGED` dan `STEP_UPDATED`.

### 6. Validasi
- Nama wajib diisi, maksimal 100 karakter; lokasi maksimal 200; catatan maksimal 2000. Semua di-trim, dan field opsional yang kosong menjadi `null`.
- `scheduledAt` harus berformat waktu ISO lengkap (misalnya `2026-12-03T09:00:00+07:00`). Teks seperti "tomorrow" ditolak.
- `location` boleh berupa alamat biasa atau link. Frontend hanya merender sebagai link kalau diawali http(s).

---

## Verifikasi

### Test: **47/47** (sebelumnya 34, +13)
`ApplicationStepIntegrationTest` (Postgres sungguhan):
- Tambah: urutan, normalisasi, default PENDING, event STEP_ADDED
- Setiap lamaran punya urutan tahap sendiri
- **Perubahan tahap tidak mengubah status utama maupun versi lamaran**, dan status masih bisa diganti dengan versi lama
- Batas 30 tahap
- **6 penambahan paralel mendapat posisi 0–5 tanpa bentrok**
- Ubah: state + detail menghasilkan dua event dengan `from`/`to` yang benar; perubahan kosong tidak membuat event
- Versi tahap basi → 409 (ubah maupun hapus)
- Hapus: riwayat tetap menampilkan nama tahap; tahap baru ditambahkan setelah yang tersisa
- Pengurutan ulang berhasil; daftar tidak lengkap atau id asing → 409; id ganda atau daftar kosong → 400
- **Bob tidak bisa menyentuh tahapan Alice di kelima endpoint (404)**, termasuk lewat lamaran milik Bob sendiri
- Validasi: nama kosong/terlalu panjang, state salah, catatan terlalu panjang, tanggal bukan ISO, `version` hilang

### Cek balik (mutasi)
| Mutasi | Test yang gagal |
|---|---|
| Kunci baris lamaran dihapus | `concurrentAddsGetDistinctPositions` |
| Cek daftar lengkap saat reorder dihapus | `reorderRejectsStaleOrInvalidLists` |
| Perubahan tahap ikut mengubah lamaran lewat entity | `stepChangesDoNotChangeTheMainStatusOrItsVersion` |

---

## Deploy
Migrasi `V3` berjalan otomatis saat container baru start (Flyway). Setelah merge, image baru di-deploy oleh timer CD career, dengan rollback otomatis kalau tidak sehat. Migrasi ini hanya menambah tabel, kolom nullable, dan mengganti CHECK constraint, jadi data lama tidak terpengaruh.

### Apakah rollback aman setelah V3 jalan? **Ya, sudah dibuktikan.**
Skrip CD otomatis kembali ke image lama kalau image baru tidak sehat. Pertanyaannya: apakah image lama (tanpa file V3) masih bisa start di database yang sudah V3?

Diuji dengan Postgres sementara: jar baru menjalankan V1–V3, lalu jar lama dijalankan di database yang sama → **readiness UP**. Ada dua alasan:
- **Flyway:** bagi versi lama, V3 adalah migrasi "masa depan", dan pola itu diabaikan oleh default Flyway (`ignoreMigrationPatterns = *:future`). Sempat dipertimbangkan menambah `*:missing`, tapi tidak jadi, karena setting itu justru bisa menyembunyikan masalah sungguhan (file migrasi lama yang terhapus).
- **Hibernate `ddl-auto=validate`:** hanya mengecek tabel dan kolom yang dipetakan entity versi lama. Tabel dan kolom tambahan tidak masalah.

**Aturan ke depan:** migrasi harus tetap kompatibel dengan versi sebelumnya. Boleh menambah tabel atau kolom nullable; jangan menghapus atau mengganti nama kolom dalam rilis yang sama.

## Berikutnya
UI tahapan di halaman detail lamaran (frontend): tambah, ubah state, jadwal, urutkan ulang, saran perubahan status.
